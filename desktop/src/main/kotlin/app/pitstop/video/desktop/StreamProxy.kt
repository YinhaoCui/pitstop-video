package app.pitstop.video.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * A localhost relay for media links that need request headers VLC can't send (Bilibili's Referer and
 * Range rule, YouTube's user agent). VLC asks `http://127.0.0.1:<port>/s/<id>`; the request goes out
 * through the app's OkHttp client, so the shared header rules (core/Http.kt) and cookies apply.
 * Only links registered by the player are served, and only on the loopback interface.
 *
 * Links registered with a cache key go through [cache]: the stored start of the file is served from
 * disk, the rest from the server, and what comes from the server continues the stored start.
 */
class StreamProxy(
    private val http: OkHttpClient,
    private val cache: MediaDiskCache? = null,
    /** A server refused a registered link (HTTP 401 / 403 / 410): its host, so the player can move to another mirror. */
    private val onRefused: (host: String) -> Unit = {},
) {
    private data class Target(val url: String, val headers: Map<String, String>, val cacheKey: String?)

    private val targets = ConcurrentHashMap<String, Target>()
    private val ids = AtomicLong()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
        createContext("/s/") { ex -> runCatching { serve(ex) }; ex.close() }
        start()
    }

    /** A local URL VLC can open for [url] with [headers]. Older links stay valid until [forgetAll]. */
    fun register(url: String, headers: Map<String, String>, cacheKey: String? = null): String {
        val id = ids.incrementAndGet().toString()
        targets[id] = Target(url, headers, cacheKey.takeIf { cache != null })
        return "http://127.0.0.1:${server.address.port}/s/$id"
    }

    fun forgetAll() = targets.clear()

    private fun request(t: Target, range: String?, head: Boolean = false) = Request.Builder().url(t.url).apply {
        t.headers.forEach { (k, v) -> header(k, v) }
        range?.let { header("Range", it) }
        if (head) head()
    }.build()

    private fun serve(ex: HttpExchange) {
        val target = targets[ex.requestURI.path.removePrefix("/s/")]
        if (target == null) {
            ex.sendResponseHeaders(404, -1)
            return
        }
        val key = target.cacheKey
        if (key != null && cache != null && ex.requestMethod == "GET" && serveCached(ex, target, key, cache)) return
        http.newCall(request(target, ex.requestHeaders.getFirst("Range"), head = ex.requestMethod == "HEAD")).execute().use { resp ->
            reportRefusal(target, resp)
            listOf("Content-Type", "Content-Range", "Accept-Ranges", "Content-Length").forEach { h ->
                resp.header(h)?.let { ex.responseHeaders.set(h, it) }
            }
            val length = resp.header("Content-Length")?.toLongOrNull()
            if (ex.requestMethod == "HEAD" || resp.body == null) {
                ex.sendResponseHeaders(resp.code, -1)
                return
            }
            // What the server sends continues the stored start of the file: keep it too.
            val writer = if (key != null && cache != null) teeWriter(resp, ex.requestHeaders.getFirst("Range"), key, cache) else null
            // 0 = chunked when the length is unknown.
            ex.sendResponseHeaders(resp.code, length ?: 0)
            writer.use { w -> resp.body!!.byteStream().use { input -> ex.responseBody.use { copy(input, it, w) } } }
        }
    }

    /**
     * Serves a request that starts inside the stored start of the file: those bytes from disk, then the
     * rest from the server (added to the cache). False when the cache can't answer it (nothing stored
     * there, or the file's size isn't known yet): the request then goes to the server as usual.
     */
    private fun serveCached(ex: HttpExchange, t: Target, key: String, cache: MediaDiskCache): Boolean {
        val asked = ex.requestHeaders.getFirst("Range")
        val range = if (asked == null) 0L to null else MediaDiskCache.requestRange(asked) ?: return false
        val meta = cache.meta(key) ?: return false
        val stored = cache.length(key)
        val start = range.first
        val last = (range.second ?: (meta.total - 1)).coerceAtMost(meta.total - 1)
        if (start >= stored || start > last) return false
        cache.touch(key)
        meta.contentType?.let { ex.responseHeaders.set("Content-Type", it) }
        ex.responseHeaders.set("Accept-Ranges", "bytes")
        val count = last - start + 1
        if (asked != null) {
            ex.responseHeaders.set("Content-Range", "bytes $start-$last/${meta.total}")
            ex.sendResponseHeaders(206, count)
        } else ex.sendResponseHeaders(200, count)
        ex.responseBody.use { out ->
            // From disk, as far as it goes.
            val buf = ByteArray(64 * 1024)
            var pos = start
            val diskEnd = minOf(stored - 1, last)
            while (pos <= diskEnd) {
                val n = cache.read(key, pos, minOf(buf.size.toLong(), diskEnd - pos + 1).toInt(), buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                pos += n
            }
            if (pos > last) return true
            // The rest from the server, continuing the stored start.
            val rest = "bytes=$pos-" + if (range.second != null) "$last" else ""
            http.newCall(request(t, rest)).execute().use { resp ->
                reportRefusal(t, resp)
                val body = resp.body?.byteStream() ?: return true
                // A server that ignores Range sends the whole file: skip what was already sent.
                if (resp.code == 200) body.skipNBytes(pos)
                else if (resp.code != 206) return true
                cache.writer(key, pos).use { w -> body.use { copy(it, out, w) } }
            }
        }
        return true
    }

    private fun reportRefusal(t: Target, resp: Response) {
        if (resp.code == 401 || resp.code == 403 || resp.code == 410) {
            runCatching { onRefused(resp.request.url.host) }
        }
    }

    /** A cache writer when [resp] carries the bytes right after the stored start of the file. */
    private fun teeWriter(resp: Response, asked: String?, key: String, cache: MediaDiskCache): MediaDiskCache.Writer? {
        val first: Long
        val total: Long?
        when (resp.code) {
            206 -> MediaDiskCache.contentRange(resp.header("Content-Range")).let { first = it?.first ?: return null; total = it.second }
            200 -> { first = 0; total = resp.header("Content-Length")?.toLongOrNull() }
            else -> return null
        }
        if (resp.code == 200 && asked != null && MediaDiskCache.requestRange(asked)?.first != 0L) return null
        if (total == null || total <= 0) return null
        if (!cache.setMeta(key, MediaDiskCache.Meta(total, resp.header("Content-Type")))) return null
        return cache.writer(key, first)
    }

    /**
     * Writes the first [bytes] of [url] into the cache ahead of time (the next song or video), so it
     * starts from disk. Blocking; does nothing for a link the cache already covers that far.
     */
    fun precache(url: String, headers: Map<String, String>, cacheKey: String, bytes: Long) {
        val cache = cache ?: return
        val t = Target(url, headers, cacheKey)
        val stored = cache.length(cacheKey)
        if (stored >= bytes && cache.meta(cacheKey) != null) return
        http.newCall(request(t, "bytes=$stored-${bytes - 1}")).execute().use { resp ->
            val writer = teeWriter(resp, "bytes=$stored-", cacheKey, cache) ?: return
            writer.use { w ->
                resp.body?.byteStream()?.use { input ->
                    val buf = ByteArray(64 * 1024)
                    var left = bytes - stored
                    while (left > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) break
                        w.write(buf, n)
                        left -= n
                    }
                }
            }
        }
    }

    private fun copy(input: InputStream, out: OutputStream, writer: MediaDiskCache.Writer?) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            // Stored first: a player that stops reading (a seek) leaves a clean, contiguous start behind.
            writer?.write(buf, n)
            out.write(buf, 0, n)
        }
    }
}
