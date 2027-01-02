package ru.vibemoments.vmtis.install

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.STORE_ID
import ru.vibemoments.vmtis.catalog.storeSigner
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.InstallIssue
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.updateStatusFor
import java.io.File
import java.security.MessageDigest

private val cacheName = Regex("""([a-zA-Z0-9._]+)-(\d+)-[a-f0-9]{12}\.apk""")
private val partialName = Regex("""partial--?\d+\.apk""")

internal fun needsFirstInstallConsent(installed: InstalledApp?, matchesInstalledSigner: Boolean): Boolean {
    checkApk(installed == null || matchesInstalledSigner,
        "Не удалось подтвердить подпись установленной версии. Обновите каталог и повторите попытку.")
    return !matchesInstalledSigner
}

// The caller owns the download lock, so no partial file can be in use.
internal fun scanDownloads(directory: File, installed: Map<String, InstalledApp> = emptyMap()): Map<String, Long> {
    val files = mutableMapOf<String, Long>()
    for (file in directory.listFiles().orEmpty()) {
        if (!file.isFile) continue
        if (partialName.matches(file.name)) {
            file.delete()
            continue
        }
        val (pkg, version) = cacheName.matchEntire(file.name)?.destructured ?: continue
        val size = file.length()
        if (size == 0L || installed[pkg]?.versionCode?.toString() == version) {
            if (file.delete()) continue
        }
        if (size > 0) files[file.name] = size
    }
    return files
}

/** The cache and APK handoff have one owner, including during cancellation. */
class InstallCoordinator(
    private val context: Context,
    private val packageState: PackageStateReader,
) {
    data class State(
        val progress: Map<String, InstallProgress> = emptyMap(),
        val cachedFiles: Map<String, Long> = emptyMap(),
        val activeKey: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val downloader = ApkDownloader()
    private val verifier = ApkVerifier(ApkMetadataInspector(context))
    private val handoff = PackageInstallerHandoff(context)
    private val directory = File(context.cacheDir, "downloads")
    private val operation = Mutex()
    private var active: Job? = null

    fun keyOf(sourceId: String, release: AndroidRelease): String = "$sourceId:${release.packageName}:${release.versionCode}"

    fun cacheKey(release: AndroidRelease): String =
        "${release.packageName}-${release.versionCode}-${release.sha256.lowercase().take(12)}.apk"

    private fun refreshCacheIndex(installed: Map<String, InstalledApp> = emptyMap()) {
        val files = scanDownloads(directory, installed)
        _state.update { it.copy(cachedFiles = files) }
    }

    suspend fun refreshCache(removeInstalled: Boolean) = withContext(Dispatchers.IO) {
        if (!operation.tryLock()) return@withContext
        try {
            val installed = if (removeInstalled) {
                val packages = directory.list().orEmpty().mapNotNull { cacheName.matchEntire(it)?.groupValues?.get(1) }.toSet()
                try {
                    if (packages.isEmpty()) emptyMap() else packageState.installedSubset(packages)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep all complete downloads when Android cannot confirm installed versions.
                    emptyMap()
                }
            } else emptyMap()
            refreshCacheIndex(installed)
        } finally {
            operation.unlock()
        }
    }

    fun clearCache(): Boolean {
        if (!operation.tryLock()) return false
        return try {
            val files = directory.listFiles() ?: return !directory.exists()
            val owned = files.filter { it.isFile && (cacheName.matches(it.name) || partialName.matches(it.name)) }
            owned.forEach { it.delete() }
            refreshCacheIndex()
            owned.none { it.exists() }
        } finally {
            operation.unlock()
        }
    }

    suspend fun cancel() {
        active?.cancelAndJoin()
    }

    suspend fun downloadAndInstall(
        sourceId: String,
        release: AndroidRelease,
        onTrustWarning: suspend (AndroidRelease, List<String>) -> Boolean = { _, _ -> false },
        canHandoff: () -> Boolean,
        onResult: (InstallProgress) -> Unit,
    ) {
        val key = keyOf(sourceId, release)
        if (!operation.tryLock()) {
            if (_state.value.activeKey != key) onResult(InstallProgress.Failed("Дождитесь завершения текущей операции."))
            return
        }
        fun progress(value: InstallProgress) {
            _state.update { it.copy(progress = mapOf(key to value), activeKey = key) }
        }
        val result = try {
            active = currentCoroutineContext()[Job]
            progress(InstallProgress.Verifying("Проверяем версию"))
            val installed = packageState.installed(release.packageName)
            when (updateStatusFor(installed, release)) {
                UpdateStatus.DOWNGRADE_OR_SAME_FAMILY -> throw InstallFailure("На устройстве уже есть более новая версия.", InstallIssue.INCOMPATIBLE)
                UpdateStatus.UP_TO_DATE -> throw InstallFailure("Эта версия уже установлена.", InstallIssue.INCOMPATIBLE)
                else -> Unit
            }
            if (release.packageName == context.packageName) {
                checkApk(sourceId == STORE_ID && release.signingCertificateSha256 == context.storeSigner(),
                    "Не удалось подтвердить источник и подпись обновления VMTIS.")
            }
            val file = File(directory, cacheKey(release))
            checkApk(cacheName.matches(file.name) && file.parentFile == directory, "Некорректные данные сборки.")
            val facts = withContext(Dispatchers.IO) {
                try {
                    prepare(file, release, ::progress)
                } finally {
                    refreshCacheIndex()
                }
            }
            checkApk(canHandoff(), "APK сохранён. Откройте страницу сборки и повторите установку.", InstallIssue.INSTALLER)
            if (needsFirstInstallConsent(installed, facts.matchesInstalledSigner) && !onTrustWarning(release, facts.signerSha256)) {
                InstallProgress.Idle
            } else {
                currentCoroutineContext().ensureActive()
                checkApk(canHandoff(), "APK сохранён. Откройте страницу сборки и повторите установку.", InstallIssue.INSTALLER)
                checkApk(context.packageManager.canRequestPackageInstalls(), "Разрешите установку приложений в настройках Android.", InstallIssue.INSTALLER)
                handoff.install(file)
                InstallProgress.HandedOff
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(progress = emptyMap()) }
            throw e
        } catch (e: Exception) {
            installError(e)
        } finally {
            active = null
            _state.update { it.copy(activeKey = null) }
            operation.unlock()
        }
        _state.update { it.copy(progress = mapOf(key to result)) }
        onResult(result)
    }

    private suspend fun prepare(file: File, release: AndroidRelease, progress: (InstallProgress) -> Unit): ApkMetadataInspector.ApkFacts {
        if (file.isFile) {
            progress(InstallProgress.Verifying("Проверяем сохранённый APK"))
            if (file.length() == release.size) {
                val hash = sha256Of(file)
                if (hash.equals(release.sha256, ignoreCase = true)) {
                    return verifier.verify(ApkDownloader.Result(file, hash, release.size), release)
                }
            }
            file.delete()
        }

        directory.mkdirs()
        val available = runCatching {
            val storage = context.getSystemService(android.os.storage.StorageManager::class.java)
            storage.getAllocatableBytes(storage.getUuidForPath(directory))
        }.getOrElse { android.os.StatFs(directory.path).availableBytes }
        checkApk(release.size in 1..available, NO_SPACE, InstallIssue.STORAGE)
        val partial = File.createTempFile("partial-", ".apk", directory)
        try {
            progress(InstallProgress.Downloading(0, release.size))
            val download = downloader.download(release, partial) {
                progress(InstallProgress.Downloading(it, release.size))
            }
            progress(InstallProgress.Verifying("Проверяем файл и подпись"))
            val facts = verifier.verify(download, release)
            currentCoroutineContext().ensureActive()
            checkApk(partial.renameTo(file), "Не удалось сохранить APK. Проверьте свободное место.", InstallIssue.STORAGE)
            return facts
        } finally {
            partial.delete()
        }
    }

    private suspend fun sha256Of(file: File): String =
        file.inputStream().buffered().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
}
