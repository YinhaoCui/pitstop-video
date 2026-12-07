package app.pitstop.video.player

import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import kotlin.math.abs

/**
 * The playback speeds offered (0.5× to 2× in steps of 0.25) and which items get one. The chosen speed is
 * one value ([Settings.playbackSpeed]); songs and live streams always play at 1×, and the next video or
 * podcast plays at the chosen speed again.
 */
object PlaybackSpeed {
    val steps: List<Float> = (0..6).map { Settings.SPEED_MIN + it * 0.25f }

    /** The offered speed nearest to [speed]. */
    fun snap(speed: Float): Float = steps.minBy { abs(it - speed) }

    /** One step faster ([by] = 1) or slower (-1), stopping at 0.5× and 2×. */
    fun step(speed: Float, by: Int): Float = steps[(steps.indexOf(snap(speed)) + by).coerceIn(steps.indices)]

    /** The car's one-tap button: the next faster speed, and after 2× back to 0.5×. */
    fun cycle(speed: Float): Float = steps[(steps.indexOf(snap(speed)) + 1) % steps.size]

    /**
     * Whether the chosen speed applies to an item of [source]: videos and podcasts do; songs, radio, a video
     * fetched as sound only ([noPicture], it plays like a song) and live streams play at 1×.
     */
    fun applies(source: SourceId?, noPicture: Boolean, live: Boolean): Boolean = when {
        source == null || live || source.live -> false
        source == SourceId.PODCASTS -> true
        else -> !source.music && !noPicture
    }

    /** The speed the player runs at for that item. */
    fun effective(chosen: Float, applies: Boolean): Float = if (applies) snap(chosen) else 1f

    /** "1×", "1.25×", "0.5×". */
    fun label(speed: Float): String {
        val s = snap(speed)
        val text = if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().trimEnd('0')
        return "$text×"
    }
}
