package app.pitstop.video.bilibili

import app.pitstop.video.core.Danmaku
import java.io.IOException

/**
 * Bilibili's bullet comments of a video: protobuf (DmSegMobileReply), one file per [SEGMENT_MS] of video.
 * Only a few fields are needed, so they are read by hand instead of adding a protobuf library.
 */
object BiliDanmaku {
    const val SEGMENT_MS = 360_000L

    /** The comments of one segment, sorted by time (Bilibili sends them unsorted). */
    fun parse(bytes: ByteArray): List<Danmaku> {
        val list = ArrayList<Danmaku>()
        val reply = Reader(bytes, 0, bytes.size)
        while (reply.next()) if (reply.field == 1 && reply.wire == BYTES) element(reply.message())?.let(list::add)
        return list.sortedBy { it.timeMs }
    }

    /** Null for what can't be shown as a line of text: positioned (7), scripted (8, 9) and blank comments. */
    private fun element(r: Reader): Danmaku? {
        var time = 0L // left out of the message when 0
        var mode = 0L
        var size = Danmaku.NORMAL_SIZE
        var color = 0xFFFFFF
        var text = ""
        while (r.next()) when (r.field) {
            2 -> time = r.number
            3 -> mode = r.number
            4 -> size = r.number.toInt()
            5 -> color = r.number.toInt() and 0xFFFFFF
            7 -> text = r.text()
        }
        val shown = when (mode) {
            1L, 2L, 3L, 6L -> Danmaku.Mode.SCROLL
            4L -> Danmaku.Mode.BOTTOM
            5L -> Danmaku.Mode.TOP
            else -> return null
        }
        val line = text.replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { return null }
        return Danmaku(time, line, shown, color, size)
    }

    private const val VARINT = 0
    private const val FIXED64 = 1
    private const val BYTES = 2
    private const val FIXED32 = 5

    /** Steps through the fields of one protobuf message in [buf]. */
    private class Reader(private val buf: ByteArray, private var pos: Int, private val end: Int) {
        var field = 0; private set
        var wire = 0; private set
        /** The value of a varint field. */
        var number = 0L; private set
        private var from = 0

        fun next(): Boolean {
            if (pos >= end) return false
            val key = varint()
            field = (key ushr 3).toInt()
            wire = (key and 7).toInt()
            number = 0
            from = pos
            when (wire) {
                VARINT -> number = varint()
                FIXED64 -> skip(8)
                FIXED32 -> skip(4)
                BYTES -> varint().let { from = pos; skip(it) }
                else -> throw IOException("Bad protobuf wire type $wire")
            }
            return true
        }

        fun message() = Reader(buf, from, pos)
        fun text() = if (wire == BYTES) String(buf, from, pos - from, Charsets.UTF_8) else ""

        private fun skip(n: Long) {
            if (n < 0 || n > end - pos) throw IOException("Truncated protobuf")
            pos += n.toInt()
        }

        private fun varint(): Long {
            var value = 0L
            var shift = 0
            while (shift < 64) {
                if (pos >= end) throw IOException("Truncated protobuf")
                val b = buf[pos++].toInt()
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b >= 0) return value
                shift += 7
            }
            throw IOException("Bad protobuf varint")
        }
    }
}
