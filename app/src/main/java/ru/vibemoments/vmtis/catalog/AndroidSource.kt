package ru.vibemoments.vmtis.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
 * One installable APK record parsed from a v1 feed. Only fields that are validated
 * are kept; optional fields that fail validation are dropped (null) rather than
 * rejecting the whole record.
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
    fun latestAllowedBy(channel: Channel): AndroidRelease? = byChannel.values
        .filter { it.channel.ordinal <= channel.ordinal }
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
    private val tintRegex = Regex("^#?[0-9a-fA-F]{6}$")
    private const val MAX_APPS = 1000

    fun parse(body: String, requestedUrl: String): FeedParseResult = try {
        requireHttpsUrl(requestedUrl)
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { error("Ответ не является JSON-объектом") }

        // schemaVersion must be strictly the supported version (integer 1).
        val schema = root["schemaVersion"]?.jsonPrimitive?.longOrNull
            ?: root["schemaVersion"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        require(schema == 1L) { "Поддерживается только schemaVersion 1" }
        require(root["platform"]?.jsonPrimitive?.contentOrNull.equals("android", true)) {
            "Источник не предназначен для Android"
        }

        val apps = root["apps"]?.jsonArray ?: error("В фиде отсутствует массив apps")
        require(apps.size <= MAX_APPS) { "Слишком много записей в фиде" }

        val valid = mutableListOf<AndroidRelease>()
        var skipped = 0
        apps.forEach { raw ->
            val parsed = runCatching { parseRecord(raw.jsonObject) }.getOrNull()
            if (parsed == null) skipped++ else valid += parsed
        }
        require(valid.isNotEmpty()) { "В фиде нет пригодных Android-записей" }

        val duplicates = valid.groupBy { it.packageName to it.channel }.filterValues { it.size > 1 }
        require(duplicates.isEmpty()) { "Для packageName и канала найдены неоднозначные записи" }

        FeedParseResult(
            source = AndroidSource(
                name = root.string("name")?.takeIf(String::isNotBlank)
                    ?: URI(requestedUrl).host.orEmpty(),
                identifier = root.string("identifier")?.takeIf(String::isNotBlank),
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
        require(packageName.matches(packageRegex)) { "Некорректный packageName" }
        val version = item.required("version")
        val versionCode = item.long("versionCode")
        require(versionCode > 0) { "versionCode должен быть положительным" }
        val channel = Channel.fromWire(item.string("channel")) ?: error("Канал не поддерживается")
        val download = item.required("downloadURL").also(::requireHttpsUrl)
        val hash = item.required("sha256")
        require(sha256Regex.matches(hash)) { "Некорректный SHA-256" }
        val size = item.long("size")
        require(size > 0) { "size должен быть положительным" }

        return AndroidRelease(
            name = item.string("name")?.takeIf(String::isNotBlank) ?: packageName,
            developerName = item.string("developerName")?.takeIf(String::isNotBlank),
            description = item.string("localizedDescription")?.takeIf(String::isNotBlank),
            iconUrl = item.string("iconURL")?.takeIf { isSafeHttps(it) },
            packageName = packageName,
            version = version,
            versionCode = versionCode,
            channel = channel,
            downloadUrl = download,
            sha256 = hash.lowercase(),
            size = size,
            signingCertificateSha256 = item.string("signingCertificateSha256")
                ?.takeIf { sha256Regex.matches(it) }?.lowercase(),
            versionDate = item.string("versionDate")?.takeIf { isIso8601(it) },
            tintColor = item.string("tintColor")?.removePrefix("#")?.takeIf { tintRegex.matches("#$it") },
            minSdk = item.int("minSdk")?.takeIf { it > 0 },
            releaseNotes = item.string("releaseNotes")?.takeIf(String::isNotBlank),
        )
    }

    private fun JsonObject.required(key: String) =
        string(key)?.takeIf(String::isNotBlank) ?: error("Отсутствует обязательное поле $key")

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull ?: error("Некорректное поле $key")
    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull

    private fun isIso8601(value: String): Boolean =
        runCatching { OffsetDateTime.parse(value) }.isSuccess

    private fun isSafeHttps(raw: String): Boolean =
        runCatching { requireHttpsUrl(raw) }.isSuccess

    private fun requireHttpsUrl(raw: String) {
        val uri = URI(raw)
        require(uri.scheme.equals("https", true)) { "Разрешены только HTTPS-ссылки" }
        require(!uri.host.isNullOrBlank()) { "Ссылка без хоста" }
        require(uri.userInfo == null) { "Ссылки с логином/паролем запрещены" }
    }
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
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    fun fetch(url: String): FeedParseResult {
        return try {
            val (finalUrl, body) = downloadText(url)
            AndroidSourceParser.parse(body, finalUrl)
        } catch (e: Exception) {
            FeedParseResult(null, error = e.message ?: "Ошибка сети")
        }
    }

    private fun downloadText(startUrl: String): Pair<String, String> {
        var url = startUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            requireHttps(url)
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
                    require(response.isSuccessful) { "HTTP ${response.code}" }
                    val body = response.body ?: error("Пустой ответ источника")
                    val declared = body.contentLength()
                    require(declared == -1L || declared in 0..MAX_BYTES) { "Размер фида превышает лимит" }
                    val text = body.source().let { src ->
                        val buffer = okio.Buffer()
                        var total = 0L
                        while (true) {
                            val read = src.read(buffer, 8192)
                            if (read == -1L) break
                            total += read
                            require(total <= MAX_BYTES) { "Размер фида превышает лимит" }
                        }
                        buffer.readUtf8()
                    }
                    return url to text
                }
            }
        }
        error("Слишком много перенаправлений")
    }

    private fun requireHttps(raw: String) {
        val uri = URI(raw)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Разрешены только HTTPS-ссылки без логина и пароля"
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 4
        const val MAX_BYTES = 1_048_576L
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
