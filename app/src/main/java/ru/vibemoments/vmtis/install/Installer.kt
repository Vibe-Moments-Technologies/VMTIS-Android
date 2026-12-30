package ru.vibemoments.vmtis.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.publicHttps
import ru.vibemoments.vmtis.catalog.requirePublicHttps
import ru.vibemoments.vmtis.core.InstallIssue
import ru.vibemoments.vmtis.core.InstallProgress.Failed
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.PackageStateReader
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException

/** Reads installed package state. */
class AndroidPackageStateReader(private val context: Context) : PackageStateReader {
    private val pm: PackageManager get() = context.packageManager

    override suspend fun installed(packageName: String): InstalledApp? =
        installedSubset(listOf(packageName))[packageName]

    override suspend fun installedSubset(packageNames: Collection<String>): Map<String, InstalledApp> =
        withContext(Dispatchers.IO) {
            // Some API 37 builds reject direct lookups for visible packages.
            // Scan the visible list at most once per refresh, even on an empty phone.
            val requested = packageNames.toSet()
            val fallback by lazy(LazyThreadSafetyMode.NONE) {
                try {
                    val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
                        pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getInstalledPackages(0)
                    }
                    list.filter { it.packageName in requested }.associateBy { it.packageName }
                } catch (_: Exception) {
                    emptyMap()
                }
            }
            requested.mapNotNull { name ->
                val info = try {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(name, 0)
                    }
                } catch (_: Exception) {
                    fallback[name]
                }
                info?.let { name to toInstalled(it) }
            }.toMap()
        }

    private fun toInstalled(info: PackageInfo): InstalledApp {
        val appInfo = info.applicationInfo
        return InstalledApp(
            packageName = info.packageName,
            versionName = info.versionName ?: "",
            versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong(),
            isSystem = appInfo != null && (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
        )
    }
}

internal class InstallFailure(override val message: String, val issue: InstallIssue = InstallIssue.NETWORK) : IOException(message)

internal const val NO_SPACE = "Недостаточно места. Очистите загрузки в разделе «Другое» и повторите попытку."

internal fun installError(e: Exception): Failed = when {
    e is InstallFailure -> Failed(e.message, e.issue)
    e is SSLException -> Failed("Не удалось проверить защищённое соединение. Проверьте дату и время на устройстве.", InstallIssue.NETWORK)
    e is SocketTimeoutException -> Failed("Сервер долго не отвечает. Проверьте интернет и повторите загрузку.", InstallIssue.NETWORK)
    e is UnknownHostException || e is java.net.ConnectException -> Failed("Не удалось связаться с сервером. Проверьте подключение к интернету.", InstallIssue.NETWORK)
    e is IOException && e.message?.contains("ENOSPC") == true -> Failed(NO_SPACE, InstallIssue.STORAGE)
    e is IOException -> Failed("Не удалось загрузить или сохранить APK. Проверьте подключение и свободное место.")
    else -> Failed("Не удалось подготовить установку. Обновите каталог и попробуйте ещё раз.")
}

internal fun checkApk(ok: Boolean, reason: String, issue: InstallIssue = InstallIssue.INTEGRITY) {
    if (!ok) throw InstallFailure(reason, issue)
}

/** Downloads into a private temporary file owned by the caller. */
class ApkDownloader(
    private val client: okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder()
        .publicHttps()
        .callTimeout(10, TimeUnit.MINUTES)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    data class Result(val file: File, val sha256: String, val bytes: Long)

    suspend fun download(
        release: AndroidRelease,
        target: File,
        onProgress: (Long) -> Unit,
    ): Result = suspendCancellableCoroutine { continuation ->
        // A cancelled job must interrupt connect and read, even before the first byte.
        val active = AtomicReference<Call>()
        continuation.invokeOnCancellation { active.get()?.cancel() }
        continuation.resumeWith(runCatching {
            stream(release, target, onProgress) { call ->
                active.set(call)
                if (!continuation.isActive) call.cancel()
            }
        })
    }

    private fun stream(release: AndroidRelease, target: File, onProgress: (Long) -> Unit, onCall: (Call) -> Unit): Result {
        var currentUrl = release.downloadUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            try {
                requirePublicHttps(currentUrl)
            } catch (_: IllegalArgumentException) {
                throw InstallFailure("Небезопасный адрес APK. Обновите каталог.", InstallIssue.INTEGRITY)
            }
            val request = okhttp3.Request.Builder().url(currentUrl).build()
            val call = client.newCall(request)
            onCall(call)
            call.execute().use { response ->
                if (response.code in REDIRECT_CODES) {
                    checkApk(hop < MAX_REDIRECTS, "Слишком много перенаправлений. Обновите каталог.")
                    val location = response.header("Location") ?: throw InstallFailure("Ссылка на APK недоступна. Обновите каталог.")
                    currentUrl = try {
                        URI(currentUrl).resolve(location).toString()
                    } catch (_: IllegalArgumentException) {
                        throw InstallFailure("Некорректная ссылка на APK. Обновите каталог.", InstallIssue.INTEGRITY)
                    }
                    return@use
                }
                if (response.code != 200) throw InstallFailure(when (response.code) {
                    404, 410 -> "Эта сборка больше недоступна. Обновите каталог."
                    429 -> "Слишком много запросов. Повторите загрузку через несколько минут."
                    else -> "Сервер не отдал APK (HTTP ${response.code}). Повторите загрузку позже."
                })
                val body = response.body
                val declared = body.contentLength()
                checkApk(declared == -1L || declared == release.size, SIZE_MISMATCH)
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                var previousPercent = -1L
                target.outputStream().buffered().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            checkApk(total <= release.size, SIZE_MISMATCH)
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                            val percent = total * 100 / release.size
                            if (previousPercent != percent) {
                                previousPercent = percent
                                onProgress(total)
                            }
                        }
                    }
                }
                checkApk(total == release.size, SIZE_MISMATCH)
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                return Result(target, hex, total)
            }
        }
        error("Слишком много перенаправлений при загрузке APK")
    }

    private companion object {
        const val MAX_REDIRECTS = 4
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

private const val SIZE_MISMATCH = "Размер APK отличается от указанного в каталоге. Установка остановлена. Обновите каталог."

/** Reads real metadata from a downloaded APK: package name, versionName, versionCode, minSdk, signer. */
class ApkMetadataInspector(private val context: Context) {

    data class ApkFacts(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val minSdk: Int?,
        val signerSha256: List<String>,
        internal val matchesInstalledSigner: Boolean = false,
    )

    fun inspect(file: File): ApkFacts {
        val pm = context.packageManager
        val info: PackageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, if (android.os.Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        } ?: throw InstallFailure("Не удалось прочитать APK. Обновите каталог и повторите загрузку.", InstallIssue.INTEGRITY)
        val apkSigners = if (android.os.Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null
        @Suppress("DEPRECATION")
        val signers = (apkSigners ?: info.signatures)?.map { certSha256(it.toByteArray()) } ?: emptyList()
        val minSdk = info.applicationInfo?.minSdkVersion
            ?: throw InstallFailure("Не удалось проверить требования APK к версии Android.", InstallIssue.INTEGRITY)
        checkApk(signers.isNotEmpty(), "Не удалось проверить подпись APK. Установка остановлена.")
        checkApk(minSdk <= android.os.Build.VERSION.SDK_INT, "Для приложения нужен Android API $minSdk или выше.", InstallIssue.INCOMPATIBLE)
        java.util.zip.ZipFile(file).use { apk ->
            var nativeCode = false
            val supported = apk.entries().asSequence().map { it.name }
                .filter { it.startsWith("lib/") && it.endsWith(".so") && it.count { c -> c == '/' } == 2 }
                .any {
                    nativeCode = true
                    it.substringAfter('/').substringBefore('/') in android.os.Build.SUPPORTED_ABIS
                }
            checkApk(!nativeCode || supported, "Сборка не поддерживает процессор устройства. Выберите другой канал.", InstallIssue.INCOMPATIBLE)
        }
        // Check the installed signer before showing Android's installer. A rotated
        // single signer is allowed only if Android reports the predecessor in the APK.
        val installed = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(info.packageName, if (android.os.Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        if (installed != null) {
            val existing = if (android.os.Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else null
            @Suppress("DEPRECATION")
            val current = (existing ?: installed.signatures).orEmpty().toSet()
            val history = if (android.os.Build.VERSION.SDK_INT >= 28) info.signingInfo?.signingCertificateHistory else null
            @Suppress("DEPRECATION")
            val matches = current.isNotEmpty() && (current == (apkSigners ?: info.signatures).orEmpty().toSet() ||
                (signers.size == 1 && current.size == 1 && current.first() in history.orEmpty()))
            checkApk(matches, "Подпись обновления не совпадает с подписью установленного приложения. Запросите совместимую сборку у разработчика.", InstallIssue.INCOMPATIBLE)
        }
        return ApkFacts(
            packageName = info.packageName,
            versionName = info.versionName ?: "",
            versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong(),
            minSdk = minSdk,
            signerSha256 = signers,
            matchesInstalledSigner = installed != null,
        )
    }

    private fun certSha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Verifies the downloaded file against the release claims before install. */
class ApkVerifier(private val inspector: ApkMetadataInspector) {

    fun verify(download: ApkDownloader.Result, release: AndroidRelease): ApkMetadataInspector.ApkFacts {
        checkDownload(download, release)
        val facts = inspector.inspect(download.file)
        checkMetadata(facts, release)
        return facts
    }
}

internal fun checkDownload(download: ApkDownloader.Result, release: AndroidRelease) {
    checkApk(download.bytes == release.size, SIZE_MISMATCH)
    checkApk(download.sha256.equals(release.sha256, ignoreCase = true),
        "Не совпала контрольная сумма APK. Установка остановлена. Обновите каталог.")
}

internal fun checkMetadata(facts: ApkMetadataInspector.ApkFacts, release: AndroidRelease) {
    checkApk(facts.packageName == release.packageName, "Получен APK другого приложения. Установка остановлена.")
    checkApk(facts.versionCode == release.versionCode && facts.versionName == release.version,
        "Версия APK отличается от указанной. Обновите каталог.")
    checkApk(release.minSdk == null || facts.minSdk == release.minSdk, "Требования APK к Android не совпадают с каталогом.")
    release.signingCertificateSha256?.let { expected ->
        checkApk(facts.signerSha256.singleOrNull().equals(expected, ignoreCase = true),
            "Сертификат APK не совпадает с указанным в каталоге. Установка остановлена.")
    }
}
