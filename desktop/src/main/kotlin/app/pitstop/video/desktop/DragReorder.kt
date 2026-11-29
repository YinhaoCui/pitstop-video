package app.pitstop.video.desktop

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex

/**
 * Drag to reorder in a lazy grid or list: press an item and drag it, the others make room. [onMove]
 * runs each time it passes another item (the list is reordered live), so the stored list is always
 * the one on screen. [first] is the lazy index of list entry 0 (1 when a header sits above).
 */
class DragReorder internal constructor(
    private val bounds: () -> List<Pair<Int, Rect>>,
    private val viewportHeight: () -> Int,
    private val scroll: suspend (Float) -> Unit,
) {
    internal var first = 0
    internal var count = 0
    internal var onMove: (Int, Int) -> Unit = { _, _ -> }

    /** The list index being dragged, or null. */
    var dragging by mutableStateOf<Int?>(null)
        private set
    private var pointer by mutableStateOf(Offset.Zero)
    private var grab = Offset.Zero

    private fun entryAt(p: Offset): Int? =
        bounds().firstOrNull { (_, r) -> r.contains(p) }?.first?.minus(first)?.takeIf { it in 0 until count }

    private fun rectOf(entry: Int): Rect? = bounds().firstOrNull { it.first == entry + first }?.second

    internal fun start(at: Offset) {
        val i = entryAt(at) ?: return
        val r = rectOf(i) ?: return
        dragging = i
        pointer = at
        grab = at - r.topLeft
    }

    internal fun drag(delta: Offset) {
        pointer += delta
        follow()
    }

    private fun follow() {
        val d = dragging ?: return
        val target = entryAt(pointer) ?: return
        if (target != d) {
            onMove(d, target)
            dragging = target
        }
    }

    internal fun end() { dragging = null }

    /** How far the dragged item is drawn from its slot: it follows the mouse. */
    fun offsetOf(entry: Int): Offset {
        if (entry != dragging) return Offset.Zero
        val r = rectOf(entry) ?: return Offset.Zero
        return pointer - grab - r.topLeft
    }

    /** Scrolls while the dragged item is held near the top or bottom edge. */
    internal suspend fun autoScroll() {
        val edge = 56f
        while (dragging != null) {
            val h = viewportHeight().toFloat()
            val y = pointer.y
            val speed = when {
                y < edge -> -(edge - y) / 3f
                y > h - edge -> (y - (h - edge)) / 3f
                else -> 0f
            }
            if (speed != 0f) {
                scroll(speed)
                follow()
            }
            withFrameNanos { }
        }
    }
}

@Composable
fun rememberGridReorder(grid: LazyGridState): DragReorder = remember(grid) {
    DragReorder(
        bounds = {
            grid.layoutInfo.visibleItemsInfo.map {
                it.index to Rect(Offset(it.offset.x.toFloat(), it.offset.y.toFloat()), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
            }
        },
        viewportHeight = { grid.layoutInfo.viewportSize.height },
        scroll = { grid.scrollBy(it) },
    )
}

@Composable
fun rememberListReorder(list: LazyListState): DragReorder = remember(list) {
    DragReorder(
        bounds = {
            val w = list.layoutInfo.viewportSize.width.toFloat()
            list.layoutInfo.visibleItemsInfo.map { it.index to Rect(0f, it.offset.toFloat(), w, (it.offset + it.size).toFloat()) }
        },
        viewportHeight = { list.layoutInfo.viewportSize.height },
        scroll = { list.scrollBy(it) },
    )
}

/**
 * On the lazy grid / list itself: mouse drags there reorder its [count] entries. A press without a
 * drag stays a click on the item.
 */
@Composable
fun Modifier.dragReorder(state: DragReorder, count: Int, first: Int = 0, onMove: (Int, Int) -> Unit): Modifier {
    val move by rememberUpdatedState(onMove)
    state.first = first
    state.count = count
    state.onMove = { a, b -> move(a, b) }
    val active = state.dragging != null
    LaunchedEffect(active) { if (active) state.autoScroll() }
    return pointerInput(state) {
        detectDragGestures(
            onDragStart = { state.start(it) },
            onDragEnd = { state.end() },
            onDragCancel = { state.end() },
            onDrag = { change, delta -> if (state.dragging != null) { change.consume(); state.drag(delta) } },
        )
    }
}

/** On each item: the dragged one floats above the rest and follows the mouse. */
fun Modifier.reorderItem(state: DragReorder, entry: Int): Modifier =
    zIndex(if (state.dragging == entry) 1f else 0f).graphicsLayer {
        val o = state.offsetOf(entry)
        translationX = o.x
        translationY = o.y
        if (state.dragging == entry) { shadowElevation = 16f; alpha = 0.92f }
    }
