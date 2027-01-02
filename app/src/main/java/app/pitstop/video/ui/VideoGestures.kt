package app.pitstop.video.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.I18n
import app.pitstop.video.core.formatDuration
import app.pitstop.video.player.PlaybackHub
import app.pitstop.video.player.PlaybackSpeed
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the gestures on a video do, as the video apps have them: a double tap on the left / right goes back /
 * on by 10 s and in the middle pauses, holding plays faster, and in full screen swiping sideways seeks, up and
 * down sets the brightness (left half) or the volume (right half). On the player page up and down move the page
 * instead ([page]). A seek is given up by letting go at the top of the picture. [show] tells what happens (null: done), only for a moment when brief.
 */
internal class VideoGestures(private val hub: PlaybackHub, private val activity: Activity?, context: Context, private val show: (text: String?, brief: Boolean) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var level = 0f
    private var seekTo = 0L
    private var giveUp = false

    /** The player page under the finger; null in full screen. */
    var page: PageDrag? = null

    private val seekable get() = !hub.player.isCurrentMediaItemLive && hub.player.duration > 0

    fun doubleTap(side: Int, count: Int) {
        if (side == 0) { hub.togglePause(); return }
        if (!seekable) return
        hub.seekBy(side * STEP_SEC * 1000L)
        show(I18n.s.seekedBy(side * STEP_SEC * count), true)
    }

    /** False when there is nothing to speed up (paused, a live stream). */
    fun hold(): Boolean {
        val speed = hub.holdSpeed(true) ?: return false
        show(I18n.s.holdingSpeed(if (speed > 2f) "3×" else PlaybackSpeed.label(speed)), false)
        return true
    }

    fun release() { hub.holdSpeed(false); show(null, false) }

    fun startSwipe(sideways: Boolean, left: Boolean): Boolean {
        giveUp = false
        val page = page
        when {
            sideways -> { if (!seekable) return false; level = hub.player.currentPosition.toFloat() }
            page != null -> page.start(up = true)
            left -> level = activity?.let(::brightness) ?: return false
            else -> level = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume()
        }
        return true
    }

    /**
     * [part]: how far the finger went, as a share of the picture's width / height; right and up are positive.
     * [cancel]: it is where letting go gives up a seek.
     */
    fun swipe(sideways: Boolean, left: Boolean, part: Float, cancel: Boolean) {
        if (sideways) {
            giveUp = cancel
            if (cancel) { show(I18n.s.seekCancel, false); return }
            seekTo = (level + part * SWIPE_MS).toLong().coerceIn(0, hub.player.duration.coerceAtLeast(0))
            show(I18n.s.seekingTo(formatDuration(seekTo / 1000).ifEmpty { "0:00" }, formatDuration(hub.player.duration / 1000)), false)
            return
        }
        page?.let {
            show(if (it.move() == PageSwipe.FULL_SCREEN) I18n.s.releaseForFullScreen else null, false)
            return
        }
        val now = (level + part * 1.2f).coerceIn(0f, 1f)
        val percent = (now * 100).roundToInt()
        if (left) {
            val window = activity?.window ?: return
            // This window only; not quite black, or the way back can't be seen. The phone's own setting stays.
            window.attributes = window.attributes.apply { screenBrightness = now.coerceAtLeast(0.01f) }
            show(I18n.s.brightness(percent), false)
        } else {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (now * maxVolume()).roundToInt(), 0)
            show(I18n.s.volume(percent), false)
        }
    }

    fun endSwipe(sideways: Boolean, cancelled: Boolean) {
        if (sideways && !cancelled && !giveUp) hub.seekBy(seekTo - hub.player.currentPosition)
        show(null, false)
        if (!sideways) page?.end(cancelled)
    }

    private fun maxVolume() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    /** The window's own brightness, else the phone's (an estimate: its scale differs between makers). */
    private fun brightness(a: Activity): Float = a.window.attributes.screenBrightness.takeIf { it >= 0 }
        ?: (android.provider.Settings.System.getInt(a.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f)

    companion object {
        const val STEP_SEC = 10
        /** A swipe over the whole width moves this far. */
        const val SWIPE_MS = 120_000f

        /** Gives the brightness back to the phone's setting (leaving full screen). */
        fun resetBrightness(activity: Activity?) {
            val window = activity?.window ?: return
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
}

/**
 * Watches the picture for [VideoGestures] before the player's own controls get the touch: single taps and
 * two-finger pinches go through to them untouched, a recognised gesture is taken away from them. Touches in the
 * [top] and [bottom] strips (buttons, progress bar) are left alone. [swipes]: also the swipes (full screen, player page);
 * [middle]: a double tap in the middle counts (not while the player's own buttons are there).
 */
internal fun Modifier.videoGestures(
    gestures: VideoGestures, swipes: Boolean, top: () -> Dp, bottom: () -> Dp, middle: () -> Boolean,
): Modifier = pointerInput(gestures, swipes) {
    var lastUp = Long.MIN_VALUE / 2
    var lastSide = 9
    var count = 0
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val start = down.position
        if (start.y < top().toPx() || start.y > size.height - bottom().toPx()) return@awaitEachGesture
        val side = if (start.x < size.width * 0.35f) -1 else if (start.x > size.width * 0.65f) 1 else 0

        if (side == lastSide && down.uptimeMillis - lastUp < viewConfiguration.doubleTapTimeoutMillis && (side != 0 || middle())) {
            down.consume()
            val up = track(down) {}
            // Every further tap in time goes on seeking.
            lastUp = up?.uptimeMillis ?: (Long.MIN_VALUE / 2)
            if (up != null) gestures.doubleTap(side, ++count)
            return@awaitEachGesture
        }
        count = 0
        lastUp = Long.MIN_VALUE / 2

        // A tap, a swipe, a pinch or (time runs out) a hold.
        var moved: PointerInputChange? = null
        var several = false
        var up: PointerInputChange? = null
        val slop = viewConfiguration.touchSlop
        val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val c = event.changes.firstOrNull { it.id == down.id }
                if (event.changes.size > 1 || c == null) { several = true; break }
                if (!c.pressed) { up = c; break }
                if ((c.position - start).getDistance() > slop) { moved = c; break }
            }
            true
        }
        when {
            decided == null -> if (gestures.hold()) try { track(down) {} } finally { gestures.release() }
            several -> Unit
            up != null -> { lastUp = up!!.uptimeMillis; lastSide = side }
            moved != null && swipes -> {
                val d = moved!!.position - start
                val sideways = abs(d.x) > abs(d.y)
                val left = start.x < size.width / 2
                if (!gestures.startSwipe(sideways, left)) return@awaitEachGesture
                moved!!.consume()
                var ended: PointerInputChange? = null
                try {
                    ended = track(down) { c ->
                        val part = if (sideways) (c.position.x - start.x) / size.width else (start.y - c.position.y) / size.height
                        gestures.swipe(sideways, left, part, cancel = givesUpSeek(start.y, c.position.y, size.height))
                    }
                } finally { gestures.endSwipe(sideways, cancelled = ended == null) }
            }
        }
    }
}

/** In the top fifth of the picture, and clearly moved up to get there: a seek that starts high up isn't given up by itself. */
internal fun givesUpSeek(startY: Float, y: Float, height: Int): Boolean = y < height * 0.2f && startY - y > height * 0.12f

/** Follows the finger of [down], keeping its events from the views below, until it lifts (returned); null when another joins. */
private suspend fun AwaitPointerEventScope.track(down: PointerInputChange, onMove: (PointerInputChange) -> Unit): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val c = event.changes.firstOrNull { it.id == down.id } ?: return null
        event.changes.forEach { it.consume() }
        if (event.changes.size > 1) return null
        if (!c.pressed) return c
        onMove(c)
    }
}
