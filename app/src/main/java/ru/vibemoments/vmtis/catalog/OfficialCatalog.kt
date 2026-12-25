package ru.vibemoments.vmtis.catalog

import android.content.Context
import ru.vibemoments.vmtis.BuildConfig
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

const val STORE_ID = "vmtis"
private const val STORE_URL = "https://raw.githubusercontent.com/Vibe-Moments-Technologies/VMTIS-Android/gh-pages/vmtis-android.json"

@Suppress("DEPRECATION")
internal fun Context.storeSigner(): String {
    val signer = packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNATURES)
        .signatures?.singleOrNull() ?: error("Не удалось определить подпись VMTIS")
    return MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** One official source entry from the hand-maintained web catalog. */
data class CatalogEntry(val id: String, val url: String)

/** Parsed official catalog (web/catalog.json). */
data class OfficialCatalog(val sources: List<CatalogEntry>) {
    companion object {
        /**
         * Bundled fallback, kept in sync with web/catalog.json. The app never trusts
         * remote catalog content to add sources; this is the approved official set.
         */
        val BUNDLED = OfficialCatalog(
            listOf(
                CatalogEntry(
                    id = "krasava",
                    url = "https://raw.githubusercontent.com/Vibe-Moments-Technologies/krasava-app/gh-pages/apps-android.json",
                ),
                CatalogEntry(
                    id = "poisk-mirea",
                    url = "https://vibe-moments-technologies.github.io/poisk-mirea-app/apps-android.json",
                ),
            ),
        )
    }
}

object OfficialCatalogParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parse(body: String): OfficialCatalog {
        val root = json.parseToJsonElement(body).jsonObject
        val schema = root["schemaVersion"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        require(schema == 1) { "Неизвестная версия каталога" }
        val sources = root["sources"]?.jsonArray ?: error("В каталоге нет sources")
        val entries = sources.mapNotNull { raw ->
            val item = raw.jsonObject
            val id = item["id"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val url = item["url"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            if (!isHttps(url)) return@mapNotNull null
            CatalogEntry(id, url)
        }
        require(entries.isNotEmpty()) { "Каталог не содержит корректных источников" }
        return OfficialCatalog(entries)
    }

    private fun isHttps(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)
}

/** Per-source catalog fetch state surfaced to the UI. */
sealed interface SourceFeedState {
    data object Loading : SourceFeedState
    data class Ready(val source: AndroidSource, val skipped: Int) : SourceFeedState
    data class Failed(val message: String) : SourceFeedState
}

/** Aggregated official catalog state with offline cache fallback. */
data class OfficialCatalogState(
    val loading: Boolean = false,
    val feeds: Map<String, SourceFeedState> = emptyMap(),
    val fromCache: Boolean = false,
    val error: String? = null,
)

/**
 * Loads the official catalog and each source's feed. Uses a small on-disk cache so the
 * official tab works offline and a single failing source does not break the others.
 */
class OfficialCatalogRepository(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build(),
    private val feedClient: FeedClient = FeedClient(),
) {
    internal suspend fun refreshIcons(state: OfficialCatalogState) = IconRefresh.refresh(context, client, state)

    private val catalogCache = CacheFile(context, "official-catalog.json")
    private val feedCache = CacheFile(context, "official-feeds")

    /**
     * Fetch the official catalog list, falling back to the bundled set, then load each
     * source feed. Never throws: failures become [SourceFeedState.Failed].
     */
    fun load(forceRefresh: Boolean = false): OfficialCatalogState {
        val catalog = loadCatalogList(forceRefresh)
        val feeds = LinkedHashMap<String, SourceFeedState>()
        var anyFromCache = false

        catalog.sources.filter { it in OfficialCatalog.BUNDLED.sources }.distinct().forEach { entry ->
            feeds[entry.id] = SourceFeedState.Loading
            val raw = runCatching { fetchText(entry.url) }.getOrNull()
            if (raw != null) {
                val parsed = AndroidSourceParser.parse(raw, entry.url)
                if (parsed.isSuccess) {
                    feedCache.write(raw, entry.id)
                    feeds[entry.id] = SourceFeedState.Ready(parsed.source!!, parsed.skippedEntries)
                    return@forEach
                }
            }
            // Network/parse failed: try cache before surfacing the error.
            val cached = feedCache.read(entry.id)
            val cachedResult = cached?.let { AndroidSourceParser.parse(it, entry.url) }
            if (cachedResult != null && cachedResult.isSuccess) {
                anyFromCache = true
                feeds[entry.id] = SourceFeedState.Ready(cachedResult.source!!, cachedResult.skippedEntries)
            } else {
                feeds[entry.id] = SourceFeedState.Failed(raw?.let { "Фид не прошёл проверку" } ?: "Источник недоступен")
            }
        }
        // Only the dedicated feed may supply the store package.
        feeds.replaceAll { _, feed ->
            if (feed !is SourceFeedState.Ready) feed else feed.copy(source = feed.source.copy(
                releases = feed.source.releases.filterNot { it.packageName == BuildConfig.APPLICATION_ID }
            ))
        }
        val store = feedClient.fetch(STORE_URL)
        val apk = store.source?.releases?.singleOrNull()
        if (apk != null && apk.packageName == BuildConfig.APPLICATION_ID && apk.channel == Channel.STABLE &&
            apk.downloadUrl.startsWith("https://github.com/Vibe-Moments-Technologies/VMTIS-Android/releases/download/") &&
            apk.signingCertificateSha256 != null && apk.signingCertificateSha256 == runCatching { context.storeSigner() }.getOrNull()
        ) {
            feeds[STORE_ID] = SourceFeedState.Ready(store.source, store.skippedEntries)
        } else if (store.error != "HTTP 404" && (apk == null || !BuildConfig.DEBUG)) {
            feeds[STORE_ID] = SourceFeedState.Failed("Не удалось проверить обновления VMTIS")
        }
        return OfficialCatalogState(loading = false, feeds = feeds, fromCache = anyFromCache)
    }

    private fun loadCatalogList(forceRefresh: Boolean): OfficialCatalog {
        if (!forceRefresh) {
            catalogCache.read()?.let { cached ->
                runCatching { OfficialCatalogParser.parse(cached) }.getOrNull()?.let { return it }
            }
        }
        val remote = runCatching { fetchText(CATALOG_URL) }.getOrNull()
        if (remote != null) {
            runCatching { OfficialCatalogParser.parse(remote) }.getOrNull()?.let {
                catalogCache.write(remote)
                return it
            }
        }
        catalogCache.read()?.let { cached ->
            runCatching { OfficialCatalogParser.parse(cached) }.getOrNull()?.let { return it }
        }
        return OfficialCatalog.BUNDLED
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body ?: error("Пустой ответ")
            require(body.contentLength() in -1..MAX_BYTES) { "Ответ слишком большой" }
            val text = body.string()
            require(text.length <= MAX_BYTES) { "Ответ слишком большой" }
            return text
        }
    }

    private companion object {
        const val CATALOG_URL = "https://raw.githubusercontent.com/Vibe-Moments-Technologies/VMTIS-Android/gh-pages/catalog.json"
        const val MAX_BYTES = 1_048_576L
    }
}

/** Minimal file-backed cache helper (atomic-ish write, tolerant read). */
internal class CacheFile(private val context: Context, private val baseName: String) {
    private fun file(key: String? = null) =
        java.io.File(context.cacheDir, if (key == null) baseName else "$baseName-$key.json")

    fun read(key: String? = null): String? = runCatching {
        val f = file(key)
        if (f.exists()) f.readText() else null
    }.getOrNull()

    fun write(content: String, key: String? = null) {
        runCatching {
            val f = file(key)
            val tmp = java.io.File(context.cacheDir, "${f.name}.tmp")
            tmp.writeText(content)
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        }
    }
}
