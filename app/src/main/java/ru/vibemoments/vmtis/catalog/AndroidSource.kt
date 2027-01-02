package ru.vibemoments.vmtis.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/** Distribution channel of an app record. Mirrors the v1 `channel` field. */
enum class Channel(val wireName: String, val label: String) {
    STABLE("stable", "Stable"),
    BETA("beta", "Beta"),
    PREVIEW("preview", "Dev");

    companion object {
        fun fromWire(value: String?): Channel? = entries.firstOrNull { it.wireName == value?.lowercase() }
    }
}

/**
 * A v1 APK record. Malformed display fields are ignored. Invalid verification
 * metadata, including a supplied signing fingerprint, disqualifies the record.
 */
data class AndroidRelease(
    val name: String,
    val developerName: String?,
    val description: String?,
    val iconUrl: String?,
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val channel: Channel,
    val downloadUrl: String,
    val sha256: String,
    val size: Long,
    val signingCertificateSha256: String?,
    val versionDate: String?,
    val tintColor: String?,
    val minSdk: Int?,
    val releaseNotes: String?,
)

/** A parsed v1 source (official or user-added). */
data class AndroidSource(
    val name: String,
    val identifier: String?,
    val sourceUrl: String,
    val releases: List<AndroidRelease>,
) {
    /** Releases grouped by package name, each channel collapsed to its highest versionCode. */
    fun groupedApps(): List<GroupedApp> = releases
        .groupBy { it.packageName }
        .map { (pkg, list) ->
            val best = list
                .groupBy { it.channel }
                .mapValues { (_, chans) -> chans.maxBy { it.versionCode } }
            GroupedApp(packageName = pkg, byChannel = best)
        }
        .sortedBy { it.packageName }
}

/** One installable package within a source, with at most one release per channel. */
data class GroupedApp(
    val packageName: String,
    val byChannel: Map<Channel, AndroidRelease>,
) {
    val displayName: String get() = byChannel.values.first().name
    fun latestAllowedBy(channel: Channel, deviceApi: Int = Int.MAX_VALUE): AndroidRelease? = byChannel.values
        .filter { it.channel <= channel && (it.minSdk ?: 1) <= deviceApi }
        .maxByOrNull { it.versionCode }
}

/** Outcome of parsing a feed. `source` is null when the whole feed is unusable. */
data class FeedParseResult(
    val source: AndroidSource?,
    val skippedEntries: Int = 0,
    val error: String? = null,
) {
    val isSuccess: Boolean get() = source != null
}

object AndroidSourceParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }
    private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")
    private val packageRegex = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val controls = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
    private val tintRegex = Regex("^#?[0-9a-fA-F]{6}$")
    private const val MAX_APPS = 1000

    fun parse(body: String, requestedUrl: String): FeedParseResult = try {
        requirePublicHttps(requestedUrl)
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { error("Ответ не является JSON-объектом") }

        // schemaVersion must be strictly the supported version (integer 1).
        require(root["schemaVersion"] == JsonPrimitive(1)) { "Обновите магазин для поддержки этой версии каталога." }
        require(root.string("platform") == "android") {
            "Источник не предназначен для Android"
        }

        val apps = root["apps"] as? JsonArray ?: error("В каталоге нет списка приложений.")
        require(apps.size <= MAX_APPS) { "Слишком много записей в фиде" }

        val valid = mutableListOf<AndroidRelease>()
        val rejected = mutableListOf<JsonObject?>()
        apps.forEach { raw ->
            val parsed = runCatching { parseRecord(raw.jsonObject) }.getOrNull()
            if (parsed == null) rejected += raw as? JsonObject else valid += parsed
        }
        require(valid.isNotEmpty()) { "Нет подходящих сборок для Android." }

        val duplicates = valid.groupBy { it.packageName to it.channel }.filterValues { it.size > 1 }
        require(duplicates.isEmpty()) { "Для одного приложения есть несколько версий в одном канале." }

        // Ignore the old dev record only when superseded by a valid preview of the same package.
        val previews = valid.filter { it.channel == Channel.PREVIEW }.associate { it.packageName to it.versionCode }
        val skipped = rejected.count { item ->
            val newer = previews[item?.string("packageName")]
            item?.string("channel") != "dev" || newer == null ||
                newer <= (runCatching { item.long("versionCode") }.getOrNull() ?: Long.MAX_VALUE)
        }
        FeedParseResult(
            source = AndroidSource(
                name = root.label("name")
                    ?: URI(requestedUrl).host.orEmpty(),
                identifier = root.label("identifier"),
                sourceUrl = requestedUrl,
                releases = valid,
            ),
            skippedEntries = skipped,
        )
    } catch (e: Exception) {
        FeedParseResult(null, error = e.message ?: "Не удалось прочитать Android-фид")
    }

    private fun parseRecord(item: JsonObject): AndroidRelease {
        val packageName = item.required("packageName")
        require(packageName.length <= 255 && packageName.matches(packageRegex)) { "Некорректный packageName" }
        val version = item.required("version")
        require(version.length <= 128 && !controls.containsMatchIn(version))
        val versionCode = item.long("versionCode")
        require(versionCode > 0) { "versionCode должен быть положительным" }
        val channel = Channel.fromWire(item.string("channel")) ?: error("Канал не поддерживается")
        val download = item.required("downloadURL").also(::requirePublicHttps)
        val hash = item.required("sha256")
        require(sha256Regex.matches(hash)) { "Некорректный SHA-256" }
        val size = item.long("size")
        require(size > 0) { "size должен быть положительным" }

        return AndroidRelease(
            name = item.label("name") ?: packageName,
            developerName = item.label("developerName"),
            description = item.text("localizedDescription"),
            iconUrl = item.string("iconURL")?.takeIf { runCatching { requirePublicHttps(it) }.isSuccess },
            packageName = packageName,
            version = version,
            versionCode = versionCode,
            channel = channel,
            downloadUrl = download,
            sha256 = hash.lowercase(),
            size = size,
            signingCertificateSha256 = if ("signingCertificateSha256" in item)
                item.required("signingCertificateSha256").also { require(sha256Regex.matches(it)) }.lowercase()
            else null,
            versionDate = item.string("versionDate")?.takeIf { isIso8601(it) },
            tintColor = item.string("tintColor")?.removePrefix("#")?.takeIf { tintRegex.matches("#$it") },
            minSdk = if ("minSdk" in item) item.long("minSdk").also { require(it in 1..Int.MAX_VALUE) }.toInt() else null,
            releaseNotes = item.text("releaseNotes"),
        )
    }

    private fun JsonObject.required(key: String) =
        string(key)?.takeIf(String::isNotBlank) ?: error("Отсутствует обязательное поле $key")

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }
        ?.content?.toLongOrNull() ?: error("Некорректное поле $key")

    private fun JsonObject.label(key: String) = string(key)?.take(120)?.replace(controls, " ")?.trim()?.ifBlank { null }
    private fun JsonObject.text(key: String) = string(key)?.take(8192)?.replace("\r\n", "\n")
        ?.replace(controls) { if (it.value == "\n") "\n" else " " }?.trim()?.ifBlank { null }

    private fun isIso8601(value: String): Boolean =
        runCatching { OffsetDateTime.parse(value) }.isSuccess
}

/**
 * HTTP client for v1 feeds with strict, manual redirect handling: every hop must be
 * an absolute HTTPS URL without credentials, redirects are capped, and the body
 * size is bounded.
 */
class FeedClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .publicHttps()
        .build(),
) {
    fun fetch(url: String): FeedParseResult {
        return try {
            val (finalUrl, body) = downloadText(url)
            AndroidSourceParser.parse(body, finalUrl)
        } catch (_: java.net.SocketTimeoutException) {
            FeedParseResult(null, error = "Источник долго не отвечает. Повторите попытку позже.")
        } catch (_: javax.net.ssl.SSLException) {
            FeedParseResult(null, error = "Не удалось подтвердить безопасность соединения.")
        } catch (_: Exception) {
            FeedParseResult(null, error = "Не удалось загрузить каталог. Проверьте адрес и подключение.")
        }
    }

    private fun downloadText(startUrl: String): Pair<String, String> {
        var url = startUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            requirePublicHttps(url)
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code in REDIRECT_CODES) {
                    require(hop < MAX_REDIRECTS) { "Слишком много перенаправлений" }
                    val location = response.header("Location") ?: error("Редирект без Location")
                    url = URI(url).resolve(location).toString()
                } else {
                    require(response.isSuccessful)
                    val body = response.body
                    body.requireWithin(FEED_BYTES)
                    return url to body.source().readUtf8()
                }
            }
        }
        error("Слишком много перенаправлений")
    }

    private companion object {
        const val MAX_REDIRECTS = 4
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
