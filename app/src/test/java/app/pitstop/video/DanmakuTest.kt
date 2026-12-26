package app.pitstop.video

import app.pitstop.video.bilibili.BiliDanmaku
import app.pitstop.video.core.Danmaku
import app.pitstop.video.core.Danmaku.Mode
import app.pitstop.video.core.DanmakuLayout
import app.pitstop.video.core.DanmakuLayout.Placed
import app.pitstop.video.core.DanmakuLayout.SCROLL_MS
import app.pitstop.video.core.DanmakuLayout.Spec
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuTest {
    // --- Protobuf, hand-built in the shape of a real reply ---

    private class Msg {
        val out = ByteArrayOutputStream()
        private fun varint(v: Long) {
            var x = v
            while (x and 0x7F.inv() != 0L) { out.write((x and 0x7F or 0x80).toInt()); x = x ushr 7 }
            out.write(x.toInt())
        }
        fun num(field: Int, v: Long) = apply { varint(field * 8L); varint(v) }
        fun bytes(field: Int, v: ByteArray) = apply { varint(field * 8L + 2); varint(v.size.toLong()); out.write(v) }
        fun fixed32(field: Int) = apply { varint(field * 8L + 5); out.write(ByteArray(4) { 9 }) }
        fun fixed64(field: Int) = apply { varint(field * 8L + 1); out.write(ByteArray(8) { 9 }) }
    }

    private fun elem(time: Long?, mode: Long, text: String, color: Long = 0xFFFFFF, size: Long = 25) = Msg()
        .num(1, 1_700_000_000_000_000_000).apply { if (time != null) num(2, time) }.num(3, mode).num(4, size).num(5, color)
        .bytes(6, "a1b2c3".toByteArray()).bytes(7, text.toByteArray()).num(9, 10).fixed32(30).fixed64(31).num(13, -1).out.toByteArray()

    @Test fun parsesASegment() {
        val reply = Msg()
            .bytes(1, elem(359_098, 1, "前方高能\n注意"))
            .bytes(1, elem(null, 5, "top", 0xE70012, 18))
            .bytes(1, elem(12_345, 4, "bottom"))
            .bytes(1, elem(1, 7, "[0,0,\"positioned\"]"))
            .bytes(1, elem(2, 8, "script")).bytes(1, elem(3, 9, "bas")).bytes(1, elem(4, 1, "  "))
            .num(4, 1).bytes(5, byteArrayOf(8, 1))
            .out.toByteArray()
        assertEquals(
            listOf(
                Danmaku(0, "top", Mode.TOP, 0xE70012, 18),
                Danmaku(12_345, "bottom", Mode.BOTTOM),
                Danmaku(359_098, "前方高能 注意"),
            ),
            BiliDanmaku.parse(reply),
        )
        assertEquals(emptyList<Danmaku>(), BiliDanmaku.parse(ByteArray(0)))
    }

    @Test fun brokenRepliesFailCleanly() {
        val reply = Msg().bytes(1, elem(5, 1, "hello")).out.toByteArray()
        for (n in 1 until reply.size) assertThrows(IOException::class.java) { BiliDanmaku.parse(reply.copyOf(n)) }
        assertThrows(IOException::class.java) { BiliDanmaku.parse("{\"code\":-400}".toByteArray()) }
        assertThrows(IOException::class.java) { BiliDanmaku.parse(byteArrayOf(10, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1)) }
    }

    // --- Lanes ---

    private val spec = Spec(width = 1000f, lanes = 4, gap = 20f)
    private fun place(list: List<Danmaku>, spec: Spec = this.spec, before: List<Placed> = emptyList()) =
        DanmakuLayout.place(list, spec, before) { it.text.length * 30f }

    /** Fails if two comments of one mode and lane are closer than the gap at any moment both are on screen. */
    private fun assertApart(placed: List<Placed>) {
        for (a in placed) for (b in placed) {
            if (a === b || a.comment.mode != b.comment.mode || a.lane != b.lane || b.comment.timeMs < a.comment.timeMs) continue
            assertTrue(a.comment.mode == Mode.SCROLL || b.comment.timeMs >= a.endMs)
            var t = b.comment.timeMs
            while (t < a.endMs) {
                val space = b.x(t.toDouble(), spec.width) - (a.x(t.toDouble(), spec.width) + a.width)
                assertTrue("$space apart at $t", space >= spec.gap - 0.1f)
                t += 50
            }
        }
    }

    private fun crowd(from: Long, n: Int, seed: Int) = Random(seed).let { r ->
        List(n) { Danmaku(from + r.nextLong(60_000), "x".repeat(1 + r.nextInt(40)), Mode.entries[r.nextInt(3)]) }.sortedBy { it.timeMs }
    }

    @Test fun commentsNeverTouch() {
        val placed = place(crowd(0, 400, 1))
        assertTrue(placed.size in 30..399)
        assertTrue(placed.all { it.lane in 0 until spec.lanes })
        assertApart(placed)
    }

    @Test fun nextSegmentFollowsOnFromTheOneBefore() {
        val first = place(crowd(0, 400, 2))
        assertApart(first + place(crowd(60_000, 400, 3), before = first))
    }

    @Test fun aLongFastCommentDoesNotCatchUp() {
        // Entered well clear of the short one, but would run into it before it leaves.
        val placed = place(listOf(Danmaku(0, "x"), Danmaku(1_000, "x".repeat(60))))
        assertEquals(listOf(0, 1), placed.map { it.lane })
    }

    @Test fun crossesTheWholePicture() {
        val p = place(listOf(Danmaku(1_000, "xxxxx"))).single()
        assertEquals(1000f, p.x(1_000.0, 1000f), 0.01f)
        assertEquals(-150f, p.x(1_000.0 + SCROLL_MS, 1000f), 0.01f)
        assertTrue(p.visible(1_000.0) && !p.visible(999.0) && !p.visible(1_000.0 + SCROLL_MS))
    }

    @Test fun fixedCommentsShareTheLanes() {
        val at = { mode: Mode -> place(List(3) { Danmaku(0, "x", mode) }).map { it.lane } }
        assertEquals(listOf(0, 1), at(Mode.TOP))
        assertEquals(listOf(3, 2), at(Mode.BOTTOM))
        assertEquals(emptyList<Placed>(), place(listOf(Danmaku(0, "x".repeat(50), Mode.TOP)))) // wider than the picture
        assertEquals(425f, place(listOf(Danmaku(0, "xxxxx", Mode.TOP))).single().x(0.0, 1000f), 0.01f)
    }

    @Test fun limits() {
        assertEquals(4, place(List(10) { Danmaku(0, "x") }).size)
        assertEquals(3, place(List(10) { Danmaku(0, "x") }, spec.copy(maxOnScreen = 3)).size)
        assertEquals(5, DanmakuLayout.lanes(1000f, 0.5f, 100f))
        assertEquals(1, DanmakuLayout.lanes(50f, 0.25f, 100f))
    }

    @Test fun firstVisibleSkipsWhatHasLeft() {
        val placed = place(List(5) { Danmaku(it * 10_000L, "x") })
        assertEquals(0, DanmakuLayout.firstVisible(placed, 0.0))
        assertEquals(2, DanmakuLayout.firstVisible(placed, 20_000.0))
        assertEquals(3, DanmakuLayout.firstVisible(placed, 28_000.0))
        assertEquals(5, DanmakuLayout.firstVisible(placed, 90_000.0))
    }

    @Test fun positionRunsSmoothlyAndJumpsOnSeek() {
        // The player reports in 100 ms steps; what is drawn keeps close, never standing still or going back.
        var shown = 0.0
        for (frame in 1..600) {
            val before = shown
            shown = DanmakuLayout.follow(shown, (frame * 32L) / 100 * 100, 16.0, 2f)
            assertTrue(shown - before in 1.0..64.0)
        }
        assertEquals(600 * 32.0, shown, 110.0)
        assertEquals(500_000.0, DanmakuLayout.follow(shown, 500_000, 16.0, 1f), 0.0)
        assertEquals(1_000.0, DanmakuLayout.follow(1_000.0, 1_100, 0.0, 1f), 0.0) // paused: stays put
    }
}
