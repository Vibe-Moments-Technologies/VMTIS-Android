package ru.vibemoments.vmtis.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

enum class Channel(val wireName: String, val label: String) {
    STABLE("stable", "Stable"), BETA("beta", "Beta"), PREVIEW("preview", "Dev");

    companion object {
        fun fromWire(value: String?) = entries.firstOrNull { it.wireName == value?.lowercase() }
    }
}

data class AndroidRelease(
    val name: String,
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val channel: Channel,
    val downloadUrl: String,
    val sha256: String,
    val size: Long,
    val signingCertificateSha256: String?,
)

data class AndroidSource(
    val name: String,
    val identifier: String?,
    val sourceUrl: String,
    val releases: List<AndroidRelease>,
)

data class FeedParseResult(val source: AndroidSource?, val skippedEntries: Int = 0, val error: String? = null)

object AndroidSourceParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }
    private val sha256 = Regex("^[0-9a-fA-F]{64}$")

    fun parse(body: String, requestedUrl: String): FeedParseResult = try {
        requireHttps(requestedUrl)
        val root = json.parseToJsonElement(body).jsonObject
        require(root["schemaVersion"]?.jsonPrimitive?.content == "1") { "Поддерживается schemaVersion 1" }
        require(root["platform"]?.jsonPrimitive?.content == "android") { "Источник не предназначен для Android" }
        val apps = root["apps"]?.jsonArray ?: error("В фиде отсутствует apps")
        val valid = mutableListOf<AndroidRelease>()
        var skipped = 0
        apps.forEach { raw ->
            try {
                val item = raw.jsonObject
                val packageName = required(item, "packageName")
                require(packageName.matches(Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")))
                val version = required(item, "version")
                val versionCode = item.long("versionCode")
                val channel = Channel.fromWire(item.string("channel")) ?: error("Канал не поддерживается")
                val download = required(item, "downloadURL").also(::requireHttps)
                val hash = required(item, "sha256")
                require(sha256.matches(hash)) { "Некорректный SHA-256" }
                val size = item.long("size")
                require(versionCode > 0 && size > 0)
                valid += AndroidRelease(
                    name = item.string("name")?.takeIf(String::isNotBlank) ?: packageName,
                    packageName = packageName,
                    version = version,
                    versionCode = versionCode,
                    channel = channel,
                    downloadUrl = download,
                    sha256 = hash.lowercase(),
                    size = size,
                    signingCertificateSha256 = item.string("signingCertificateSha256")?.takeIf(sha256::matches)?.lowercase(),
                )
            } catch (_: Exception) { skipped++ }
        }
        require(valid.isNotEmpty()) { "В фиде нет пригодных Android-записей" }
        val duplicates = valid.groupBy { it.packageName to it.channel }.filterValues { it.size > 1 }
        require(duplicates.isEmpty()) { "Для packageName и канала найдены неоднозначные записи" }
        FeedParseResult(AndroidSource(
            name = root.string("name")?.takeIf(String::isNotBlank) ?: URI(requestedUrl).host.orEmpty(),
            identifier = root.string("identifier"),
            sourceUrl = requestedUrl,
            releases = valid,
        ), skipped)
    } catch (e: Exception) {
        FeedParseResult(null, error = e.message ?: "Не удалось прочитать Android-фид")
    }

    private fun required(obj: JsonObject, key: String) = obj.string(key)?.takeIf(String::isNotBlank)
        ?: error("Отсутствует обязательное поле $key")
    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.long(key: String) = this[key]?.jsonPrimitive?.longOrNull ?: error("Некорректное поле $key")
    private fun requireHttps(raw: String) {
        val uri = URI(raw)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Разрешены только HTTPS-ссылки без логина и пароля"
        }
    }
}

class FeedClient {
    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    fun fetch(url: String): FeedParseResult {
        return try {
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "HTTP ${response.code}" }
                val body = response.body ?: error("Пустой ответ источника")
                require(body.contentLength() in 0..1_048_576) { "Размер фида превышает 1 MiB" }
                AndroidSourceParser.parse(body.string(), url)
            }
        } catch (e: Exception) {
            FeedParseResult(null, error = e.message ?: "Ошибка сети")
        }
    }
}
