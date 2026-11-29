package app.pitstop.video.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.pitstop.video.core.ThumbUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image

/** Cover pictures for the lists: fetched through the app's client (Bilibili wants its Referer), kept in memory. */
class Thumbnails(private val http: OkHttpClient) {
    // About 24 MB of decoded covers at most (each is at most 320 px wide, ~0.2-0.4 MB).
    private val cache = object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>): Boolean {
            if (bytes <= MAX_BYTES) return false
            bytes -= eldest.value.width.toLong() * eldest.value.height * 4
            return true
        }
    }
    private var bytes = 0L
    private val gate = Semaphore(6)

    suspend fun load(url: String): ImageBitmap? {
        synchronized(cache) { cache[url] }?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val fixed = if (url.startsWith("//")) "https:$url" else url
                    http.newCall(Request.Builder().url(ThumbUrls.smaller(fixed, WIDTH)).build()).execute().use { resp ->
                        val data = resp.body?.bytes() ?: return@use null
                        shrink(Image.makeFromEncoded(data)).toComposeImageBitmap()
                    }
                }.getOrNull()
            }
        }?.also { synchronized(cache) { bytes += it.width.toLong() * it.height * 4; cache[url] = it } }
    }

    /** Scales a large picture down to [WIDTH] so the cache keeps small bitmaps. */
    private fun shrink(img: Image): Image {
        if (img.width <= WIDTH) return img
        val h = (img.height.toLong() * WIDTH / img.width).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(WIDTH, h)
        surface.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(WIDTH.toFloat(), h.toFloat()))
        return surface.makeImageSnapshot().also { img.close() }
    }

    private companion object {
        const val WIDTH = 320
        const val MAX_BYTES = 24L * 1024 * 1024
    }
}

@Composable
fun rememberThumb(thumbs: Thumbnails, url: String?): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, url) { value = url?.let { thumbs.load(it) } }
    return bitmap
}
