package ru.vibemoments.vmtis.sources

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.vibemoments.vmtis.catalog.AndroidSourceParser
import ru.vibemoments.vmtis.catalog.FeedClient
import ru.vibemoments.vmtis.catalog.FeedParseResult
import ru.vibemoments.vmtis.core.Subscription
import java.net.URI
import java.util.UUID

/** A user-added feed source. Stored locally only; never leaves the device. */
@Serializable
data class UserSource(
    val id: String,
    val url: String,
    val name: String,
    val addedAtEpochMs: Long,
)

/**
 * Local persistence for user-added sources and channel subscriptions.
 *
 * User source URLs and their cached feed data remain on the device, are kept separate
 * from the official catalog, and never modify official sources.
 */
class SourcesRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    val sources: Flow<List<UserSource>> = context.userSourcesData.data.map { prefs ->
        runCatching { decodeSources(prefs[SOURCES_KEY]) }.getOrDefault(emptyList())
    }

    val subscriptions: Flow<List<Subscription>> = context.userSourcesData.data.map { prefs ->
        runCatching { decodeSubscriptions(prefs[SUBSCRIPTIONS_KEY]) }.getOrDefault(emptyList())
    }

    /**
     * Normalize and validate a user-entered URL, then fetch and parse the feed so the
     * UI can show what is about to be added before the user confirms.
     */
    suspend fun preview(urlRaw: String): SourcePreview {
        val normalized = normalizeUserSourceUrl(urlRaw)
            .getOrElse { return SourcePreview.Invalid(it.message ?: "Некорректная ссылка") }
        val fetched = FeedClient().fetch(normalized)
        return if (fetched.isSuccess) {
            SourcePreview.Valid(normalized, fetched.source!!, fetched.skippedEntries)
        } else {
            SourcePreview.Invalid(fetched.error ?: "Источник недоступен")
        }
    }

    /** Persist a confirmed source. Rejects duplicates by normalized URL. */
    suspend fun addConfirmed(normalizedUrl: String, feedName: String): Result<UserSource> {
        val url = normalizeUserSourceUrl(normalizedUrl).getOrElse { return Result.failure(IllegalArgumentException(it)) }
        var added: UserSource? = null
        context.userSourcesData.edit { prefs ->
            val current = runCatching { decodeSources(prefs[SOURCES_KEY]) }.getOrDefault(emptyList())
            if (current.any { it.url.equals(url, ignoreCase = true) }) return@edit
            val entry = UserSource(
                id = UUID.randomUUID().toString(),
                url = url,
                name = feedName.ifBlank { URI(url).host.orEmpty() },
                addedAtEpochMs = System.currentTimeMillis(),
            )
            prefs[SOURCES_KEY] = json.encodeToString(SourceList.serializer(), SourceList(current + entry))
            added = entry
        }
        return added?.let { Result.success(it) }
            ?: Result.failure(IllegalStateException("Источник с таким адресом уже добавлен"))
    }

    /** Remove a source and its subscriptions. Installed apps are not touched. */
    suspend fun remove(sourceId: String) {
        context.userSourcesData.edit { prefs ->
            val current = runCatching { decodeSources(prefs[SOURCES_KEY]) }.getOrDefault(emptyList())
            prefs[SOURCES_KEY] = json.encodeToString(SourceList.serializer(), SourceList(current.filterNot { it.id == sourceId }))
            val subs = runCatching { decodeSubscriptions(prefs[SUBSCRIPTIONS_KEY]) }.getOrDefault(emptyList())
            prefs[SUBSCRIPTIONS_KEY] = encodeSubscriptions(subs.filterNot { it.sourceId == sourceId })
        }
    }

    suspend fun subscribe(sourceId: String, packageName: String, channel: ru.vibemoments.vmtis.catalog.Channel) {
        context.userSourcesData.edit { prefs ->
            val subs = runCatching { decodeSubscriptions(prefs[SUBSCRIPTIONS_KEY]) }.getOrDefault(emptyList())
                .filterNot { it.sourceId == sourceId && it.packageName == packageName }
            prefs[SUBSCRIPTIONS_KEY] = encodeSubscriptions(subs + Subscription(sourceId, packageName, channel))
        }
    }

    suspend fun unsubscribe(sourceId: String, packageName: String) {
        context.userSourcesData.edit { prefs ->
            val subs = runCatching { decodeSubscriptions(prefs[SUBSCRIPTIONS_KEY]) }.getOrDefault(emptyList())
            prefs[SUBSCRIPTIONS_KEY] = encodeSubscriptions(subs.filterNot { it.sourceId == sourceId && it.packageName == packageName })
        }
    }

    /** Current snapshot of sources (single read). */
    suspend fun sourcesSnapshot(): List<UserSource> =
        runCatching { decodeSources(context.userSourcesData.data.first()[SOURCES_KEY]) }.getOrDefault(emptyList())

    /** Current snapshot of subscriptions (single read). */
    suspend fun subscriptionsSnapshot(): List<Subscription> =
        runCatching { decodeSubscriptions(context.userSourcesData.data.first()[SUBSCRIPTIONS_KEY]) }.getOrDefault(emptyList())

    @Serializable
    private data class SourceList(val items: List<UserSource> = emptyList())

    private fun decodeSources(raw: String?): List<UserSource> {
        raw ?: return emptyList()
        return runCatching { json.decodeFromString(SourceList.serializer(), raw).items }.getOrDefault(emptyList())
    }

    private fun decodeSubscriptions(raw: String?): List<Subscription> {
        raw ?: return emptyList()
        return raw.lines().filter(String::isNotBlank).mapNotNull { line ->
            val parts = line.split('\u0001')
            val channel = parts.getOrNull(2)?.let { ru.vibemoments.vmtis.catalog.Channel.fromWire(it) }
                ?: return@mapNotNull null
            Subscription(sourceId = parts[0], packageName = parts[1], channel = channel)
        }
    }

    private fun encodeSubscriptions(subs: List<Subscription>): String =
        subs.joinToString("\n") { "${it.sourceId}\u0001${it.packageName}\u0001${it.channel.wireName}" }

    private companion object {
        val SOURCES_KEY = stringPreferencesKey("user_sources_v1")
        val SUBSCRIPTIONS_KEY = stringPreferencesKey("subscriptions_v1")
    }
}

/** Result of previewing a user-entered source URL. */
sealed interface SourcePreview {
    data class Valid(val url: String, val source: ru.vibemoments.vmtis.catalog.AndroidSource, val skipped: Int) : SourcePreview
    data class Invalid(val message: String) : SourcePreview
}

/** Normalize a user-entered feed URL and refuse unsafe targets. */
fun normalizeUserSourceUrl(raw: String): Result<String> = runCatching {
    var value = raw.trim()
    require(value.isNotEmpty()) { "Введите ссылку на фид" }
    if (!value.contains("://")) value = "https://$value"
    val uri = URI(value)
    require(uri.scheme.equals("https", true)) { "Разрешены только HTTPS-ссылки" }
    val host = uri.host?.lowercase()
    require(!host.isNullOrBlank()) { "Некорректный адрес" }
    require(uri.userInfo == null) { "Ссылки с логином и паролем запрещены" }
    require(!isLocalOrPrivateHost(host)) { "Локальные и приватные адреса запрещены" }
    val portPart = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
    val pathPart = if (uri.path.isNullOrBlank()) "/" else uri.path
    val queryPart = if (uri.query.isNullOrBlank()) "" else "?${uri.query}"
    val fragmentPart = if (uri.fragment.isNullOrBlank()) "" else "#${uri.fragment}"
    "https://$host$portPart$pathPart$queryPart$fragmentPart"
}

/**
 * True for loopback, link-local, private ranges, and local-name conventions.
 * Applied to the literal host without DNS resolution: a public DNS name that later
 * resolves into a private range is out of MVP scope and noted in project memory.
 */
fun isLocalOrPrivateHost(hostLower: String): Boolean {
    if (hostLower == "localhost" || hostLower.endsWith(".localhost")) return true
    if (hostLower.endsWith(".local") || hostLower.endsWith(".lan") || hostLower.endsWith(".home.arpa")) return true
    if (!hostLower.contains('.')) return true // single-label host
    val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    ipv4.find(hostLower)?.let { m ->
        val octets = m.groupValues.drop(1).map { it.toIntOrNull() ?: return true }
        if (octets.any { it !in 0..255 }) return true
        val (a, b) = octets
        return when {
            a == 127 || a == 10 || a == 0 -> true
            a == 192 && b == 168 -> true
            a == 172 && b in 16..31 -> true
            a == 169 && b == 254 -> true
            a == 100 && b in 64..127 -> true
            else -> false
        }
    }
    if (hostLower.contains(':')) {
        // IPv6 literal: refuse loopback, link-local, unique-local.
        val h = hostLower.trimStart('[').trimEnd(']')
        if (h == "::1" || h == "::") return true
        val lower = h.lowercase()
        if (lower.startsWith("fe80")) return true
        if (lower.startsWith("fc") || lower.startsWith("fd")) return true
        return true // other raw IPv6 literals are refused outright in MVP
    }
    return false
}

private val Context.userSourcesData: DataStore<Preferences> by preferencesDataStore(name = "user_sources")
