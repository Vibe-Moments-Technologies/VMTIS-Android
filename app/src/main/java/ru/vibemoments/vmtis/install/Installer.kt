package ru.vibemoments.vmtis.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import ru.vibemoments.vmtis.catalog.AndroidRelease
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Reads installed package state. */
class AndroidPackageStateReader(private val context: Context) : ru.vibemoments.vmtis.core.PackageStateReader {
    private val pm: PackageManager get() = context.packageManager

    override suspend fun installed(packageName: String): ru.vibemoments.vmtis.core.InstalledApp? = read(packageName)

    override suspend fun installedSubset(packageNames: Collection<String>): Map<String, ru.vibemoments.vmtis.core.InstalledApp> =
        packageNames.mapNotNull { pkg -> read(pkg)?.let { pkg to it } }.toMap()

    /** Synchronous read for UI action derivation (PackageManager query is fast). */
    fun installedVersionCode(packageName: String): Long? = read(packageName)?.versionCode

    private fun read(packageName: String): ru.vibemoments.vmtis.core.InstalledApp? = runCatching {
        val info: PackageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        toInstalled(info)
    }.getOrElse { e ->
        // Fallback: some API 37 builds reject getPackageInfo for visible packages; scan installed list.
        val fromList = runCatching {
            val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            list.firstOrNull { it.packageName == packageName }?.let { toInstalled(it) }
        }.getOrNull()
        fromList
    }

    private fun toInstalled(info: PackageInfo): ru.vibemoments.vmtis.core.InstalledApp {
        val appInfo = info.applicationInfo
        return ru.vibemoments.vmtis.core.InstalledApp(
            packageName = info.packageName,
            versionName = info.versionName ?: "",
            versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong(),
            isSystem = appInfo != null && (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
        )
    }
}

/**
 * Streams an APK to private app storage while computing SHA-256 and byte count.
 * Every redirect hop is validated (HTTPS, no credentials, max 4 hops).
 */
class ApkDownloader(
    private val context: Context,
    private val client: okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    data class Result(val file: File, val sha256: String, val bytes: Long)

    fun download(
        release: AndroidRelease,
        onProgress: (read: Long, total: Long, call: okhttp3.Call) -> Unit,
    ): Result {
        var currentUrl = release.downloadUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            requireHttps(currentUrl)
            val request = okhttp3.Request.Builder().url(currentUrl).build()
            val call = client.newCall(request)
            call.execute().use { response ->
                if (response.code in REDIRECT_CODES) {
                    require(hop < MAX_REDIRECTS) { "Слишком много перенаправлений при загрузке APK" }
                    val location = response.header("Location") ?: error("Редирект без Location")
                    currentUrl = URI(currentUrl).resolve(location).toString()
                    return@use
                }
                require(response.isSuccessful) { "HTTP ${response.code}" }
                val body = response.body ?: error("Пустой ответ при загрузке APK")
                val declared = body.contentLength()
                if (declared > 0 && declared != release.size) {
                    error("Размер сервера ($declared) не совпадает с заявленным (${release.size})")
                }
                val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
                val target = File(dir, "partial-${release.packageName}-${release.versionCode}.apk")
                if (target.exists()) target.delete()
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                target.outputStream().buffered().use { out ->
                    body.byteStream().use { input: InputStream ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            require(total <= release.size) { "Файл превышает заявленный размер" }
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                            onProgress(total, release.size, call)
                        }
                    }
                }
                require(total == release.size) { "Скачано $total байт, ожидалось ${release.size}" }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                return Result(target, hex, total)
            }
        }
        error("Слишком много перенаправлений при загрузке APK")
    }

    private fun requireHttps(raw: String) {
        val uri = URI(raw)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Разрешены только HTTPS-ссылки без логина и пароля"
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 4
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

/** Reads real metadata from a downloaded APK: package name, versionName, versionCode, minSdk, signer. */
class ApkMetadataInspector(private val context: Context) {

    data class ApkFacts(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val minSdk: Int?,
        val signerSha256: List<String>,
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
        } ?: error("Не удалось прочитать APK")
        val si = if (android.os.Build.VERSION.SDK_INT >= 28) info.signingInfo else null
        @Suppress("DEPRECATION")
        val signers = (si?.apkContentsSigners ?: info.signatures)?.map { certSha256(it.toByteArray()) } ?: emptyList()
        val minSdk = if (android.os.Build.VERSION.SDK_INT >= 24) info.applicationInfo?.minSdkVersion else null
        require(signers.isNotEmpty()) { "Не удалось проверить подпись APK" }
        require((minSdk ?: 1) <= android.os.Build.VERSION.SDK_INT) { "Для приложения нужен Android API $minSdk или выше" }
        java.util.zip.ZipFile(file).use { apk ->
            val abis = apk.entries().asSequence().map { it.name }
                .filter { it.startsWith("lib/") && it.endsWith(".so") && it.count { c -> c == '/' } == 2 }
                .map { it.split('/')[1] }.toSet()
            require(abis.isEmpty() || android.os.Build.SUPPORTED_ABIS.any { it in abis }) {
                "Сборка не поддерживает процессор устройства. Доступны версии для ${abis.joinToString()}"
            }
        }
        return ApkFacts(
            packageName = info.packageName,
            versionName = info.versionName ?: "",
            versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong(),
            minSdk = minSdk,
            signerSha256 = signers,
        )
    }

    private fun certSha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Verifies the downloaded file against the release claims before install. */
class ApkVerifier(private val inspector: ApkMetadataInspector) {

    fun verify(download: ApkDownloader.Result, release: AndroidRelease): ApkMetadataInspector.ApkFacts {
        require(download.bytes == release.size) { "Размер не совпадает" }
        require(download.sha256.equals(release.sha256, ignoreCase = true)) { "SHA-256 не совпадает" }
        val facts = inspector.inspect(download.file)
        require(facts.packageName == release.packageName) { "packageName в APK не совпадает с фидом" }
        require(facts.versionCode == release.versionCode) { "versionCode в APK не совпадает с фидом" }
        require(facts.versionName == release.version) { "versionName в APK не совпадает с фидом" }
        release.minSdk?.let { claimed -> facts.minSdk?.let { actual -> require(actual == claimed) { "minSdk в APK не совпадает" } } }
        val claimedSigner = release.signingCertificateSha256
        if (claimedSigner != null) {
            require(facts.signerSha256.any { it.equals(claimedSigner, ignoreCase = true) }) {
                "Сертификат подписи APK не совпадает с заявленным в фиде"
            }
        }
        return facts
    }

    fun trustIsUnverified(release: AndroidRelease): Boolean = release.signingCertificateSha256 == null
}
