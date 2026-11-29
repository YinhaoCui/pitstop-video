package app.pitstop.video.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem

/** The Playlists section: the same playlists file format as the phone (playlists.json). */
@Composable
fun PlaylistsScreen(app: AppState) {
    val top = app.playlistStack.lastOrNull()
    when (top) {
        is Page.PlaylistPg -> PlaylistDetail(app, top.playlistId)
        is Page.FolderPg -> Column(Modifier.fillMaxSize()) {
            BackRow(app, top.folder.title)
            val list = remember(top) { PagedList(app.scope) { FeedPage(top.source.browse(top.folder).ifEmpty { top.source.expand(top.folder).orEmpty() }) } }
            ItemGrid(app, null, list, header = { PlayAllRow(app, list) })
        }
        else -> PlaylistList(app)
    }
}

@Composable
private fun BackRow(app: AppState, title: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { app.playlistStack = app.playlistStack.dropLast(1) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        actions()
    }
}

@Composable
private fun PlaylistList(app: AppState) {
    val playlists by app.graph.playlists.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(S.playlists, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { creating = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(S.newPlaylist) }
        }
        if (playlists.isEmpty()) Text(S.noPlaylists, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(playlists, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { app.playlistStack = listOf(Page.PlaylistPg(p.id)) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        Text(S.itemCount(p.items), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { app.playAll(p.items, 0) }, enabled = p.items.isNotEmpty()) { Icon(Icons.Default.PlayArrow, S.playAll) }
                }
            }
        }
    }
    if (creating) NameDialog(S.newPlaylist, "", onDismiss = { creating = false }) { name ->
        creating = false
        app.graph.playlists.create(name)
    }
}

@Composable
private fun PlaylistDetail(app: AppState, id: String) {
    val playlists by app.graph.playlists.playlists.collectAsState()
    val p = playlists.firstOrNull { it.id == id }
    if (p == null) {
        app.playlistStack = emptyList()
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackRow(app, p.name) {
            TextButton(onClick = { renaming = true }) { Text(S.renamePlaylist) }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, S.deletePlaylist) }
        }
        // Rebuilt (at once, nothing to load) when the playlist changes, so moves and removals show.
        val list = remember(p.items) { PagedList.fixed(app.scope, p.items) }
        ItemGrid(
            app, null, list,
            header = {
                if (p.items.isEmpty()) Text(S.playlistEmpty, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { app.playAll(p.items, 0) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(S.playAll) }
                    OutlinedButton(onClick = { app.playAll(p.items.shuffled(), 0) }) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(6.dp)); Text(S.shuffle) }
                    Spacer(Modifier.width(8.dp))
                    Text(S.desktopSelectHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            extraMenu = { _, index, close ->
                DropdownMenuItem(text = { Text(S.removeFromPlaylist) }, onClick = { close(); app.graph.playlists.removeAt(p.id, index) })
            },
            selectionActions = { _, indices, clear ->
                TextButton(onClick = { app.graph.playlists.removeAll(p.id, indices); clear() }) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(4.dp)); Text(S.removeFromPlaylist)
                }
            },
            onMove = { from, to -> app.graph.playlists.move(p.id, from, to) },
        )
    }
    if (renaming) NameDialog(S.renamePlaylist, p.name, onDismiss = { renaming = false }) { name ->
        renaming = false
        app.graph.playlists.rename(p.id, name)
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(S.deleteConfirm(p.name)) },
        text = { Text(S.deleteExplain) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; app.graph.playlists.delete(p.id); app.playlistStack = emptyList() }) { Text(S.delete) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(S.cancel) } },
    )
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(S.name) }) },
        confirmButton = { TextButton(onClick = { onDone(name.ifBlank { I18n.s.defaultPlaylistName }) }) { Text(S.ok) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

@Composable
fun AddToPlaylistDialog(app: AppState, items: List<VideoItem>, onDone: () -> Unit) {
    val playlists by app.graph.playlists.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(S.addToPlaylist) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp).width(360.dp)) {
                item {
                    Text(S.newPlaylist, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { creating = true }.padding(12.dp), color = MaterialTheme.colorScheme.primary)
                }
                items(playlists, key = { it.id }) { p ->
                    Text(p.name, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                        app.graph.playlists.addAll(p.id, items)
                        app.toast("${p.name}: ${I18n.s.added}")
                        onDone()
                    }.padding(12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(S.cancel) } },
    )
    if (creating) NameDialog(S.newPlaylist, "", onDismiss = { creating = false }) { name ->
        app.graph.playlists.create(name, items)
        app.toast("$name: ${I18n.s.added}")
        onDone()
    }
}
