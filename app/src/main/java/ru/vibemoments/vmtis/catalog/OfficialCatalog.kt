package ru.vibemoments.vmtis.catalog

import android.content.Context
import ru.vibemoments.vmtis.BuildConfig
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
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
data class CatalogEntry(val id: String, val url: String, val packageName: String)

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
                    packageName = "ru.vibemoments.krasava",
                    url = "https://raw.githubusercontent.com/Vibe-Moments-Technologies/krasava-app/gh-pages/apps-android.json",
                ),
                CatalogEntry(
                    id = "poisk-mirea",
                    packageName = "ru.mirea.poisk",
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
        require(root["schemaVersion"] == JsonPrimitive(1)) { "Неизвестная версия каталога" }
        val sources = root["sources"]?.jsonArray ?: error("В каталоге нет sources")
        val approved = sources.mapNotNull { raw ->
            val item = raw as? JsonObject ?: return@mapNotNull null
            OfficialCatalog.BUNDLED.sources.find {
                item["id"] == JsonPrimitive(it.id) && item["url"] == JsonPrimitive(it.url)
            }
        }.distinct()
        require(approved.isNotEmpty()) { "Каталог не содержит официальных источников" }
        return OfficialCatalog(approved)
    }
}

/** Per-source catalog fetch state surfaced to the UI. */
sealed interface SourceFeedState {
    data object Loading : SourceFeedState
    data class Ready(val source: AndroidSource, val skipped: Int, val fromCache: Boolean = false) : SourceFeedState
    data class Failed(val message: String) : SourceFeedState
}

/** Aggregated official catalog state with offline cache fallback. */
data class OfficialCatalogState(
    val loading: Boolean = false,
    val feeds: Map<String, SourceFeedState> = emptyMap(),
    val fromCache: Boolean = false,
    val error: String? = null,
    val checkedAt: Long = 0L,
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
        .publicHttps()
        .build(),
    private val feedClient: FeedClient = FeedClient(),
) {
    internal suspend fun refreshIcons(state: OfficialCatalogState) = IconRefresh.refresh(context, client, state)

    // The worker and the activity share the same snapshot, including the store's own update.
    private val refreshLock = Mutex()
    private val _latest = MutableStateFlow<OfficialCatalogState?>(null)
    val latest = _latest.asStateFlow()

    private val catalogCache = CacheFile(context, "official-catalog.json")
    private val feedCache = CacheFile(context, "official-feeds")

    // Apply the same package isolation before writing and after reading cached data.
    private fun parseApps(entry: CatalogEntry, body: String, cached: Boolean): SourceFeedState.Ready? {
        val parsed = AndroidSourceParser.parse(body, entry.url)
        val feed = parsed.source ?: return null
        val apps = feed.releases.filter { it.packageName == entry.packageName }
        if (apps.isEmpty()) return null
        val skipped = parsed.skippedEntries + feed.releases.size - apps.size
        return SourceFeedState.Ready(feed.copy(releases = apps), skipped, cached)
    }

    private fun savedApps(entry: CatalogEntry) = feedCache.read(entry.id)?.let { parseApps(entry, it, true) }

    fun cached(): OfficialCatalogState? {
        val catalog = catalogCache.read()?.let { runCatching { OfficialCatalogParser.parse(it) }.getOrNull() }
            ?: OfficialCatalog.BUNDLED
        val feeds = catalog.sources.mapNotNull { entry -> savedApps(entry)?.let { entry.id to it } }.toMap()
        return if (feeds.isEmpty()) null else OfficialCatalogState(loading = true, feeds = feeds, fromCache = true)
    }

    /**
     * Fetch the official catalog list, falling back to the bundled set, then load each
     * source feed. Never throws: failures become [SourceFeedState.Failed].
     */
    suspend fun load(forceRefresh: Boolean = false): OfficialCatalogState = refreshLock.withLock {
        val result = fetchCatalog(forceRefresh)
        _latest.value = result
        result
    }

    private suspend fun fetchCatalog(forceRefresh: Boolean) = withContext(Dispatchers.IO) {
        val storeRequest = async { feedClient.fetch(STORE_URL) }
        val catalog = loadCatalogList(forceRefresh)
        // The bundled allowlist bounds concurrency. Each task only writes its own cache file.
        val requests = catalog.sources.associate { it.id to async { loadSource(it) } }
        val feeds = LinkedHashMap<String, SourceFeedState>()
        requests.forEach { (id, task) -> feeds[id] = task.await() }
        val store = storeRequest.await()
        val apk = store.source?.releases?.singleOrNull()
        if (apk != null && apk.packageName == BuildConfig.APPLICATION_ID && apk.channel == Channel.STABLE &&
            apk.downloadUrl.startsWith("https://github.com/Vibe-Moments-Technologies/VMTIS-Android/releases/download/") &&
            apk.signingCertificateSha256 != null && apk.signingCertificateSha256 == runCatching { context.storeSigner() }.getOrNull()
        ) {
            feeds[STORE_ID] = SourceFeedState.Ready(store.source, store.skippedEntries)
        } else if (apk == null || !BuildConfig.DEBUG) {
            feeds[STORE_ID] = SourceFeedState.Failed("Не удалось проверить обновления VMTIS")
        }
        OfficialCatalogState(feeds = feeds, checkedAt = System.currentTimeMillis(),
            fromCache = feeds.values.any { it is SourceFeedState.Ready && it.fromCache })
    }

    private fun loadSource(entry: CatalogEntry): SourceFeedState {
        val raw = runCatching { fetchText(entry.url) }.getOrNull()
        return raw?.let { body ->
            parseApps(entry, body, false)?.also { feedCache.write(body, entry.id) }
        } ?: savedApps(entry) ?: SourceFeedState.Failed(
            if (raw == null) "Источник недоступен. Проверьте подключение к интернету."
            else "Не удалось проверить данные каталога. Повторите попытку позже."
        )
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
            val body = response.body
            body.requireWithin(FEED_BYTES)
            return body.source().readUtf8()
        }
    }

    private companion object {
        const val CATALOG_URL = "https://raw.githubusercontent.com/Vibe-Moments-Technologies/VMTIS-Android/gh-pages/catalog.json"
    }
}

/** Minimal file-backed cache helper (atomic-ish write, tolerant read). */
internal class CacheFile(private val context: Context, private val baseName: String) {
    private fun file(key: String? = null) =
        java.io.File(context.cacheDir, if (key == null) baseName else "$baseName-$key.json")

    fun read(key: String? = null): String? = runCatching {
        val f = file(key)
        if (f.length() in 1..FEED_BYTES) f.readText() else null
    }.getOrNull()

    fun write(content: String, key: String? = null) {
        runCatching {
            val f = file(key)
            val tmp = java.io.File.createTempFile(f.name, ".tmp", context.cacheDir)
            try {
                tmp.writeText(content)
                tmp.renameTo(f)
            } finally {
                tmp.delete()
            }
        }
    }
}
