package app.pitstop.video.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.formatDuration
import kotlinx.coroutines.delay

/** Above the queue: how to edit it. */
@Composable
fun QueueHeader() {
    Text(
        S.queueEditHint, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * One queue entry: ⋮⋮ drag handle, small cover, title, creator. Tap plays it; long-press selects it (see
 * [selection]); a swipe to the side takes it out ([QueueUndoBar] brings it back); the ⋮ button opens Move to top / Add to
 * playlist (the grip reorders). The playing one can't be swiped, a slip would stop it: its menu has Remove.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueueRow(
    graph: AppGraph, item: VideoItem, i: Int, current: Int, size: Int, reorder: ReorderState, onPlay: () -> Unit,
    /** Long-press selects (several entries can then be removed or saved at once). */
    selection: ItemSelection,
) {
    val selecting = selection.active
    val key = "$i"
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (adding) AddToPlaylistDialog(graph, item) { adding = false }
    val haptics = LocalHapticFeedback.current
    val playing = i == current
    val removeLabel = S.removeFromQueue
    val thumb by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item) }
    Box(Modifier.reorderable(reorder, i, MaterialTheme.colorScheme.surfaceContainerHigh)) {
        SwipeAway(enabled = !selecting && !playing, onRemove = { graph.hub.removeFromQueue(i) }) { Row(
            Modifier.fillMaxWidth()
                .removeAction(removeLabel, enabled = !selecting && !playing) { graph.hub.removeFromQueue(i) }
                .combinedClickable(
                    onClick = { if (selecting) selection.toggle(key) else onPlay() },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        selection.longPress(key)
                    },
                )
                .padding(start = 0.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) androidx.compose.material3.Checkbox(checked = selection.isSelected(key), onCheckedChange = null, Modifier.padding(horizontal = 12.dp))
            else DragHandle(reorder, i, size)
            Box(
                Modifier.width(if (item.source.music) 44.dp else 72.dp).aspectRatio(if (item.source.music) 1f else 16f / 9f)
                    .clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (playing) Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_play), S.nowPlaying, Modifier.size(20.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = if (playing) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                    color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                val sub = listOfNotNull(item.author, formatDuration(item.durationSec).ifEmpty { null }).joinToString(" · ")
                if (sub.isNotEmpty()) Text(
                    sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!selecting) IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more), S.queueOptions) }
        } }
        val hub = graph.hub
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.padding(end = 8.dp)) {
            val close = { menu = false }
            DropdownMenuItem(text = { Text(S.moveToTop) }, enabled = i > 0, onClick = { close(); hub.moveInQueue(i, 0) })
            DropdownMenuItem(text = { Text(S.addToPlaylist) }, onClick = { close(); adding = true })
            if (playing) DropdownMenuItem(
                text = { Text(S.removeFromQueue, color = MaterialTheme.colorScheme.error) },
                onClick = { close(); hub.removeFromQueue(i) },
            )
        }
    }
}

/** At the bottom after something was taken out of the queue: what, and Undo; goes by itself after a moment. */
@Composable
fun QueueUndoBar(graph: AppGraph, modifier: Modifier = Modifier) {
    val removed by graph.hub.removed.collectAsStateWithLifecycle()
    // Leaving the list ends the chance to undo.
    DisposableEffect(Unit) { onDispose { graph.hub.forgetRemoved() } }
    UndoBar(removed.map { it.title }, onUndo = graph.hub::undoRemove, onForget = graph.hub::forgetRemoved, modifier)
}

/** The rows swiped out of a list ([UndoBar] shows them) and how each is put back. */
@Stable
internal class RemovedRows {
    private val rows = mutableStateListOf<Pair<String, () -> Unit>>()
    val titles: List<String> get() = rows.map { it.first }

    fun add(title: String, putBack: () -> Unit) { rows += title to putBack }

    /** The last one first, so each finds the place it had. */
    fun undo() {
        val back = rows.reversed()
        rows.clear()
        back.forEach { it.second() }
    }

    fun forget() = rows.clear()
}

/** What was taken out, and Undo; [onForget] after a moment. */
@Composable
internal fun UndoBar(titles: List<String>, onUndo: () -> Unit, onForget: () -> Unit, modifier: Modifier = Modifier) {
    if (titles.isEmpty()) return
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(titles) {
        delay(accessibility?.calculateRecommendedTimeoutMillis(UNDO_MS, containsText = true, containsControls = true) ?: UNDO_MS)
        onForget()
    }
    Snackbar(
        modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        action = { TextButton(onClick = onUndo) { Text(S.undo, color = MaterialTheme.colorScheme.inversePrimary) } },
    ) { Text(S.removedFromQueue(titles), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private const val UNDO_MS = 5_000L
