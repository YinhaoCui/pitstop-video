package app.pitstop.video.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.LibrarySearch
import androidx.compose.foundation.layout.widthIn
import app.pitstop.video.core.followTarget
import androidx.compose.foundation.lazy.rememberLazyListState
import app.pitstop.video.core.S
import app.pitstop.video.core.I18n
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import app.pitstop.video.core.Selection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import app.pitstop.video.core.folderTracks
import androidx.compose.runtime.produceState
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
import app.pitstop.video.core.ListSort
import app.pitstop.video.core.ListView
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.PlaylistOps
import app.pitstop.video.core.VideoItem

@Composable
fun PlaylistsTab(graph: AppGraph) {
    val playlists by graph.playlists.playlists.collectAsStateWithLifecycle()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    // Multi-select of playlists (long-press one) for bulk delete.
    var selected by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    if (importing) ImportDialog(graph, onDismiss = { importing = false }, onSaved = { importing = false; openId = it })

    // Out here, so closing a playlist returns to the same place in the list.
    val listState = rememberLazyListState()
    val open = playlists.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { openId = null }
        PlaylistDetail(graph, open, onBack = { openId = null })
        return
    }

    val ids = playlists.map { it.id }
    val sel = selected?.let { Selection.retain(it.toSet(), ids) }
    BackHandler(enabled = sel != null) { selected = null }
    Column(Modifier.fillMaxSize()) {
        if (sel != null) SelectionBar(
            count = sel.size,
            allSelected = Selection.allSelected(sel, ids),
            onSelectAll = { selected = ids },
            onInvert = { selected = Selection.invert(sel, ids).toList() },
            onCancel = { selected = null },
        ) {
            IconButton(onClick = { confirmDelete = true }, enabled = sel.isNotEmpty()) {
                Icon(painterResource(R.drawable.ic_delete), S.delete)
            }
        } else Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(S.playlists, style = MochiTheme.textStyles.headlineSmall, fontWeight = FontWeight.Bold)
                Text(S.playlistCount(playlists.size), style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { creating = true }) { Text(S.newPlaylist) }
            // Import from other platforms / files.
            IconButton(onClick = { importing = true }) { AppIcon(R.drawable.ic_download, S.importPlaylist, tint = MochiTheme.colorScheme.onSurfaceVariant) }
            // Export playlists or a full backup as a Pitstop file (without playlists too: the backup holds more).
            ExportMenu(graph, null, S.exportAll)
        }
        // Search every playlist and Watch later / Listen later; results replace the list of playlists.
        if (sel == null) Field(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), placeholder = S.searchMyLists, icon = R.drawable.ic_search,
        )
        if (sel == null && query.isNotBlank()) {
            BackHandler { query = "" }
            LibraryResults(graph, playlists, query)
            return@Column
        }
        if (playlists.isEmpty()) {
            Empty(S.noPlaylists, R.drawable.ic_playlist_play)
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = bottomRoom()) {
            items(playlists, key = { it.id }) { p ->
                val toggle = { sel?.let { selected = Selection.toggle(it, p.id).toList() }; Unit }
                Row(
                    Modifier.fillMaxWidth().combinedClickable(
                        onClick = { if (sel != null) toggle() else { openId = p.id } },
                        onLongClick = { if (sel != null) toggle() else selected = listOf(p.id) },
                    ).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (sel != null) MochiCheckbox(checked = p.id in sel, onCheckedChange = { toggle() })
                    else PlaylistCover(graph, p, 60.dp)
                    Spacer(Modifier.size(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MochiTheme.textStyles.titleMedium)
                        Text(S.itemCount(p.items), style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
                    }
                    if (sel == null) IconButton(onClick = { graph.hub.playQueue(p.items) }, enabled = p.items.isNotEmpty()) {
                        Icon(painterResource(R.drawable.ic_play), S.playAll, tint = MochiTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (confirmDelete && sel != null) AskDialog(S.deletePlaylistsConfirm(sel.size), S.delete, { confirmDelete = false }, text = S.deleteExplain, destructive = true) {
        graph.playlists.deleteAll(sel); selected = null
    }
    if (creating) InputDialog(S.newPlaylist, "", S.ok, { creating = false }) { openId = graph.playlists.create(it).id }
}

/** Songs, videos and live rooms in any playlist or Watch later / Listen later that match [query]. */
@Composable
private fun LibraryResults(graph: AppGraph, playlists: List<Playlist>, query: String) {
    val later by graph.later.items.collectAsStateWithLifecycle()
    val watchName = S.watchLaterList
    val listenName = S.listenLaterList
    val hits = remember(playlists, later, query, watchName, listenName) {
        val lists = listOf(watchName to later.watch, listenName to later.listen) + playlists.map { it.name to it.items }
        LibrarySearch.search(lists, query)
    }
    val items = hits.map { it.item }
    Text(
        if (hits.isEmpty()) S.libraryNoHits else S.libraryHitCount(hits.size),
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant,
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomRoom()) {
        itemsIndexed(hits, key = { _, h -> "${h.item.source}:${h.item.id}" }) { pos, hit ->
            VideoRow(graph, hit.item, onClick = { graph.hub.playQueue(items, pos) }) {
                Column(horizontalAlignment = Alignment.End) {
                    PlatformBadge(S.sourceName(hit.item.source))
                    Text(
                        hit.lists.joinToString(" · "), Modifier.padding(top = 2.dp).widthIn(max = 120.dp),
                        style = MochiTheme.textStyles.labelSmall, color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetail(graph: AppGraph, p: Playlist, onBack: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var view by rememberSaveable(p.id, stateSaver = ListViewSaver) { mutableStateOf(ListView()) }
    // Multi-select by place in the playlist; any change to the playlist ends it, so a place never
    // points at a different item than the one that was ticked.
    val selection = rememberItemSelection(p.id, p.items)
    var confirmRemove by remember { mutableStateOf(false) }
    val removed = remember(p.id) { RemovedRows() }
    var showSortFilter by remember { mutableStateOf(false) }
    if (showSortFilter) SortFilterDialog(
        null, emptyList(), emptyMap(), view, platforms = p.items.map { it.source }.distinct(),
        onApply = { _, v -> view = v }, onDismiss = { showSortFilter = false },
    )
    // Shown items with their place in the playlist (move / remove act on that place).
    val shown = remember(p.items, view) {
        val buckets = HashMap<VideoItem, ArrayDeque<Int>>(p.items.size)
        p.items.forEachIndexed { i, item -> buckets.getOrPut(item) { ArrayDeque() }.addLast(i) }
        view.apply(p.items).mapNotNull { item ->
            buckets[item]?.removeFirstOrNull()?.let { idx -> IndexedValue(idx, item) }
        }
    }
    val shownItems = shown.map { it.value }
    val selecting = selection.active
    val pickedPlaces = selection.keys.orEmpty().mapNotNullTo(HashSet()) { it.toIntOrNull() }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            // Play / Play next / Add to queue / Add to playlist (keeps the selection, so "copy, then
            // remove" moves items), plus Remove from this playlist.
            ItemSelectionHeader(graph, selection, shown.map { "${it.index}" to it.value }) { picked ->
                OutlinedButton(onClick = { confirmRemove = true }, enabled = picked.isNotEmpty()) {
                    Icon(painterResource(R.drawable.ic_delete), null); Text(S.remove)
                }
            }
        } else {
            PageTitle("", onBack) {
                SortFilterButton(active = !view.isDefault) { showSortFilter = true }
                ExportMenu(graph, p, S.exportPlaylist)
                IconButton(onClick = { confirmDelete = true }) { AppIcon(R.drawable.ic_delete, S.deletePlaylist, tint = MochiTheme.colorScheme.onSurfaceVariant) }
            }
            // The playlist itself: its cover and name, and the button that plays it.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(graph, p, 112.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        p.name, Modifier.clickable { renaming = true }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MochiTheme.textStyles.headlineSmall, fontWeight = FontWeight.Bold,
                    )
                    Text(S.itemCount(p.items), style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { graph.hub.playQueue(shownItems) }, enabled = shownItems.isNotEmpty()) {
                            Icon(painterResource(R.drawable.ic_play), null); Text(S.playAll, maxLines = 1)
                        }
                        OutlinedButton(onClick = { graph.hub.playShuffled(shownItems) }, enabled = shownItems.size > 1) { Icon(painterResource(R.drawable.ic_shuffle), S.shuffle) }
                    }
                }
            }
            // Sorted but nothing filtered out: the new order can be kept.
            if (view.sort != ListSort.DEFAULT && shownItems.size == p.items.size) TextButton(
                onClick = { graph.playlists.reorder(p.id, shownItems); view = view.copy(sort = ListSort.DEFAULT) }, Modifier.padding(horizontal = 12.dp),
            ) { Text(S.keepThisOrder) }
        }
        Spacer(Modifier.height(8.dp))
        if (p.items.isEmpty()) Empty(S.playlistEmpty, R.drawable.ic_playlist_play)
        val listState = rememberLazyListState()
        val reorder = rememberReorderState(listState)
        // Dragging works in the playlist's own order only (no sort / filter), so rows map 1:1 to places.
        reorder.bind(first = 0, count = p.items.size) { from, to -> graph.playlists.move(p.id, from, to) }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = bottomRoom()) {
            if (shownItems.size < p.items.size) item(key = "hidden") {
                Text(
                    S.hiddenByFilters(p.items.size - shownItems.size), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(shown, key = { _, it -> "${it.index}:${it.value.source}:${it.value.id}" }) { pos, entry ->
                val i = entry.index
                val item = entry.value
                if (selecting) {
                    val toggle = { selection.toggle("$i") }
                    VideoRow(graph, item, onClick = toggle, onLongClick = toggle, selected = selection.isSelected("$i")) {
                        PlatformBadge(S.sourceName(item.source))
                    }
                    return@itemsIndexed
                }
                val remove = { graph.playlists.removeAt(p.id, i); removed.add(item.title) { graph.playlists.putBack(p.id, i, item) } }
                Box(if (view.isDefault) Modifier.reorderable(reorder, i, MochiTheme.colorScheme.surfaceContainerHigh) else Modifier) { SwipeAway(enabled = true, onRemove = remove) { VideoRow(
                    // Long-press starts multi-select; its bar has the item menu (Add to playlist) too.
                    graph, item, onClick = { graph.hub.playQueue(shownItems, pos) }, onLongClick = { selection.start("$i") },
                    modifier = Modifier.removeAction(S.removeFromPlaylist, onRemove = remove),
                    // Moving only makes sense in the playlist's own order.
                    leading = if (view.isDefault) { { DragHandle(reorder, i, p.items.size) } } else null,
                ) {
                    // Playlists mix platforms: show where each item comes from.
                    PlatformBadge(S.sourceName(item.source))
                } } }
            }
        }
    }
    UndoBar(removed.titles, removed::undo, removed::forget, Modifier.align(Alignment.BottomCenter))
    }
    if (confirmRemove) AskDialog(S.removeSelectedConfirm(pickedPlaces.size), S.remove, { confirmRemove = false }, destructive = true) {
        graph.playlists.removeAll(p.id, pickedPlaces); selection.clear()
    }
    if (renaming) InputDialog(S.renamePlaylist, p.name, S.ok, { renaming = false }) { graph.playlists.rename(p.id, it) }
    // Left once the window is gone, so it closes before its page does.
    var deleted by remember { mutableStateOf(false) }
    if (confirmDelete) AskDialog(S.deleteConfirm(p.name), S.delete, { confirmDelete = false; if (deleted) { graph.playlists.delete(p.id); onBack() } }, text = S.deleteExplain, destructive = true) { deleted = true }
}

/** The covers of a playlist's first items, or a note for an empty one. */
@Composable
private fun PlaylistCover(graph: AppGraph, p: Playlist, size: androidx.compose.ui.unit.Dp) {
    val first = p.items.firstOrNull()
    val art by produceState(first?.let(graph.thumbnails::cached), first) { value = first?.let { graph.thumbnails.load(it, 400) } }
    Box(Modifier.size(size).clip(if (size > 80.dp) MochiTheme.shapes.large else MochiTheme.shapes.medium).background(MochiTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: AppIcon(R.drawable.ic_playlist_play, null, tint = MochiTheme.colorScheme.onSurfaceVariant)
    }
}

/** What's queued (including the parts of a multi-part Bilibili video); tap one to jump to it. */
@Composable
fun QueueDialog(graph: AppGraph, onDismiss: () -> Unit) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    AppFixedSheet(if (s.queue.isEmpty()) S.queue else S.queueCount(s.index + 1, s.queue.size), onDismiss) { close ->
        if (s.queue.isEmpty()) {
            Text(S.nothingQueuedPhone, Modifier.padding(24.dp))
            return@AppFixedSheet
        }
        val listState = rememberLazyListState()
        val reorder = rememberReorderState(listState)
        reorder.bind(first = 1, count = s.queue.size, onMove = graph.hub::moveInQueue)
        // Keys are queue places: a queue change (parts expanding, a removal) ends the selection.
        val selection = rememberItemSelection(s.queue)
        ExploreAtEnd(graph, listState, s.endless)
        QueueSelectionHeader(graph, selection, s.queue)
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                item(key = "head") { if (!selection.active) QueueHeader() }
                itemsIndexed(s.queue, key = { i, it -> "$i:${it.id}:${it.part}" }) { i, item ->
                    QueueRow(graph, item, i, s.index, s.queue.size, reorder, onPlay = { graph.hub.jumpTo(i); close() }, selection = selection)
                }
                if (s.endless) item(key = "more") { MoreFooter(s.loadingMore) }
            }
            QueueUndoBar(graph, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * Pick a playlist for [item], or create a new one containing it. A folder row adds the songs
 * inside it (subfolders too), never the folder itself.
 */
@Composable
fun AddToPlaylistDialog(graph: AppGraph, item: VideoItem, onDismiss: () -> Unit) {
    val source = remember(item.source) { graph.source(item.source) }
    val isFolder = source.isFolder(item)
    // null while a folder's songs are still loading.
    val tracks by produceState<Result<List<VideoItem>>?>(if (isFolder) null else Result.success(listOf(item)), item) {
        if (isFolder) value = runCatching { source.folderTracks(item) }
    }
    val songs = tracks?.getOrNull().orEmpty()
    var downloading by remember { mutableStateOf(false) }
    if (downloading) {
        DownloadDialog(graph, item, onDismiss = onDismiss)
        return
    }

    ItemMenuDialog(
        graph, title = item.title, author = item.author,
        status = if (!isFolder) null else tracks.let { t ->
            when {
                t == null -> S.loading
                t.isFailure -> t.exceptionOrNull()?.message ?: S.nothingHere
                songs.isEmpty() -> S.nothingHere
                else -> S.inFolder(songs)
            } to (t?.isFailure == true)
        },
        songs = songs, newName = if (isFolder) item.title else "",
        onDownload = if (!isFolder && graph.downloads.canDownload(item)) ({ downloading = true }) else null,
        star = item.takeIf { !isFolder },
        onDismiss = onDismiss,
    )
}

/** The menu for several items at once (a multi-selection): queue them or add them to a playlist. */
@Composable
fun AddToPlaylistDialog(graph: AppGraph, items: List<VideoItem>, onDismiss: () -> Unit) {
    // One item keeps its full menu (download, folder songs).
    if (items.size == 1) AddToPlaylistDialog(graph, items[0], onDismiss)
    else ItemMenuDialog(graph, title = S.selectedCount(items.size), author = null, status = null, songs = items, newName = "", onDownload = null, onDismiss = onDismiss)
}

/** Shared body of the item menu: queue actions, optional download, then the playlists. */
@Composable
private fun ItemMenuDialog(
    graph: AppGraph,
    title: String,
    author: String?,
    /** A status line under the title and whether it is an error. */
    status: Pair<String, Boolean>?,
    songs: List<VideoItem>,
    newName: String,
    onDownload: (() -> Unit)?,
    /** A single item (not a folder): offer to follow its creator. */
    star: VideoItem? = null,
    onDismiss: () -> Unit,
) {
    val playlists by graph.playlists.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    val ready = songs.isNotEmpty()
    if (creating) {
        InputDialog(S.newPlaylist, newName, S.ok, onDismiss) { graph.playlists.create(it, songs) }
        return
    }
    val context = LocalContext.current
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    AppSheet(S.moreOptions, onDismiss) { close ->
        @Composable
        fun Act(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) = MochiListRow(
            label, onClick = onClick, enabled = enabled, colors = settingsColors(), leading = { AppIcon(icon, null, tint = MochiTheme.colorScheme.onSurfaceVariant) },
        )
        // What this is about, large; then what can be done with it, then the playlists.
        Row(verticalAlignment = Alignment.CenterVertically) {
            songs.firstOrNull()?.let { first ->
                val art by produceState(graph.thumbnails.cached(first), first) { value = graph.thumbnails.load(first) }
                Box(Modifier.size(72.dp).clip(MochiTheme.shapes.large).background(MochiTheme.colorScheme.surfaceContainerHighest)) {
                    art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge, fontWeight = FontWeight.Bold)
                author?.let { Hint(it) }
                status?.let { (text, isError) -> Hint(text, color = if (isError) MochiTheme.colorScheme.error else MochiTheme.colorScheme.primary) }
            }
        }
        SettingsSection {
            // Queue: a folder queues the songs inside it.
            Act(R.drawable.ic_skip_next, S.playNext, ready) { graph.hub.playNext(songs); toast(I18n.s.addedToQueue(songs.size)); close() }
            Act(R.drawable.ic_playlist_play, S.addToQueue, ready) { graph.hub.addToQueue(songs); toast(I18n.s.addedToQueue(songs.size)); close() }
            if (ready) {
                val later by graph.later.items.collectAsStateWithLifecycle()
                val inLater = songs.all { LaterLists.contains(later.of(LaterLists.idFor(it)), it) }
                val name = S.laterAction(songs, inList = false)
                Act(R.drawable.ic_schedule, S.laterAction(songs, inLater)) {
                    if (inLater) graph.later.remove(songs) else graph.later.add(songs)
                    toast(if (inLater) I18n.s.removedFromLater(name) else I18n.s.addedToLater(name))
                    close()
                }
            }
            // Follow the creator / streamer (this used to be Star).
            star?.let { item -> graph.source(item.source).followTarget(item) }?.let { target ->
                val creators by graph.creators.creators.collectAsStateWithLifecycle()
                val isFollowed = creators.any { it.source == target.source && it.id == target.id }
                Act(R.drawable.ic_person, "${if (isFollowed) S.unfollow else S.follow} · ${target.name}") {
                    graph.creators.toggle(target)
                    toast(if (isFollowed) I18n.s.unfollowedName(target.name) else I18n.s.followedName(target.name))
                    close()
                }
            }
            if (onDownload != null) Act(R.drawable.ic_download, S.download, onClick = onDownload)
        }
        SettingsSection(header = S.addToPlaylist) {
            Act(R.drawable.ic_playlist_add, S.newPlaylist, ready) { creating = true }
            playlists.forEach { p ->
                val already = ready && songs.all { PlaylistOps.contains(p, it) }
                MochiListRow(
                    p.name, onClick = { graph.playlists.addAll(p.id, songs); close() }, enabled = ready && !already,
                    value = if (already) S.added else "${p.items.size}", colors = settingsColors(),
                )
            }
        }
    }
}
