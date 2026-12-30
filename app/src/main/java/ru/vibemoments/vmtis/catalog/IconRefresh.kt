package ru.vibemoments.vmtis.catalog

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.content.edit
import coil.imageLoader
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.toByteString

internal object IconRefresh {
    private val lock = Mutex()
    val revisions = MutableStateFlow<Map<String, Int>>(emptyMap())

    suspend fun refresh(context: Context, client: OkHttpClient, state: OfficialCatalogState) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                state.feeds.values.filterIsInstance<SourceFeedState.Ready>()
                    .filterNot { it.fromCache }.flatMap { it.source.releases }.mapNotNull { it.iconUrl }.distinct()
                    .forEach { url ->
                        // A failed icon check must not interrupt updates for other apps.
                        runCatching { checkIcon(context, client, url) }
                    }
            }
        }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private fun checkIcon(context: Context, client: OkHttpClient, url: String) {
        val loader = context.imageLoader
        val disk = loader.diskCache ?: return
        // Cold misses are loaded by AsyncImage. Only revalidate existing entries.
        val snapshot = disk.openSnapshot(url) ?: return
        snapshot.use {
            val file = snapshot.data.toFile()
            if (file.length() !in 1..ICON_BYTES) return
            val previous = file.readBytes().toByteString().sha256()
            val tags = context.getSharedPreferences("icon_etags", Context.MODE_PRIVATE)
            val request = Request.Builder().url(url)
            tags.getString(url, null)?.split(' ', limit = 2)?.let { parts ->
                if (parts.size == 2 && parts.first() == previous.hex()) {
                    request.header("If-None-Match", parts.last())
                }
            }
            client.newCall(request.build()).execute().use { response ->
                if (response.code != 200) return
                val body = response.body
                body.requireWithin(ICON_BYTES)
                val bytes = body.bytes()
                val hash = bytes.toByteString().sha256()
                if (hash != previous) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth !in 1..2048 || bounds.outHeight !in 1..2048) return
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                    bitmap.recycle()
                    val editor = snapshot.closeAndOpenEditor() ?: return
                    try {
                        editor.data.toFile().writeBytes(bytes)
                        editor.metadata.toFile().writeBytes(byteArrayOf())
                        editor.commit()
                    } catch (e: Exception) {
                        editor.abort()
                        throw e
                    }
                    loader.memoryCache?.remove(MemoryCache.Key(url))
                    revisions.update { it + (url to ((it[url] ?: 0) + 1)) }
                }
                tags.edit { putString(url, response.header("ETag")?.let { "${hash.hex()} $it" }) }
            }
        }
    }
}
