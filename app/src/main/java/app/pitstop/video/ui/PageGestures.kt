package app.pitstop.video.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pitstop.video.R
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/** What a swipe over a list does: [step] 1 = towards the next one (finger to the left), -1 = back. False: nothing there. */
internal typealias OnSwipe = (step: Int) -> Boolean

/**
 * Swiping sideways over a page changes it; it follows the finger a little and the new one slides in. Rows that
 * scroll sideways themselves (the chips) and the vertical list keep their own swipes.
 */
@Composable
internal fun Modifier.swipePages(onSwipe: OnSwipe): Modifier {
    val act by rememberUpdatedState(onSwipe)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    return this.graphicsLayer { translationX = shift.value }.pointerInput(Unit) {
        var dragged = 0f
        fun settle(changed: Boolean) = scope.launch {
            if (changed) shift.snapTo(-dragged.sign * size.width * 0.3f)
            shift.animateTo(0f, tween(220))
        }
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onDragCancel = { settle(false) },
            onDragEnd = { settle(abs(dragged) > SWIPE_DP.dp.toPx() && act(if (dragged < 0) 1 else -1)) },
        ) { change, x ->
            change.consume()
            dragged += x
            scope.launch { shift.snapTo(dragged * 0.35f) }
        }
    }
}

/** The bar with what plays: swiped up it opens the player, to the left the next one plays, to the right the one before. */
@Composable
internal fun Modifier.swipeMiniPlayer(onOpen: () -> Unit, onSkip: ((step: Int) -> Unit)?): Modifier {
    val open by rememberUpdatedState(onOpen)
    val skip by rememberUpdatedState(onSkip)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    return this.graphicsLayer { translationX = shift.value; alpha = 1f - (abs(shift.value) / size.width).coerceIn(0f, 0.6f) }.pointerInput(Unit) {
        var dragged = Offset.Zero
        fun settle() = scope.launch { shift.animateTo(0f, tween(180)) }
        detectDragGestures(
            onDragStart = { dragged = Offset.Zero },
            onDragCancel = { settle() },
            onDragEnd = {
                val far = SWIPE_DP.dp.toPx()
                when {
                    -dragged.y > far / 2 && -dragged.y > abs(dragged.x) -> open()
                    abs(dragged.x) > far -> skip?.invoke(if (dragged.x < 0) 1 else -1)
                }
                settle()
            },
        ) { change, by ->
            change.consume()
            dragged += by
            if (skip != null && abs(dragged.x) > abs(dragged.y)) scope.launch { shift.snapTo(dragged.x * 0.6f) }
        }
    }
}

/**
 * A row swiped away to either side: it follows the finger over a red ground with a bin; far enough (or flung),
 * it leaves and [onRemove] runs. Off while [enabled] is false. The grip and the vertical list keep their own drags.
 */
@Composable
internal fun SwipeAway(enabled: Boolean, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val remove by rememberUpdatedState(onRemove)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    Box {
        if (shift.value != 0f) Box(
            Modifier.matchParentSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
            contentAlignment = if (shift.value > 0) Alignment.CenterStart else Alignment.CenterEnd,
        ) { Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.onErrorContainer) }
        // Opaque only while it moves: at rest the page's own background shows.
        val ground = if (shift.value != 0f) Modifier.background(MaterialTheme.colorScheme.surface) else Modifier
        Box(
            Modifier.graphicsLayer { translationX = shift.value }.then(ground).then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    var dragged = 0f
                    val speed = VelocityTracker()
                    fun back() = scope.launch { shift.animateTo(0f, tween(180)) }
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f; speed.resetTracking() },
                        onDragCancel = { back() },
                        onDragEnd = {
                            if (swipedAway(dragged, speed.calculateVelocity().x, size.width, FLING_DP.dp.toPx(), SWIPE_DP.dp.toPx())) scope.launch {
                                shift.animateTo(dragged.sign * size.width, tween(150))
                                remove()
                                shift.snapTo(0f)
                            } else back()
                        },
                    ) { change, x ->
                        change.consume()
                        speed.addPosition(change.uptimeMillis, Offset(dragged + x, 0f))
                        dragged += x
                        scope.launch { shift.snapTo(dragged) }
                    }
                },
            ),
        ) { content() }
    }
}

/** Over 40% of the row, or a fling the same way that went at least [minPx]. */
internal fun swipedAway(dragged: Float, velocity: Float, width: Int, flingPx: Float, minPx: Float): Boolean =
    abs(dragged) > width * 0.4f || (abs(dragged) > minPx && abs(velocity) > flingPx && velocity.sign == dragged.sign)

/** Per second. */
private const val FLING_DP = 800

/** A swipe this long counts. */
private const val SWIPE_DP = 72
