package app.pitstop.video.ui

import ui.feice.mochi.theme.MochiTheme
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.ListView
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import kotlinx.coroutines.CancellationException

/**
 * Opens folder rows in place: the folder's subfolders and tracks replace the list, with a back
 * row naming the folder. Tapping a track plays the folder's tracks from there.
 */
@Composable
fun FolderPage(
    graph: AppGraph,
    source: VideoSource,
    folder: VideoItem,
    onOpen: (VideoItem) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var reload by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf<VideoItem?>(null) }
    adding?.let { AddToPlaylistDialog(graph, it) { adding = null } }
    var view by rememberSaveable(folder.id, stateSaver = ListViewSaver) { mutableStateOf(ListView()) }
    val selection = rememberItemSelection(folder.id, view)
    var showSortFilter by remember { mutableStateOf(false) }
    if (showSortFilter) SortFilterDialog(
        null, emptyList(), emptyMap(), view, onApply = { _, v -> view = v }, onDismiss = { showSortFilter = false },
    )
    val result by produceState<Result<List<VideoItem>>?>(null, source, folder.id, reload) {
        value = null
        value = try {
            Result.success(source.browse(folder))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageTitle(folder.title, onBack) { SortFilterButton(active = !view.isDefault) { showSortFilter = true } }
        val r = result
        when {
            r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
            r.isFailure -> Column(Modifier.padding(24.dp)) {
                Text(r.exceptionOrNull()?.message ?: "", color = MochiTheme.colorScheme.error)
                Button(onClick = { reload++ }, Modifier.padding(top = 8.dp)) { Text(S.retry) }
            }
            else -> {
                val items = view.apply(r.getOrDefault(emptyList()), source::isFolder)
                val tracks = items.filterNot(source::isFolder)
                if (items.isEmpty()) Text(S.nothingHere, Modifier.padding(24.dp))
                else Column(Modifier.fillMaxSize()) {
                ItemSelectionHeader(graph, selection, items.mapIndexedNotNull { i, it -> if (source.isFolder(it)) null else "$i:${it.id}" to it })
                LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomRoom()) {
                    if (tracks.isNotEmpty() && !selection.active) item(key = "actions") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { graph.hub.playQueue(tracks) }) {
                                Icon(painterResource(R.drawable.ic_play), null); Text(S.playAll)
                            }
                            OutlinedButton(onClick = { graph.hub.playShuffled(tracks) }, enabled = tracks.size > 1) {
                                Icon(painterResource(R.drawable.ic_shuffle), null); Text(S.shuffle)
                            }
                            // The whole folder (account playlist / favourites) into a playlist of this app.
                            OutlinedButton(onClick = { adding = folder }) {
                                Icon(painterResource(R.drawable.ic_playlist_add), S.saveToPlaylistHint)
                                Text(S.saveToPlaylist)
                            }
                        }
                    }
                    itemsIndexed(items, key = { i, it -> "$i:${it.id}" }) { i, item ->
                        val key = "$i:${item.id}"
                        val isFolder = source.isFolder(item)
                        VideoRow(
                            graph, item,
                            onClick = {
                                if (isFolder) { if (!selection.active) onOpen(item) }
                                else selection.click(key) { graph.hub.playQueue(tracks, tracks.indexOf(item)) }
                            },
                            // A subfolder's long-press still opens its menu (save it, queue its songs).
                            onLongClick = { if (isFolder) { if (!selection.active) adding = item } else selection.longPress(key) },
                            selected = if (selection.active && !isFolder) selection.isSelected(key) else null,
                        ) {
                            if (!isFolder && !selection.active) IconButton(onClick = { adding = item }) {
                                AppIcon(R.drawable.ic_more, S.addToPlaylist, tint = MochiTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
