package app.pitstop.video.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.S

/**
 * The header's History button: what was played ([HistoryList]), then Watch later / Listen later. Those are not
 * playlists: tap plays the list from there; a swipe to the side takes one out (with Undo); finished items leave by themselves when
 * Settings says so.
 */
@Composable
fun LaterTab(graph: AppGraph) {
    val later by graph.later.items.collectAsStateWithLifecycle()
    val history by graph.history.entries.collectAsStateWithLifecycle()
    var id by rememberSaveable { mutableStateOf(RECENT) }
    val list = later.of(id)
    val removed = remember(id) { RemovedRows() }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip("${S.libraryRecent} ${history.size}", id == RECENT) { id = RECENT }
            Chip("${S.watchLaterList} ${later.watch.size}", id == LaterLists.WATCH) { id = LaterLists.WATCH }
            Chip("${S.listenLaterList} ${later.listen.size}", id == LaterLists.LISTEN) { id = LaterLists.LISTEN }
        }
        if (id == RECENT) {
            HistoryList(graph, history)
            return@Column
        }
        if (list.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { graph.hub.playQueue(list) }, enabled = list.isNotEmpty()) {
                Icon(painterResource(R.drawable.ic_play), null); Text(S.playAll)
            }
            OutlinedButton(onClick = { graph.hub.playShuffled(list) }, enabled = list.size > 1) {
                Icon(painterResource(R.drawable.ic_shuffle), null); Text(S.shuffle)
            }
            TextButton(onClick = { graph.later.clear(id) }, enabled = list.isNotEmpty()) { Text(S.laterClear) }
        }
        if (list.isEmpty()) Empty(S.laterEmpty, R.drawable.ic_schedule) else SwipeHint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomRoom()) {
            itemsIndexed(list, key = { _, it -> "${it.source}:${it.id}" }) { i, item ->
                val remove = { graph.later.remove(listOf(item)); removed.add(item.title) { graph.later.putBack(id, i, item) } }
                SwipeAway(enabled = true, onRemove = remove) {
                    VideoRow(graph, item, onClick = { graph.hub.playQueue(list, i) }, modifier = Modifier.removeAction(S.remove, onRemove = remove)) {
                        PlatformBadge(S.sourceName(item.source))
                    }
                }
            }
        }
    }
    UndoBar(removed.titles, removed::undo, removed::forget, Modifier.align(Alignment.BottomCenter))
    }
}

/** The key of the history list among Watch later / Listen later. */
private const val RECENT = "recent"
