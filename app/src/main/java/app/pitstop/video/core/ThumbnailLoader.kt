package app.pitstop.video.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Loads thumbnails for both remote items (HTTP) and local items (MediaStore), shared by phone + car UI. */
class ThumbnailLoader(private val context: Context, private val http: OkHttpClient) {
    private val maxCacheBytes = (Runtime.getRuntime().maxMemory() / 8)
        .toInt()
        .coerceIn(8 * 1024 * 1024, 32 * 1024 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val gate = Semaphore(4)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    fun cached(item: VideoItem, width: Int = 320): Bitmap? = cache.get(key(item, width))

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            cache.evictAll()
        } else {
            cache.trimToSize(cache.maxSize() / 2)
        }
    }

    suspend fun load(item: VideoItem, width: Int = 320): Bitmap? {
        val key = key(item, width)
        cache.get(key)?.let { return it }
        inFlight[key]?.let { return it.await() }
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()
        return try {
            val bmp = gate.withPermit {
                cache.get(key)?.let { return@withPermit it }
                fetchBitmap(item, width)?.also { cache.put(key, it) }
            }
            deferred.complete(bmp)
            bmp
        } catch (e: Throwable) {
            deferred.complete(null)
            throw e
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    private suspend fun fetchBitmap(item: VideoItem, width: Int): Bitmap? = runCatchingCancellable {
        if (item.source == SourceId.LOCAL_MUSIC) {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(Uri.parse(item.id), Size(width, width), null)
                } else {
                    MediaMetadataRetriever().run {
                        try {
                            setDataSource(context, Uri.parse(item.id))
                            embeddedPicture?.let { decodeSampled(it, width) }
                        } finally {
                            release()
                        }
                    }
                }
            }
        } else if (item.source == SourceId.LOCAL) {
            withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(Uri.parse(item.id), Size(width, width * 9 / 16), null)
                } else {
                    MediaMetadataRetriever().run {
                        try {
                            setDataSource(context, Uri.parse(item.id))
                            getFrameAtTime(1_000_000)?.let { f -> scaleDown(f, width) }
                        } finally {
                            release()
                        }
                    }
                }
            }
        } else {
            val original = item.thumbnailUrl ?: return@runCatchingCancellable null
            // Data saver: on mobile data ask the image server for a picture near the size shown.
            val url = if (StreamPolicy.metered) ThumbUrls.smaller(original, width) else original
            http.newCall(Request.Builder().url(url).build()).await().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = withContext(Dispatchers.IO) { resp.body?.bytes() } ?: return@use null
                withContext(Dispatchers.Default) { decodeSampled(bytes, width) }
            }
        }
    }.getOrNull()

    private fun decodeSampled(bytes: ByteArray, targetWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val outW = bounds.outWidth
        if (outW <= 0) return null
        var sample = 1
        while (outW / (sample * 2) >= targetWidth) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return scaleDown(raw, targetWidth)
    }

    private fun scaleDown(raw: Bitmap, targetWidth: Int): Bitmap {
        if (raw.width <= targetWidth * 2) return raw
        val scaled = Bitmap.createScaledBitmap(raw, targetWidth, (raw.height * targetWidth / raw.width).coerceAtLeast(1), true)
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    private fun key(item: VideoItem, width: Int) = "${item.thumbnailUrl ?: item.id}@$width"
}
