package app.pitstop.video.desktop

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** A server answering 403 is reported (so the player can move to another mirror); a 200 is not. */
class StreamProxyRefusalTest {
    private val upstream = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/no") { ex -> ex.sendResponseHeaders(403, -1); ex.close() }
        createContext("/ok") { ex -> val b = "hi".toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }; ex.close() }
        start()
    }
    private val base = "http://127.0.0.1:${upstream.address.port}"
    private val refused = CopyOnWriteArrayList<String>()
    private val http = OkHttpClient()
    private val proxy = StreamProxy(http) { refused += it }

    @After fun tearDown() = upstream.stop(0)

    private fun status(local: String) = http.newCall(Request.Builder().url(local).build()).execute().use { it.code }

    @Test fun reportsTheRefusingHost() {
        assertEquals(403, status(proxy.register("$base/no?sig=1", emptyMap())))
        assertEquals(listOf("127.0.0.1"), refused.toList())
    }

    @Test fun successIsNotReported() {
        assertEquals(200, status(proxy.register("$base/ok", emptyMap())))
        assertEquals(emptyList<String>(), refused.toList())
    }
}
