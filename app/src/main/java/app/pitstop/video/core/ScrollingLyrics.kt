package app.pitstop.video.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Scrolling lyrics (the whole song as a list, the sung line in the middle): which line is current,
 * where the list scrolls to and how strongly each line is lit. Lines are [Karaoke.singable] lines;
 * line positions are given as [tops] and [heights] in pixels from the top of the list. Pure,
 * unit-tested; drawn by ScrollingLyricsView.
 */
object ScrollingLyrics {
    /** How long a line takes to light up, and the line before it to dim. */
    const val FADE_MS = 300L
    /** After a drag, the list glides back to the sung line once it has not been touched for this long. */
    const val FOLLOW_AFTER_MS = 3_000L
    /** The scroll covers half the remaining distance in this time. */
    private const val HALF_LIFE_MS = 90.0

    /** Lines that all share one time stamp carry no timing: they are shown as a still list from the top. */
    fun timed(lines: List<LyricLine>) = lines.size < 2 || lines.any { it.startMs != lines[0].startMs }

    /** The line being sung at [positionMs]; -1 before the first line and for untimed lyrics. */
    fun current(lines: List<LyricLine>, positionMs: Long): Int {
        if (!timed(lines)) return -1
        // Lines are sorted by start: the last one that has started.
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].startMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /**
     * How lit line [i] is (0 dim .. 1 full), with [current] from [current]: the sung line lights up over
     * [FADE_MS] from its start while the one before it dims over the same time.
     */
    fun emphasis(lines: List<LyricLine>, current: Int, i: Int, positionMs: Long): Float {
        if (current < 0 || current >= lines.size) return 0f
        val since = (positionMs - lines[current].startMs).toFloat() / FADE_MS
        return when (i) {
            current -> since.coerceIn(0f, 1f)
            current - 1 -> (1f - since).coerceIn(0f, 1f)
            else -> 0f
        }
    }

    /**
     * The scroll offset (list pixels above the top of the [viewport]) to rest at: timed lyrics keep line
     * [current] (the first line before it starts) in the middle; untimed lyrics start at the top, [margin] down.
     */
    fun target(tops: FloatArray, heights: FloatArray, current: Int, viewport: Float, timed: Boolean, margin: Float): Float {
        if (tops.isEmpty()) return 0f
        if (!timed) return -margin
        val i = current.coerceIn(0, tops.lastIndex)
        return tops[i] + heights[i] / 2 - viewport / 2
    }

    /** How far the list can be dragged: from the first line in the middle to the last one (untimed: top to bottom). */
    fun range(tops: FloatArray, heights: FloatArray, viewport: Float, timed: Boolean, margin: Float): ClosedFloatingPointRange<Float> {
        if (tops.isEmpty()) return 0f..0f
        val first = target(tops, heights, 0, viewport, timed, margin)
        val last = if (timed) target(tops, heights, tops.lastIndex, viewport, true, margin)
        else tops.last() + heights.last() + margin - viewport
        return first..maxOf(first, last)
    }

    /**
     * One animation frame from [from] towards [to], [dtMs] after the last one: half the distance every
     * [HALF_LIFE_MS], landing exactly once within half a pixel. A jump longer than [far] (a seek) starts
     * [far] away, so it still glides in without crossing the whole song.
     */
    fun step(from: Float, to: Float, dtMs: Long, far: Float): Float {
        var d = to - from
        if (abs(d) > far) d = d.sign * far
        val left = d * 2.0.pow(-dtMs.coerceAtLeast(0) / HALF_LIFE_MS).toFloat()
        return if (abs(left) < 0.5f) to else to - left
    }

    /** The line at [y] (list pixels from the top), counting half the [gap] around each line; -1 for none. */
    fun lineAt(tops: FloatArray, heights: FloatArray, y: Float, gap: Float): Int {
        for (i in tops.indices) {
            if (y >= tops[i] - gap / 2 && y < tops[i] + heights[i] + gap / 2) return i
        }
        return -1
    }

    /** Lines fade towards the top and bottom edges: 1 in the middle, 0 at an edge, over [zone] pixels. */
    fun edgeFade(y: Float, viewport: Float, zone: Float): Float =
        if (zone <= 0f) 1f else (minOf(y, viewport - y) / zone).coerceIn(0f, 1f)
}
