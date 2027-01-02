package app.pitstop.video.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.S
import app.pitstop.video.core.formatDuration
import app.pitstop.video.player.ChapterMarks
import app.pitstop.video.player.HubState
import kotlinx.coroutines.delay

/**
 * The controls on the small picture, in one line: play / pause, the progress bar with the time, full screen.
 * On the player page also the way back ([onBack]) and the ⋮ menu ([topEnd]) at the top. A tap shows or hides
 * them ([videoGestures] has the other gestures); hidden, a thin line keeps showing the progress.
 */
@Composable
internal fun BoxScope.CompactControls(
    graph: AppGraph,
    s: HubState,
    onFullscreen: (() -> Unit)?,
    onBack: (() -> Unit)?,
    topEnd: (@Composable (onBusy: (Boolean) -> Unit) -> Unit)?,
) {
    val hub = graph.hub
    val item = s.current
    var shown by remember { mutableStateOf(true) }
    // The menu or one of its windows is open.
    var busy by remember { mutableStateOf(false) }
    var dragging by remember(item) { mutableStateOf<Float?>(null) }
    // Reset with the video, so the last one's time doesn't show for a moment.
    var position by remember(item) { mutableLongStateOf(0L) }
    var duration by remember(item) { mutableLongStateOf(0L) }
    // A video that couldn't be loaded: the player still holds the one before, whose time isn't this one's.
    val failed = s.error != null && s.videoLines == null
    LaunchedEffect(item, s.loading, failed) {
        while (!s.loading && !failed) {
            position = hub.player.currentPosition.coerceAtLeast(0)
            duration = if (item?.source?.live == true) 0 else hub.player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    // Paused or loading, they stay; otherwise they leave the picture alone after a moment.
    LaunchedEffect(shown, busy, dragging != null, s.wantsToPlay, s.loading, item) {
        if (shown && !busy && dragging == null && s.wantsToPlay && !s.loading) { delay(3_500); shown = false }
    }
    val fraction = (dragging ?: if (duration > 0) position.toFloat() / duration else 0f).coerceIn(0f, 1f)
    val color = MochiTheme.colorScheme.primary
    val marks = remember(s.chapters, duration) { ChapterMarks.fractions(s.chapters, duration) }

    // The queue of last time has its own play button in the middle: not covered by this.
    if (!s.restored) Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { shown = !shown }) },
    )
    if (!shown && !busy) {
        if (duration > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).drawBehind { track(fraction, color, FloatArray(0)) })
        return
    }
    if (onBack != null || topEnd != null) Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), S.back, tint = Color.White) }
        Spacer(Modifier.weight(1f))
        topEnd?.invoke { busy = it }
    }
    if (!s.restored) Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f), Color.Black.copy(alpha = 0.85f))))
            .padding(start = 4.dp, end = 4.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = hub::togglePause) {
            Icon(painterResource(if (s.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), S.playPause, tint = Color.White)
        }
        if (duration > 0) {
            SeekLine(
                fraction, color, marks, Modifier.weight(1f), onDrag = { dragging = it },
                onDrop = {
                    dragging?.let {
                        hub.seekToFraction(it)
                        // Show the new spot now instead of jumping back until the next update.
                        position = (it * duration).toLong()
                    }
                    dragging = null
                },
            )
            Spacer(Modifier.size(8.dp))
            val at = dragging?.let { (it * duration).toLong() } ?: position
            Text(
                "${formatDuration(at / 1000).ifEmpty { "0:00" }}/${formatDuration(duration / 1000)}",
                color = Color.White, maxLines = 1, style = MochiTheme.textStyles.labelMedium,
            )
        } else Spacer(Modifier.weight(1f))
        if (onFullscreen != null) IconButton(onClick = onFullscreen) {
            Icon(painterResource(R.drawable.ic_fullscreen), S.fullScreen, tint = Color.White)
        }
    }
}

private val BALL = 12.dp

/** The progress line with a ball to drag; a tap on the line jumps there. */
@Composable
private fun SeekLine(fraction: Float, color: Color, marks: FloatArray, modifier: Modifier, onDrag: (Float) -> Unit, onDrop: () -> Unit) {
    val drag by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    Box(
        modifier.height(44.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { drag(it.coerceIn(0f, 1f)); drop(); true }
            }
            .pointerInput(Unit) {
                val edge = BALL.toPx() / 2
                fun at(x: Float) = ((x - edge) / (size.width - 2 * edge).coerceAtLeast(1f)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    drag(at(down.position.x))
                    horizontalDrag(down.id) { it.consume(); drag(at(it.position.x)) }
                    drop()
                }
            }
            .padding(horizontal = BALL / 2).drawBehind {
                // Line and ball are drawn together, on one middle: placed apart, each is rounded to whole pixels by
                // itself and the ball sits off the line on some screens.
                val thick = 3.dp.toPx()
                inset(0f, (size.height - thick) / 2) { track(fraction, color, marks) }
                drawCircle(Color.White, BALL.toPx() / 2, Offset(size.width * fraction, size.height / 2))
            },
    )
}

/** The progress line: played part, the rest, and a gap where each chapter starts. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.track(fraction: Float, color: Color, marks: FloatArray) {
    drawRect(Color.White.copy(alpha = 0.35f))
    drawRect(color, size = Size(size.width * fraction, size.height))
    marks.forEach { drawRect(Color.Black.copy(alpha = 0.8f), Offset(size.width * it - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) }
}
