package app.pitstop.video.core

/** One bullet comment (弹幕) of a video, shown from [timeMs] on. */
data class Danmaku(
    val timeMs: Long,
    val text: String,
    val mode: Mode = Mode.SCROLL,
    /** 0xRRGGBB. */
    val color: Int = 0xFFFFFF,
    /** The platform's font size; [NORMAL_SIZE] is the usual one. */
    val size: Int = NORMAL_SIZE,
) {
    enum class Mode { SCROLL, TOP, BOTTOM }

    companion object {
        const val NORMAL_SIZE = 25
    }
}

/** How bullet comments look: [opacity] 0.2..1, text [scale] 0.5..1.5, [area] the share of the picture's height they may cover. */
data class DanmakuStyle(
    val enabled: Boolean = true,
    val opacity: Float = 0.8f,
    val scale: Float = 1f,
    val area: Float = 0.5f,
)

/**
 * Where bullet comments go. Lanes are given out once, in time order, and everything drawn follows from
 * the player position alone, so pausing, seeking and speed changes need no handling. Pure, unit-tested;
 * drawn by DanmakuOverlay.
 */
object DanmakuLayout {
    /** A scrolling comment crosses the picture in this time, whatever its length (long ones move faster). */
    const val SCROLL_MS = 8_000L
    /** Comments fixed at the top or bottom stay this long. */
    const val FIXED_MS = 4_000L

    /** The room there is, in pixels. [gap]: least space between two comments in one lane. */
    data class Spec(val width: Float, val lanes: Int, val gap: Float, val maxOnScreen: Int = 80)

    /** A comment with its lane (0 = top) and measured text width. */
    class Placed(val comment: Danmaku, val lane: Int, val width: Float) {
        val endMs = comment.timeMs + if (comment.mode == Danmaku.Mode.SCROLL) SCROLL_MS else FIXED_MS

        fun visible(positionMs: Double) = positionMs >= comment.timeMs && positionMs < endMs

        /** Left edge of the text: from just outside the right edge to just outside the left one, or centred. */
        fun x(positionMs: Double, screen: Float): Float =
            if (comment.mode != Danmaku.Mode.SCROLL) (screen - width) / 2
            else (screen - (screen + width) * (positionMs - comment.timeMs) / SCROLL_MS).toFloat()
    }

    /** Lanes of [laneHeight] in the top [area] of [height]; at least one. */
    fun lanes(height: Float, area: Float, laneHeight: Float): Int =
        if (laneHeight <= 0f) 1 else (height * area / laneHeight).toInt().coerceAtLeast(1)

    /**
     * Gives [comments] (sorted by time) their lanes, following on from [before] (the segment played before
     * them). Those that find no free lane are dropped. Comments fixed at the bottom sit at the bottom of the
     * lanes, not of the picture, where the subtitles are; top and bottom ones get half the lanes each.
     */
    fun place(comments: List<Danmaku>, spec: Spec, before: List<Placed> = emptyList(), measure: (Danmaku) -> Float): List<Placed> {
        val start = comments.firstOrNull()?.timeMs ?: return emptyList()
        val all = before.filterTo(ArrayList()) { it.endMs > start }
        val seeded = all.size
        val last = Array(Danmaku.Mode.entries.size) { arrayOfNulls<Placed>(spec.lanes) }
        for (p in all) if (p.lane < spec.lanes) last[p.comment.mode.ordinal][p.lane] = p
        val topLanes = (spec.lanes + 1) / 2
        for (c in comments) {
            if (onScreen(all, c.timeMs) >= spec.maxOnScreen) continue
            val width = measure(c)
            if (c.mode != Danmaku.Mode.SCROLL && width > spec.width) continue
            val lanes = when (c.mode) {
                Danmaku.Mode.SCROLL -> 0 until spec.lanes
                Danmaku.Mode.TOP -> 0 until topLanes
                Danmaku.Mode.BOTTOM -> spec.lanes - 1 downTo topLanes
            }
            val taken = last[c.mode.ordinal]
            val lane = lanes.firstOrNull { fits(taken[it], c, width, spec) } ?: continue
            Placed(c, lane, width).also { taken[lane] = it; all += it }
        }
        return all.subList(seeded, all.size).toList()
    }

    private fun onScreen(all: List<Placed>, timeMs: Long): Int {
        var n = 0
        for (i in all.indices.reversed()) {
            if (all[i].comment.timeMs + SCROLL_MS <= timeMs) break
            if (all[i].endMs > timeMs) n++
        }
        return n
    }

    /**
     * Whether [c] may follow [ahead] in its lane. Both move at constant speed, so they never touch if they
     * are apart both when [c] appears and when [ahead] leaves.
     */
    private fun fits(ahead: Placed?, c: Danmaku, width: Float, spec: Spec): Boolean {
        if (ahead == null || c.timeMs >= ahead.endMs) return true
        if (c.mode != Danmaku.Mode.SCROLL) return false
        val tail = ahead.x(c.timeMs.toDouble(), spec.width) + ahead.width
        val headThen = Placed(c, 0, width).x(ahead.endMs.toDouble(), spec.width)
        return tail + spec.gap <= spec.width && headThen >= spec.gap
    }

    /** Index in [placed] (sorted by time) of the first comment that can still be on screen at [positionMs]. */
    fun firstVisible(placed: List<Placed>, positionMs: Double): Int {
        var lo = 0
        var hi = placed.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (placed[mid].comment.timeMs + SCROLL_MS <= positionMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * The position to draw, [dtMs] after [shown] was: runs on by the clock and leans gently towards what the
     * player reports, whose steps would make the text jitter. Further off than [JUMP_MS] (a seek), it jumps.
     */
    fun follow(shown: Double, playerMs: Long, dtMs: Double, speed: Float): Double {
        val next = shown + dtMs * speed
        val off = playerMs - next
        return if (off > JUMP_MS || off < -JUMP_MS) playerMs.toDouble() else next + off * (dtMs / 300).coerceAtMost(1.0)
    }

    private const val JUMP_MS = 250.0
}
