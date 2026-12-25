package ru.vibemoments.vmtis.install

import android.content.Context
import ru.vibemoments.vmtis.catalog.STORE_ID
import ru.vibemoments.vmtis.catalog.storeSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.updateStatusFor
import java.io.File
import java.security.MessageDigest

/**
 * Single-owner, cancellable APK download + verified cache + system installer handoff.
 *
 * Guarantees:
 * - At most one active download for the whole app.
 * - Download is tied to a specific (sourceId, release); changing channel cancels it.
 * - A completed file is cached under its SHA-256 and re-verified before reuse.
 * - No bypass of Android consent, signature or downgrade checks.
 */
class InstallCoordinator(
    private val context: Context,
    private val packageState: PackageStateReader,
) {
    data class ActiveTask(val key: String, val job: Job, val call: okhttp3.Call)

    data class State(
        val progress: Map<String, InstallProgress> = emptyMap(),
        val cachedKeys: Set<String> = emptySet(),
        val activeKey: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val downloader = ApkDownloader(context)
    private val verifier = ApkVerifier(ApkMetadataInspector(context))
    private val handoff = PackageInstallerHandoff(context)
    private var active: ActiveTask? = null

    /** Called before the first install of an unverified publisher. */
    var onTrustWarning: suspend (AndroidRelease, List<String>) -> Boolean = { _, _ -> false }

    init {
        refreshCacheIndex()
    }

    fun keyOf(sourceId: String, release: AndroidRelease): String = "$sourceId:${release.packageName}:${release.versionCode}"

    fun cacheFile(release: AndroidRelease): File =
        File(File(context.cacheDir, "downloads"), "${release.packageName}-${release.versionCode}-${release.sha256.take(12)}.apk")

    fun refreshCacheIndex() {
        val keys = runCatching {
            File(context.cacheDir, "downloads").listFiles().orEmpty()
                .filter { it.isFile && it.length() > 0 }
                .mapNotNull { file -> parseKey(file.name) }
                .toSet()
        }.getOrDefault(emptySet())
        _state.update { it.copy(cachedKeys = keys) }
    }

    /** Cache index key: packageName:versionCode (source-independent, verified by SHA-256). */
    private fun parseKey(name: String): String? {
        val m = Regex("^([A-Za-z0-9_.-]+)-(\\d+)-([0-9a-f]{12})\\.apk$").find(name) ?: return null
        return "${m.groupValues[1]}:${m.groupValues[2]}"
    }

    fun cacheKey(release: AndroidRelease): String = "${release.packageName}:${release.versionCode}"

    /** True when a fully verified APK is available in the local cache for this release. */
    fun isCached(release: AndroidRelease): Boolean {
        val file = cacheFile(release)
        if (!file.exists() || file.length() != release.size) return false
        return runCatching { sha256Of(file).equals(release.sha256, ignoreCase = true) }.getOrDefault(false)
    }

    /** Reset transient progress after the user declines the trust dialog; keep cached file. */
    fun clearTransientProgress() {
        active = null
        _state.update { it.copy(activeKey = null, progress = emptyMap()) }
        refreshCacheIndex()
    }

    /** Remove all cached APKs (settings action). */
    fun clearCache() {
        runCatching { File(context.cacheDir, "downloads").listFiles().orEmpty().forEach { it.delete() } }
        refreshCacheIndex()
    }

    /** Cancel the active download (or handoff wait) and delete its partial file. */
    suspend fun cancel() {
        val task = active ?: return
        active = null
        task.call.cancel()
        task.job.cancelAndJoin()
        _state.update {
            it.copy(
                activeKey = null,
                progress = it.progress + (task.key to InstallProgress.Idle),
            )
        }
    }

    /**
     * Ensures a verified APK exists for [release], then hands it to Android's installer.
     * Cancels any previous task first (including a different channel).
     */
    suspend fun downloadAndInstall(
        sourceId: String,
        release: AndroidRelease,
        onResult: (InstallProgress) -> Unit,
    ) {
        val key = keyOf(sourceId, release)
        if (active?.key == key) return // ignore duplicate tap
        cancel()

        val installed: InstalledApp? = packageState.installed(release.packageName)
        when (updateStatusFor(installed, release)) {
            UpdateStatus.DOWNGRADE_OR_SAME_FAMILY -> {
                val p = InstallProgress.Failed("Android блокирует установку APK с более низким versionCode")
                _state.update { it.copy(progress = it.progress + (key to p)) }
                onResult(p)
                return
            }
            UpdateStatus.UP_TO_DATE -> {
                val p = InstallProgress.Failed("Уже установлена актуальная версия ${release.version}")
                _state.update { it.copy(progress = it.progress + (key to p)) }
                onResult(p)
                return
            }
            else -> Unit
        }

        val job = kotlinx.coroutines.currentCoroutineContext()[Job]
            ?: error("downloadAndInstall must run in a coroutine with a Job")
        var currentCall: okhttp3.Call? = null
        active = ActiveTask(key, job, object : okhttp3.Call by NoopCall() {})

        try {
            val file = cacheFile(release)
            val facts = if (!withContext(Dispatchers.IO) { isCached(release) }) {
                if (file.exists()) file.delete()
                _state.update { it.copy(activeKey = key, progress = it.progress + (key to InstallProgress.Downloading(0, release.size))) }
                onResult(InstallProgress.Downloading(0, release.size))
                val result = withContext(Dispatchers.IO) {
                    downloader.download(release, onProgress = { read, total, call ->
                        currentCall = call
                        active = active?.copy(call = call)
                        if (!call.isCanceled()) {
                            val p = InstallProgress.Downloading(read, total)
                            _state.update { it.copy(progress = it.progress + (key to p)) }
                            onResult(p)
                        }
                    })
                }
                active = ActiveTask(key, job, currentCall ?: active!!.call)
                val verified = withContext(Dispatchers.IO) { verifier.verify(result, release) }
                // Move to canonical cache path
                if (file.exists()) file.delete()
                check(result.file.renameTo(file)) { "Не удалось сохранить APK" }
                verified
            } else {
                withContext(Dispatchers.IO) { verifier.verify(ApkDownloader.Result(file, sha256Of(file), file.length()), release) }
            }
            refreshCacheIndex()
            _state.update { it.copy(progress = it.progress + (key to InstallProgress.Verifying("Готово к установке"))) }

            if (installed == null) {
                val consent = onTrustWarning(release, facts.signerSha256)
                if (!consent) {
                    val p = InstallProgress.Failed("Установка отменена: подлинность издателя не подтверждена")
                    _state.update { it.copy(activeKey = null, progress = it.progress + (key to p)) }
                    onResult(p)
                    return
                }
            }

            if (release.packageName == context.packageName) {
                require(sourceId == STORE_ID && facts.signerSha256.singleOrNull() == context.storeSigner()) {
                    "Источник или подпись обновления VMTIS не совпадает"
                }
            }
            val statusText = handoff.install(file)
            val final = if (statusText.startsWith("Передано")) {
                InstallProgress.Installed // system installer owns the rest; refresh on package event / resume
            } else {
                InstallProgress.Failed(statusText)
            }
            _state.update { it.copy(activeKey = null, progress = it.progress + (key to final)) }
            onResult(final)
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (fileExists(cacheFile(release)) && !isCached(release)) cacheFile(release).delete()
            throw e
        } catch (e: Exception) {
            val detail = e.message ?: e::class.simpleName ?: "Неизвестная ошибка"
            val p = InstallProgress.Failed("Ошибка: $detail")
            _state.update { it.copy(activeKey = null, progress = it.progress + (key to p)) }
            onResult(p)
        } finally {
            if (active?.key == key) active = null
            _state.update { it.copy(activeKey = null) }
        }
    }

    /** Install directly from a cached, verified file (no download). */
    suspend fun installCached(
        sourceId: String,
        release: AndroidRelease,
        onResult: (InstallProgress) -> Unit,
    ) = downloadAndInstall(sourceId, release, onResult)

    private fun fileExists(f: File) = runCatching { f.exists() }.getOrDefault(false)

    private fun sha256Of(file: File): String =
        file.inputStream().buffered().use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }

    /** Placeholder to satisfy delegation; replaced by the real call as soon as download starts. */
    private class NoopCall : okhttp3.Call {
        override fun cancel() = Unit
        override fun isCanceled(): Boolean = false
        override fun isExecuted(): Boolean = false
        override fun clone(): okhttp3.Call = this
        override fun execute(): okhttp3.Response = error("unused")
        override fun enqueue(responseCallback: okhttp3.Callback) = error("unused")
        override fun request(): Request = error("unused")
        override fun timeout(): okio.Timeout = okio.Timeout()
    }
}
