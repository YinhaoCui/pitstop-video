package app.pitstop.video.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.pitstop.video.R
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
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

/** What letting go of the player page does. */
internal enum class PageSwipe { STAY, CLOSE, FULL_SCREEN }

/** Dragged [far] enough, or flung the same way after [near]: down closes the page, up goes to full screen. */
internal fun pageSwipe(dragged: Float, velocity: Float, near: Float, far: Float, fling: Float): PageSwipe {
    val flung = abs(velocity) > fling
    val sameWay = velocity.sign == dragged.sign
    val goes = if (flung) sameWay && abs(dragged) > near else abs(dragged) > far
    return if (!goes) PageSwipe.STAY else if (dragged > 0) PageSwipe.CLOSE else PageSwipe.FULL_SCREEN
}

/**
 * The player page under a finger: pulled down it follows and closes, swiped up it goes to full screen. The
 * gestures are noticed on things that move with the page, so the finger is read from [watch], on a box
 * around it that stays where it is; the page takes its place from [shift].
 */
internal class PageDrag(private val scope: CoroutineScope, private val density: Density, private val onClose: () -> Unit, private val onFullScreen: () -> Unit) {
    val shift = Animatable(0f)
    private val speed = VelocityTracker()
    private var finger = Offset.Zero
    private var time = 0L
    private var height = 0
    private var from = 0f
    private var up = false

    val watch = Modifier.pointerInput(this) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                height = size.height
                event.changes.firstOrNull { it.pressed }?.let { finger = it.position; time = it.uptimeMillis }
            }
        }
    }

    /** [up]: full screen can be reached from here. */
    fun start(up: Boolean) {
        this.up = up
        from = finger.y
        speed.resetTracking()
        speed.addPosition(time, finger)
    }

    /** Follows the finger; what letting go here would do, a fling aside. */
    fun move(): PageSwipe {
        speed.addPosition(time, finger)
        val dragged = finger.y - from
        scope.launch { shift.snapTo(dragged.coerceAtLeast(0f)) }
        return result(0f)
    }

    fun end(cancelled: Boolean) {
        when (if (cancelled) PageSwipe.STAY else result(speed.calculateVelocity().y)) {
            PageSwipe.STAY -> scope.launch { shift.animateTo(0f, tween(180)) }
            PageSwipe.CLOSE -> scope.launch { shift.animateTo(height.toFloat(), tween(200)); onClose() }
            PageSwipe.FULL_SCREEN -> { scope.launch { shift.snapTo(0f) }; onFullScreen() }
        }
    }

    private fun result(velocity: Float): PageSwipe = with(density) {
        pageSwipe(finger.y - from, velocity, near = (SWIPE_DP / 3).dp.toPx(), far = SWIPE_DP.dp.toPx(), fling = FLING_DP.dp.toPx())
    }.takeIf { up || it != PageSwipe.FULL_SCREEN } ?: PageSwipe.STAY
}

/**
 * A song's cover or lyrics: swiped to the left the next song plays, to the right the one before ([onSkip]).
 * With a [page], pulling down closes it, as long as [atTop] (else the list scrolls). Everything else goes
 * through to what is below the finger.
 */
@Composable
internal fun Modifier.songGestures(onSkip: ((step: Int) -> Unit)?, page: PageDrag? = null, atTop: () -> Boolean = { true }): Modifier {
    val skip by rememberUpdatedState(onSkip)
    val top by rememberUpdatedState(atTop)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    return this.pointerInput(page) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var sideways: Boolean? = null
            var dragged = 0f
            var lifted = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val c = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size > 1) break
                    val by = c.position - down.position
                    if (sideways == null) {
                        if (!c.pressed) break
                        if (by.getDistance() <= viewConfiguration.touchSlop) continue
                        sideways = when {
                            abs(by.x) > abs(by.y) && skip != null -> true
                            by.y > abs(by.x) && page != null && top() -> { page.start(up = false); false }
                            else -> break
                        }
                    }
                    c.consume()
                    if (!c.pressed) { lifted = true; break }
                    if (sideways) {
                        dragged = by.x
                        scope.launch { shift.snapTo(dragged * 0.6f) }
                    } else page?.move()
                }
            } finally {
                if (sideways == true) {
                    if (lifted && abs(dragged) > SWIPE_DP.dp.toPx()) skip?.invoke(if (dragged < 0) 1 else -1)
                    scope.launch { shift.animateTo(0f, tween(180)) }
                } else if (sideways == false) page?.end(cancelled = !lifted)
            }
        }
    }.graphicsLayer { translationX = shift.value; alpha = 1f - (abs(shift.value) / size.width).coerceIn(0f, 0.6f) }
}

/** The swipe of [SwipeAway], for screen readers. */
internal fun Modifier.removeAction(label: String, enabled: Boolean = true, onRemove: () -> Unit): Modifier = semantics {
    if (enabled) customActions = listOf(CustomAccessibilityAction(label) { onRemove(); true })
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
