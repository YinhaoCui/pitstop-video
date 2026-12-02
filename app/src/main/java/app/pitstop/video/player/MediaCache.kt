package app.pitstop.video.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Disk cache for streamed media (songs, videos, podcast episodes): what was played starts at once the
 * next time and costs no data, and the next track's start is written here ahead of time ([precache]).
 * Least recently used files go first; Android may also clear it when storage runs low (it's in cacheDir).
 * Live streams and radio never go through it.
 */
@OptIn(UnstableApi::class)
class MediaCache(context: Context) {
    private val cache = SimpleCache(
        File(context.cacheDir, "media"),
        LeastRecentlyUsedCacheEvictor(MAX_BYTES),
        StandaloneDatabaseProvider(context),
    )

    /**
     * Reads [upstream] through the cache, except the links in [uncached] (side-loaded subtitles: their
     * links differ only in the query, which the cache key leaves out, so every language would share one file).
     */
    fun factory(upstream: DataSource.Factory, itemKey: String, uncached: Set<String>): DataSource.Factory {
        val cached = factory(upstream, itemKey)
        if (uncached.isEmpty()) return cached
        return DataSource.Factory { BypassDataSource(cached.createDataSource(), upstream.createDataSource(), uncached) }
    }

    /** Reads [upstream] through the cache, with keys that survive link refreshes ([MediaCacheKeys]). */
    fun factory(upstream: DataSource.Factory, itemKey: String): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory { spec -> MediaCacheKeys.forUrl(itemKey, spec.uri.toString()) }
            // A broken cache file must never stop playback: read from the network instead.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /**
     * Writes the first [bytes] of [url] (all of it when null) into the cache; returns when done.
     * Cancelling the coroutine stops the download. Throws IOException when the server refuses.
     */
    suspend fun precache(factory: CacheDataSource.Factory, url: String, bytes: Long?) = withContext(Dispatchers.IO) {
        val spec = DataSpec.Builder().setUri(url).setLength(bytes ?: C.LENGTH_UNSET.toLong()).build()
        val writer = CacheWriter(factory.createDataSource(), spec, null, null)
        coroutineScope {
            // writer.cache() blocks this thread; a sibling waits for cancellation and stops the download.
            val stopper = launch { try { awaitCancellation() } finally { writer.cancel() } }
            try {
                writer.cache()
            } finally {
                stopper.cancel()
            }
        }
    }

    companion object {
        const val MAX_BYTES = 512L * 1024 * 1024
        /** Start of the next song: ~60 s at 128 kbps, ~25 s at 320 kbps. */
        const val SONG_HEAD_BYTES = 1L * 1024 * 1024
        /** Start of the next video's picture (a few seconds at 1080p) and of its sound. */
        const val VIDEO_HEAD_BYTES = 3L * 1024 * 1024
        const val VIDEO_AUDIO_HEAD_BYTES = 512L * 1024
    }
}

/** Opens each link through [cached], or through [direct] when it is one of [bypass]. */
@OptIn(UnstableApi::class)
private class BypassDataSource(
    private val cached: DataSource,
    private val direct: DataSource,
    private val bypass: Set<String>,
) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        cached.addTransferListener(transferListener)
        direct.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (dataSpec.uri.toString() in bypass) direct else cached
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
    override fun getUri(): android.net.Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() {
        try { current?.close() } finally { current = null }
    }
}
