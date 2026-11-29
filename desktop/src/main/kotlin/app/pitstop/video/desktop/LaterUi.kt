package app.pitstop.video.desktop

import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.S

/** Watch later / Listen later: a section of its own in the rail, not a playlist. */
@Composable
fun LaterScreen(app: AppState) {
    val later by app.graph.later.items.collectAsState()
    var id by remember { mutableStateOf(LaterLists.WATCH) }
    val items = later.of(id)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(id == LaterLists.WATCH, onClick = { id = LaterLists.WATCH }, label = { Text("${S.watchLaterList} ${later.watch.size}") })
            FilterChip(id == LaterLists.LISTEN, onClick = { id = LaterLists.LISTEN }, label = { Text("${S.listenLaterList} ${later.listen.size}") })
            Spacer(Modifier.weight(1f))
            Button(onClick = { app.playAll(items, 0) }, enabled = items.isNotEmpty()) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(S.playAll) }
            OutlinedButton(onClick = { app.playAll(items.shuffled(), 0) }, enabled = items.size > 1) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(6.dp)); Text(S.shuffle) }
            TextButton(onClick = { app.graph.later.clear(id) }, enabled = items.isNotEmpty()) { Text(S.laterClear) }
        }
        // Rebuilt (at once, nothing to load) when the list changes, so moves and removals show.
        val list = remember(items) { PagedList.fixed(app.scope, items) }
        ItemGrid(
            app, null, list,
            header = {
                Text(
                    if (items.isEmpty()) S.laterEmpty else S.desktopSelectHint,
                    style = if (items.isEmpty()) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            extraMenu = { item, _, close ->
                DropdownMenuItem(text = { Text(S.remove) }, onClick = { close(); app.graph.later.remove(listOf(item)) })
            },
            selectionActions = { picked, _, clear ->
                TextButton(onClick = { app.graph.later.remove(picked); clear() }) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(4.dp)); Text(S.remove)
                }
            },
            onMove = { from, to -> app.graph.later.move(id, from, to) },
        )
    }
}
