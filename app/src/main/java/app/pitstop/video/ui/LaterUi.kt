package app.pitstop.video.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
 * Watch later / Listen later: its own section (header button), not a playlist. Tap plays the list
 * from there; the bin takes one out; finished items leave by themselves when Settings says so.
 * Recently played ([HistoryList]) is the third list here.
 */
@Composable
fun LaterTab(graph: AppGraph) {
    val later by graph.later.items.collectAsStateWithLifecycle()
    val history by graph.history.entries.collectAsStateWithLifecycle()
    var id by rememberSaveable { mutableStateOf(LaterLists.WATCH) }
    val list = later.of(id)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(id == LaterLists.WATCH, onClick = { id = LaterLists.WATCH }, label = { Text("${S.watchLaterList} ${later.watch.size}") })
            FilterChip(id == LaterLists.LISTEN, onClick = { id = LaterLists.LISTEN }, label = { Text("${S.listenLaterList} ${later.listen.size}") })
            FilterChip(id == RECENT, onClick = { id = RECENT }, label = { Text("${S.libraryRecent} ${history.size}") })
        }
        if (id == RECENT) {
            HistoryList(graph, history)
            return@Column
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { graph.hub.playQueue(list) }, enabled = list.isNotEmpty()) {
                Icon(painterResource(R.drawable.ic_play), null); Spacer(Modifier.size(6.dp)); Text(S.playAll)
            }
            OutlinedButton(onClick = { graph.hub.playShuffled(list) }, enabled = list.size > 1) {
                Icon(painterResource(R.drawable.ic_shuffle), null); Spacer(Modifier.size(6.dp)); Text(S.shuffle)
            }
            TextButton(onClick = { graph.later.clear(id) }, enabled = list.isNotEmpty()) { Text(S.laterClear) }
        }
        if (list.isEmpty()) Text(S.laterEmpty, Modifier.padding(24.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list, key = { _, it -> "${it.source}:${it.id}" }) { i, item ->
                VideoRow(graph, item, onClick = { graph.hub.playQueue(list, i) }) {
                    PlatformBadge(S.sourceName(item.source))
                    IconButton(onClick = { graph.later.remove(listOf(item)) }) {
                        Icon(painterResource(R.drawable.ic_delete), S.remove)
                    }
                }
            }
        }
    }
}

/** The key of the Recently played list among Watch later / Listen later. */
private const val RECENT = "recent"
