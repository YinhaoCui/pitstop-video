package app.pitstop.video.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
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

/** A swipe this long counts. */
private const val SWIPE_DP = 72
