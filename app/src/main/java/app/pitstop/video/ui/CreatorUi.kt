package app.pitstop.video.ui

import ui.feice.mochi.theme.MochiTheme
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.Creator
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.ListView
import app.pitstop.video.core.Picked
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoSource

/** One creator's latest videos, with Save (adds them as a quick feed chip, also on the car screen). */
/** The saved creators of one platform (the "Saved creators" chip); tapping one opens their videos. */
@Composable
fun SavedCreatorsList(graph: AppGraph, source: VideoSource, onOpen: (Creator) -> Unit) {
    val saved by graph.creators.creators.collectAsStateWithLifecycle()
    val mine = saved.filter { it.source == source.id }
    if (mine.isEmpty()) {
        Text(S.noSavedCreators, Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomRoom()) {
        itemsIndexed(mine, key = { _, c -> c.id }) { _, c ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_person), null, tint = MochiTheme.colorScheme.onSurfaceVariant)
                Text(
                    c.name, Modifier.weight(1f).padding(horizontal = 16.dp),
                    style = MochiTheme.textStyles.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Un-save without opening the creator.
                OutlinedButton(onClick = { graph.creators.toggle(c) }) { Text(S.savedCreator) }
            }
        }
    }
}

@Composable
fun CreatorPage(graph: AppGraph, source: VideoSource, id: String, name: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val saved by graph.creators.creators.collectAsStateWithLifecycle()
    val isSaved = saved.any { it.source == source.id && it.id == id }
    var picked by rememberSaveable(source.id, id, stateSaver = PickedSaver) { mutableStateOf<Picked>(emptyMap()) }
    var view by rememberSaveable(source.id, id, stateSaver = ListViewSaver) { mutableStateOf(ListView()) }
    var showSortFilter by remember { mutableStateOf(false) }
    if (showSortFilter) SortFilterDialog(
        S.sourceName(source.id), remember(source.id) { source.creatorOptions() }, picked, view,
        onApply = { p, v -> picked = p; view = v }, onDismiss = { showSortFilter = false },
    )
    Column(Modifier.fillMaxSize()) {
        PageTitle(name, onBack) {
            val blocked by Blocklist.creators.collectAsStateWithLifecycle()
            val me = Creator(source.id, id, name)
            var asking by remember { mutableStateOf(false) }
            if (asking) BlockDialog(graph, creator = me) { asking = false }
            SortFilterButton(active = picked.isNotEmpty() || !view.isDefault) { showSortFilter = true }
            // Block (拉黑) / unblock this creator.
            val isBlocked = blocked.any { BlockMatcher.same(it, me) }
            IconButton(onClick = { if (isBlocked) Blocklist.unblock(me) else asking = true }) {
                AppIcon(R.drawable.ic_block, if (isBlocked) S.unblock else S.blockCreator, tint = if (isBlocked) MochiTheme.colorScheme.error else MochiTheme.colorScheme.onSurfaceVariant)
            }
            val toggle = { graph.creators.toggle(me) }
            if (isSaved) OutlinedButton(onClick = toggle) { Text(S.savedCreator, maxLines = 1) } else Button(onClick = toggle) { Text(S.saveCreator, maxLines = 1) }
        }
        // Endless: older videos load as the end of the list comes into view.
        // The queue keeps loading pages after this screen changes, so it holds on to the options of now.
        val options = picked
        PagedVideoList(
            graph, source, loadKey = listOf(source.id, id, options),
            page = { cursor -> source.creatorPage(id, cursor, options) },
            onFolder = {}, onCreator = null, onAdd = null, view = view, inOrder = true, lead = true,
        )
    }
}
