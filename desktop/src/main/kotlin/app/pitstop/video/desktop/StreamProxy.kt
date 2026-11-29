package app.pitstop.video.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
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
 */
class StreamProxy(private val http: OkHttpClient) {
    private data class Target(val url: String, val headers: Map<String, String>)

    private val targets = ConcurrentHashMap<String, Target>()
    private val ids = AtomicLong()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
        createContext("/s/") { ex -> runCatching { serve(ex) }; ex.close() }
        start()
    }

    /** A local URL VLC can open for [url] with [headers]. Older links stay valid until [forgetAll]. */
    fun register(url: String, headers: Map<String, String>): String {
        val id = ids.incrementAndGet().toString()
        targets[id] = Target(url, headers)
        return "http://127.0.0.1:${server.address.port}/s/$id"
    }

    fun forgetAll() = targets.clear()

    private fun serve(ex: HttpExchange) {
        val target = targets[ex.requestURI.path.removePrefix("/s/")]
        if (target == null) {
            ex.sendResponseHeaders(404, -1)
            return
        }
        val req = Request.Builder().url(target.url).apply {
            target.headers.forEach { (k, v) -> header(k, v) }
            ex.requestHeaders.getFirst("Range")?.let { header("Range", it) }
            if (ex.requestMethod == "HEAD") head()
        }.build()
        http.newCall(req).execute().use { resp ->
            listOf("Content-Type", "Content-Range", "Accept-Ranges", "Content-Length").forEach { h ->
                resp.header(h)?.let { ex.responseHeaders.set(h, it) }
            }
            val length = resp.header("Content-Length")?.toLongOrNull()
            if (ex.requestMethod == "HEAD" || resp.body == null) {
                ex.sendResponseHeaders(resp.code, -1)
                return
            }
            // 0 = chunked when the length is unknown.
            ex.sendResponseHeaders(resp.code, length ?: 0)
            resp.body!!.byteStream().use { input -> ex.responseBody.use { input.copyTo(it, 64 * 1024) } }
        }
    }
}
