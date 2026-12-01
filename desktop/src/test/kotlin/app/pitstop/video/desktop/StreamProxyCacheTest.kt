package app.pitstop.video.desktop

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** The relay's disk cache must hand out exactly the server's bytes, from disk, network or both. */
class StreamProxyCacheTest {
    private val file = Random(7).nextBytes(300_000)
    /** Bytes the fake server sent, to see what came from the cache. */
    private val served = AtomicLong()
    private val upstream = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/f") { ex ->
            val range = MediaDiskCache.requestRange(ex.requestHeaders.getFirst("Range"))
            ex.responseHeaders.set("Content-Type", "audio/mp4")
            ex.responseHeaders.set("Accept-Ranges", "bytes")
            val (from, to) = if (range == null) 0L to file.size - 1L else range.first to (range.second ?: (file.size - 1L))
            val body = file.copyOfRange(from.toInt(), to.toInt() + 1)
            if (range != null) {
                ex.responseHeaders.set("Content-Range", "bytes $from-$to/${file.size}")
                ex.sendResponseHeaders(206, body.size.toLong())
            } else ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
            served.addAndGet(body.size.toLong())
            ex.close()
        }
        start()
    }
    private val url = "http://127.0.0.1:${upstream.address.port}/f?sig=abc"
    private val dir = Files.createTempDirectory("media-cache").toFile()
    private val cache = MediaDiskCache(dir, 10_000_000)
    private val http = OkHttpClient()
    private val proxy = StreamProxy(http, cache)

    @After fun tearDown() {
        upstream.stop(0)
        dir.deleteRecursively()
    }

    private fun get(local: String, range: String? = null): ByteArray =
        http.newCall(Request.Builder().url(local).apply { range?.let { header("Range", it) } }.build()).execute().use { it.body!!.bytes() }

    @Test
    fun precachedStartThenNetworkGivesTheWholeFile() {
        proxy.precache(url, emptyMap(), "k", 100_000)
        assertEquals(100_000, cache.length("k"))
        served.set(0)
        val local = proxy.register(url, emptyMap(), "k")
        assertArrayEquals(file, get(local))
        // Only the part after the preloaded start came from the server, and it was kept.
        assertEquals(200_000, served.get())
        assertEquals(file.size.toLong(), cache.length("k"))
    }

    @Test
    fun replayComesFromDiskAndRangesMatch() {
        val local = proxy.register(url, emptyMap(), "k")
        assertArrayEquals(file, get(local))
        served.set(0)
        assertArrayEquals(file, get(local, "bytes=0-"))
        assertArrayEquals(file.copyOfRange(123_456, file.size), get(local, "bytes=123456-"))
        assertArrayEquals(file.copyOfRange(10, 20_001), get(local, "bytes=10-20000"))
        assertEquals(0, served.get())
    }

    @Test
    fun seekPastTheStoredStartGoesToTheServerWithoutHoles() {
        proxy.precache(url, emptyMap(), "k", 50_000)
        val local = proxy.register(url, emptyMap(), "k")
        assertArrayEquals(file.copyOfRange(200_000, file.size), get(local, "bytes=200000-"))
        // Bytes that don't continue the stored start aren't kept.
        assertEquals(50_000, cache.length("k"))
    }

    @Test
    fun parsesRanges() {
        assertEquals(0L to 1234L, MediaDiskCache.contentRange("bytes 0-99/1234"))
        assertEquals(5L to null, MediaDiskCache.contentRange("bytes 5-9/*"))
        assertEquals(10L to null, MediaDiskCache.requestRange("bytes=10-"))
        assertEquals(10L to 20L, MediaDiskCache.requestRange("bytes=10-20"))
        assertEquals(null, MediaDiskCache.requestRange("bytes=1-2,5-6"))
    }
}
