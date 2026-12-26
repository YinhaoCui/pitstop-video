package app.pitstop.video.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import app.pitstop.video.AppGraph
import app.pitstop.video.bilibili.BiliDanmaku
import app.pitstop.video.core.Danmaku
import app.pitstop.video.core.DanmakuLayout
import app.pitstop.video.core.DanmakuStyle
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The next segment is fetched this long before it is needed. */
private const val PREFETCH_MS = 60_000L
private const val RETRY_MS = 30_000L

/**
 * Bullet comments (弹幕) over the picture of [item]; nothing for platforms without them. Lay it over the
 * picture with the picture's size. It only draws: touches go to whatever is below.
 */
@Composable
internal fun DanmakuOverlay(
    graph: AppGraph, item: VideoItem, playing: Boolean, modifier: Modifier = Modifier, style: DanmakuStyle = DanmakuStyle(),
) {
    val source = remember(item.source) { graph.source(item.source) }
    if (!style.enabled || !source.supportsDanmaku) return
    val player = graph.hub.player
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    var size by remember { mutableStateOf(IntSize.Zero) }

    // In the small player on a page the comments keep to a little less of the picture than in full screen.
    val inline = size.height < window.height * 0.8f
    val area = if (inline && style.area < 1f) style.area * 0.8f else style.area
    val textPx = with(density) {
        (minOf(size.width, size.height) * 0.05f).coerceIn(11.dp.toPx(), 26.dp.toPx()) * style.scale
    }
    val pen = remember(textPx) { DanmakuPen(textPx) }
    // A new video, size or style starts over; the source still has the segments, so that costs no request.
    val track = remember(item.source, item.id, item.extra, size, area, pen) { DanmakuTrack() }
    var shown by remember { mutableDoubleStateOf(0.0) }

    LaunchedEffect(track) {
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        val spec = DanmakuLayout.Spec(
            width = size.width.toFloat(),
            lanes = DanmakuLayout.lanes(size.height.toFloat(), area, pen.laneHeight),
            gap = textPx,
        )
        // Not the drawing one: this measures on another thread.
        val measure = DanmakuPen(textPx)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val loaded = runCatchingCancellable {
                    track.load(player.currentPosition, player.duration, { source.danmaku(item, it) }) { comments, before ->
                        withContext(Dispatchers.Default) { DanmakuLayout.place(comments, spec, before, measure::width) }
                    }
                }
                // Comments are an extra: without them the video just plays on, and they are asked for again later.
                delay(if (loaded.isSuccess) 500 else RETRY_MS)
            }
        }
    }

    LaunchedEffect(track, playing) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            while (true) {
                val moving = playing && player.isPlaying
                if (moving && track.anyVisible(shown)) {
                    withFrameNanos { now ->
                        val dt = if (last == 0L) 0.0 else (now - last) / 1e6
                        last = now
                        shown = DanmakuLayout.follow(shown, player.currentPosition, dt, player.playbackParameters.speed)
                    }
                } else {
                    // Paused or nothing to show: no frames, just a look at where the player is (it may be seeked).
                    last = 0L
                    val at = player.currentPosition
                    shown = if (moving) at.toDouble() else DanmakuLayout.follow(shown, at, 0.0, 1f)
                    delay(if (moving) 50 else 200)
                }
            }
        }
    }

    // The layer fades text and outline as one; the position is read while drawing, so frames don't recompose.
    Canvas(modifier.onSizeChanged { size = it }.clipToBounds().graphicsLayer { alpha = style.opacity }) {
        val at = shown
        drawIntoCanvas { canvas ->
            track.forEachVisible(at) { pen.draw(canvas.nativeCanvas, it, it.x(at, this.size.width)) }
        }
    }
}

/** The comments laid out so far, by segment (1-based, like Bilibili's). Main thread only. */
private class DanmakuTrack {
    /** Replaced, never changed, so a drawing pass sees one consistent state (and redraws when it is replaced). */
    private var segments by mutableStateOf<Map<Int, List<DanmakuLayout.Placed>>>(emptyMap())

    /**
     * Gets the segments needed around [positionMs] that are missing, in order. A comment can still be
     * crossing the picture when its segment ends, so just after a border the previous one counts too.
     */
    suspend fun load(
        positionMs: Long, durationMs: Long,
        fetch: suspend (Int) -> List<Danmaku>,
        place: suspend (List<Danmaku>, List<DanmakuLayout.Placed>) -> List<DanmakuLayout.Placed>,
    ) {
        val end = if (durationMs == C.TIME_UNSET) Long.MAX_VALUE else durationMs
        val needed = longArrayOf(positionMs - DanmakuLayout.SCROLL_MS, positionMs, minOf(positionMs + PREFETCH_MS, maxOf(end - 1, positionMs)))
            .map { (it.coerceAtLeast(0) / BiliDanmaku.SEGMENT_MS).toInt() + 1 }.distinct()
        if (needed.all { it in segments }) return
        var changed = -1
        for (n in needed) {
            // Laid out again when the one before it is new: its last comments take lanes in this one.
            if (n in segments && changed != n - 1) continue
            val placed = place(fetch(n), segments[n - 1].orEmpty())
            segments = segments.filterKeys { it in needed } + (n to placed)
            changed = n
        }
    }

    fun anyVisible(at: Double): Boolean {
        forEachVisible(at) { return true }
        return false
    }

    inline fun forEachVisible(at: Double, action: (DanmakuLayout.Placed) -> Unit) {
        val now = segments
        val last = (at.toLong() / BiliDanmaku.SEGMENT_MS).toInt() + 1
        for (n in last - 1..last) {
            val placed = now[n] ?: continue
            for (i in DanmakuLayout.firstVisible(placed, at) until placed.size) {
                val p = placed[i]
                if (p.comment.timeMs > at) break
                if (p.visible(at)) action(p)
            }
        }
    }
}

/** Draws comments of [textPx] with a thin outline, so they are readable on any picture. */
private class DanmakuPen(private val textPx: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = textPx }
    private val outline = Paint(fill).apply { style = Paint.Style.STROKE; strokeWidth = textPx * 0.12f; strokeJoin = Paint.Join.ROUND }
    private val ascent = -fill.fontMetrics.ascent
    val laneHeight = fill.fontMetrics.run { descent - ascent } * 1.1f

    /** Small comments are smaller; big ones stay normal, so every comment fits its lane. */
    private fun size(c: Danmaku) = textPx * (c.size.toFloat() / Danmaku.NORMAL_SIZE).coerceIn(0.7f, 1f)

    fun width(c: Danmaku): Float {
        fill.textSize = size(c)
        return fill.measureText(c.text)
    }

    fun draw(canvas: android.graphics.Canvas, p: DanmakuLayout.Placed, x: Float) {
        val c = p.comment
        val y = p.lane * laneHeight + ascent
        val dark = ((c.color shr 16 and 0xFF) * 3 + (c.color shr 8 and 0xFF) * 6 + (c.color and 0xFF)) < 400
        outline.color = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        fill.color = 0xFF000000.toInt() or c.color
        outline.textSize = size(c)
        fill.textSize = outline.textSize
        canvas.drawText(c.text, x, y, outline)
        canvas.drawText(c.text, x, y, fill)
    }
}
