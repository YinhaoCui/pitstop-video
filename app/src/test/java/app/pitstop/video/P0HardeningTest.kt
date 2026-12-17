package app.pitstop.video

import app.pitstop.video.core.BiliChatCodec
import app.pitstop.video.core.hostMatchesDomain
import app.pitstop.video.core.withBiliHeaders
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

class P0HardeningTest {
    @Test fun hostMatchesDomainRejectsLookalikeSuffixes() {
        assertTrue(hostMatchesDomain("bilibili.com", "bilibili.com"))
        assertTrue(hostMatchesDomain("api.bilibili.com", "bilibili.com"))
        assertTrue(hostMatchesDomain("API.BILIBILI.COM", "bilibili.com"))
        assertFalse(hostMatchesDomain("evilbilibili.com", "bilibili.com"))
        assertFalse(hostMatchesDomain("not163.com", "163.com"))
        assertTrue(hostMatchesDomain("music.163.com", "163.com"))
    }

    @Test fun withBiliHeadersIgnoresLookalikeDomains() {
        val evil = Request.Builder().url("https://evilbilibili.com/x/test").build()
        val taggedEvil = withBiliHeaders(evil)
        assertNull(taggedEvil.header("Referer"))

        val legit = Request.Builder().url("https://api.bilibili.com/x/test").build()
        val taggedLegit = withBiliHeaders(legit)
        assertEquals("https://www.bilibili.com/", taggedLegit.header("Referer"))
    }

    @Test fun biliChatCodecDropsOversizedCompressedPayload() {
        // 5 MiB of zeroes compresses tiny, exceeding the 4 MiB inflate cap.
        val raw = ByteArray(5 * 1024 * 1024)
        val def = Deflater()
        def.setInput(raw)
        def.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!def.finished()) {
            val n = def.deflate(buf)
            compressed.write(buf, 0, n)
        }
        def.end()
        val body = compressed.toByteArray()
        val frame = ByteBuffer.allocate(16 + body.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(16 + body.size)
            .putShort(16)
            .putShort(2) // ver = 2 (zlib)
            .putInt(5)   // OP_MESSAGE
            .putInt(1)
            .put(body)
            .array()
        assertEquals(emptyList<Any>(), BiliChatCodec.decode(frame))
    }
}
