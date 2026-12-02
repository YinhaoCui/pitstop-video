package app.pitstop.video.desktop

import app.pitstop.video.core.blockedVideo
import app.pitstop.video.core.Selection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.pointer.isCtrlPressed as ctrlHeld
import androidx.compose.ui.input.pointer.isShiftPressed as shiftHeld
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Schedule
import app.pitstop.video.core.LaterLists
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.Category
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceLinks
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.blockTarget
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.SAVED_CREATORS_FEED
import app.pitstop.video.core.Creator
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.I18n
import app.pitstop.video.core.Settings
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.asFeed
import app.pitstop.video.core.feedsWith
import app.pitstop.video.core.formatDuration

/** One tab (Video, Music, Live): platform chips, feed chips, search, and the open page. */
@Composable
fun TabScreen(app: AppState, tab: Tab) {
    // Re-read the platform list when the user hides / reorders platforms in Settings.
    val hidden by Settings.hiddenSources.collectAsState()
    val order by Settings.sourceOrder.collectAsState()
    val sources = remember(tab, hidden, order) { app.sourcesOf(tab) }
    val source = app.sourceOf(tab) ?: return
    val stack = app.stack(tab)
    val page = stack.last()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sources.forEach { s ->
                    FilterChip(
                        selected = s.id == source.id,
                        onClick = { app.selectSource(tab, s) },
                        label = { Text(desktopSourceName(s.id)) },
                    )
                }
            }
        }
        FeedChips(app, tab, source, page)
        SourceHeader(app, tab, source)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (stack.size > 1) {
            Row(Modifier.padding(start = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { app.back(tab) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                Text(pageTitle(page), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PageContent(app, tab, page)
    }
}

@Composable
private fun pageTitle(page: Page): String = when (page) {
    is Page.FeedPg -> page.feed.title
    is Page.SearchPg -> S.searchFor(page.query)
    is Page.CreatorPg -> page.name
    is Page.FolderPg -> page.folder.title
    is Page.CreatorsPg -> S.savedCreators
    is Page.PlaylistPg -> S.playlists
}

@Composable
private fun FeedChips(app: AppState, tab: Tab, source: VideoSource, page: Page) {
    val followed by app.graph.creators.creators.collectAsState()
    val feeds = remember(source.id, followed) { source.feedsWith(app.graph.creators) }
    var showCategories by remember(source.id) { mutableStateOf(false) }
    val root = app.stack(tab).first()
    val currentKey = when (root) {
        is Page.FeedPg -> root.feed.key
        is Page.CreatorsPg -> SAVED_CREATORS_FEED
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AssistChip(onClick = { showCategories = true }, label = { Text(S.categories) }, leadingIcon = { Icon(Icons.Default.Category, null, Modifier.size(18.dp)) })
        feeds.forEach { f ->
            FilterChip(selected = f.key == currentKey, onClick = { app.openFeedKey(tab, source, f.key) }, label = { Text(f.title) })
        }
    }
    if (showCategories) CategoriesDialog(source, onDismiss = { showCategories = false }) { c ->
        showCategories = false
        app.open(tab, Page.FeedPg(source, c.asFeed()))
    }
}

@Composable
private fun CategoriesDialog(source: VideoSource, onDismiss: () -> Unit, onPick: (Category) -> Unit) {
    val cats by produceState<List<Category>?>(null, source.id) { value = runCatching { source.categories() }.getOrDefault(emptyList()) }
    var filter by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(S.close) } },
        title = { Text(S.allCategories) },
        text = {
            Column(Modifier.width(520.dp).heightIn(max = 520.dp)) {
                OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(S.filterCategories) })
                Spacer(Modifier.height(8.dp))
                val list = cats
                when {
                    list == null -> CircularProgressIndicator(Modifier.padding(24.dp))
                    list.isEmpty() -> Text(S.noCategories, Modifier.padding(16.dp))
                    else -> {
                        val shown = list.filter { filter.isBlank() || it.title.contains(filter, true) || it.group?.contains(filter, true) == true }
                        LazyColumn {
                            shown.groupBy { it.group }.forEach { (group, items) ->
                                if (group != null) item(key = "g:$group") {
                                    Text(group, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                items(items, key = { "c:${it.group}:${it.key}" }) { c ->
                                    Text(c.title, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(c) }.padding(10.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun PageContent(app: AppState, tab: Tab, page: Page) {
    when (page) {
        is Page.CreatorsPg -> CreatorsList(app, tab, page.source)
        else -> {
            val list = app.listFor(page)
            val header: (@Composable () -> Unit)? = when (page) {
                is Page.CreatorPg -> { { CreatorHeader(app, page) } }
                is Page.FolderPg -> { { PlayAllRow(app, list) } }
                else -> null
            }
            // Folders are the user's own or a platform playlist: they keep everything; other pages hide blocked creators.
            ItemGrid(app, tab, list, header, hideBlocked = page !is Page.FolderPg)
        }
    }
}

@Composable
private fun CreatorHeader(app: AppState, page: Page.CreatorPg) {
    val followed by app.graph.creators.creators.collectAsState()
    val creator = Creator(page.source.id, page.authorId, page.name)
    val isFollowed = followed.any { it.source == creator.source && it.id == creator.id }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(page.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(16.dp))
        if (isFollowed) OutlinedButton(onClick = { app.toggleFollow(creator) }) { Text(S.savedCreator) }
        else Button(onClick = { app.toggleFollow(creator) }) { Text(S.saveCreator) }
        Spacer(Modifier.width(8.dp))
        val blocked by Blocklist.creators.collectAsState()
        if (blocked.any { BlockMatcher.same(it, creator) }) OutlinedButton(onClick = { app.unblock(creator) }) { Text(S.unblock) }
        else TextButton(onClick = { app.block(creator) }) { Icon(Icons.Default.Block, null); Spacer(Modifier.width(6.dp)); Text(S.blockCreator) }
    }
}

@Composable
fun PlayAllRow(app: AppState, list: PagedList) {
    val state by list.state.collectAsState()
    if (state.items.isEmpty()) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { app.playAll(state.items, 0) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(S.playAll) }
        OutlinedButton(onClick = { app.playAll(state.items.shuffled(), 0) }) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(6.dp)); Text(S.shuffle) }
    }
}

@Composable
private fun CreatorsList(app: AppState, tab: Tab, source: VideoSource) {
    val all by app.graph.creators.creators.collectAsState()
    val mine = all.filter { it.source == source.id }
    if (mine.isEmpty()) {
        Text(S.noSavedCreators, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        items(mine, key = { it.id }) { c ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { app.push(tab, Page.CreatorPg(source, c.id, c.name)) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { app.toggleFollow(c) }) { Text(S.unfollow) }
            }
        }
    }
}

/**
 * The endless grid of a page; [header] spans the full width above the items.
 *
 * Ctrl-click / Shift-click selects cards (then a plain click adds or removes one); the bar at the
 * bottom acts on the selection, and [selectionActions] adds this list's own (Remove). With [onMove]
 * (playlists, Watch later) cards can be dragged into a new order.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ItemGrid(
    app: AppState,
    tab: Tab?,
    list: PagedList,
    header: (@Composable () -> Unit)? = null,
    extraMenu: (@Composable (VideoItem, Int, () -> Unit) -> Unit)? = null,
    selectionActions: (@Composable (List<VideoItem>, Set<Int>, () -> Unit) -> Unit)? = null,
    onMove: ((Int, Int) -> Unit)? = null,
    /** Leave out blocked creators (feeds, searches, creator pages; not the user's own lists). */
    hideBlocked: Boolean = false,
) {
    val state by list.state.collectAsState()
    val grid = rememberLazyGridState()
    LaunchedEffect(list) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index to grid.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && last >= total - 6) list.loadMore() }
    }
    val blocked by Blocklist.creators.collectAsState()
    val items = remember(state.items, blocked, hideBlocked) {
        if (!hideBlocked) state.items else state.items.filterNot { app.graph.source(it.source).isBlocked(it) }
    }
    val keys = items.map(::itemKey)
    // Selection by key, so it survives the list being reordered or reloaded.
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var anchor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(keys) { selected = Selection.retain(selected, keys) }
    val clear = { selected = emptySet(); anchor = null }
    val window = LocalWindowInfo.current
    fun click(i: Int, item: VideoItem) {
        val mods = window.keyboardModifiers
        val key = keys[i]
        val selectable = app.isPlayable(item)
        val anchorAt = anchor?.let(keys::indexOf) ?: -1
        when {
            selectable && mods.shiftHeld && anchorAt >= 0 -> {
                val range = minOf(anchorAt, i)..maxOf(anchorAt, i)
                selected = selected + range.filter { app.isPlayable(items[it]) }.map { keys[it] }
            }
            selectable && (mods.ctrlHeld || mods.shiftHeld || selected.isNotEmpty()) -> {
                selected = Selection.toggle(selected, key)
                anchor = key
            }
            else -> app.activate(tab, item, items)
        }
    }
    // Esc clears the selection, Ctrl+A selects every loaded card (while selecting).
    DisposableEffect(keys) {
        val handler: (KeyEvent) -> Boolean = handler@{ e ->
            if (selected.isEmpty() || e.type != KeyEventType.KeyDown) return@handler false
            when {
                e.key == Key.Escape -> { clear(); true }
                e.key == Key.A && e.isCtrlPressed -> {
                    selected = items.filter(app::isPlayable).map(::itemKey).toSet(); true
                }
                else -> false
            }
        }
        app.keyHandler = handler
        onDispose { if (app.keyHandler === handler) app.keyHandler = null }
    }

    val square = items.isNotEmpty() && items.count { it.source.music } > items.size / 2
    val reorder = rememberGridReorder(grid)
    val headerCount = if (header != null) 1 else 0
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (square) 170.dp else 230.dp),
            state = grid,
            modifier = Modifier.fillMaxSize().let { m ->
                if (onMove != null) m.dragReorder(reorder, items.size, headerCount, onMove) else m
            },
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (selected.isEmpty()) 16.dp else 88.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
            itemsIndexed(items, key = { _, it -> itemKey(it) }) { i, item ->
                val m = when {
                    onMove == null -> Modifier
                    reorder.dragging == i -> Modifier.reorderItem(reorder, i)
                    else -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                }
                Box(m) {
                    ItemCard(
                        app, tab, item, square,
                        offline = item.id in state.offline,
                        selected = itemKey(item) in selected,
                        onClick = { click(i, item) },
                        extraMenu = extraMenu?.let { menu -> { close -> menu(item, i, close) } },
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    when {
                        state.loading -> CircularProgressIndicator()
                        state.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(state.error!!, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = list::retry) { Text(S.retry) }
                        }
                        items.isEmpty() -> Text(S.nothingHere, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (selected.isNotEmpty()) {
            val indices = keys.indices.filter { keys[it] in selected }.toSet()
            SelectionBar(app, Selection.picked(items, indices), indices, clear, Modifier.align(Alignment.BottomCenter), selectionActions)
        }
    }
}

fun itemKey(item: VideoItem) = "${item.source}:${item.id}:${item.part}"

/** What a selection can do: play it, queue it, Watch later, a playlist, plus the list's own actions. */
@Composable
private fun SelectionBar(
    app: AppState,
    picked: List<VideoItem>,
    indices: Set<Int>,
    clear: () -> Unit,
    modifier: Modifier,
    extra: (@Composable (List<VideoItem>, Set<Int>, () -> Unit) -> Unit)?,
) {
    var playlists by remember { mutableStateOf(false) }
    Surface(
        modifier.padding(16.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = clear) { Icon(Icons.Default.Close, S.clearSelection) }
            Text(S.selectedCount(picked.size), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { app.playAll(picked, 0); clear() }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text(S.playSelected) }
            TextButton(onClick = { app.playAll(picked.shuffled(), 0); clear() }, enabled = picked.size > 1) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(4.dp)); Text(S.shuffle) }
            TextButton(onClick = {
                picked.asReversed().forEach(app.player::playNext)
                app.toast(I18n.s.addedToQueue(picked.size)); clear()
            }) { Text(S.playNext) }
            TextButton(onClick = { app.player.addToQueue(picked); app.toast(I18n.s.addedToQueue(picked.size)); clear() }) { Text(S.addToQueue) }
            TextButton(onClick = {
                app.graph.later.add(picked)
                app.toast(I18n.s.addedToLater(I18n.s.laterAction(picked, inList = false)))
                clear()
            }) { Icon(Icons.Default.Schedule, null); Spacer(Modifier.width(4.dp)); Text(S.laterAction(picked, false)) }
            TextButton(onClick = { playlists = true }) { Text(S.addToPlaylist) }
            extra?.invoke(picked, indices, clear)
        }
    }
    if (playlists) AddToPlaylistDialog(app, picked) { playlists = false; clear() }
}

@Composable
private fun ItemCard(
    app: AppState,
    tab: Tab?,
    item: VideoItem,
    square: Boolean,
    offline: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    extraMenu: (@Composable (() -> Unit) -> Unit)?,
) {
    val thumb = rememberThumb(app.thumbs, item.thumbnailUrl)
    var menu by remember { mutableStateOf(false) }
    val source = app.graph.source(item.source)
    val ring = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier
    Column(
        Modifier.alpha(if (offline) 0.45f else 1f).clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .clickable(onClick = onClick).padding(bottom = 6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (square) 1f else 16f / 9f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).then(ring)) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (selected) Icon(
                Icons.Default.CheckCircle, null,
                Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                tint = MaterialTheme.colorScheme.primary,
            )
            val badge = if (offline) S.notLive else formatDuration(item.durationSec)
            if (badge.isNotEmpty()) Surface(
                Modifier.align(Alignment.BottomEnd).padding(6.dp),
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f),
            ) { Text(badge, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.surface, style = MaterialTheme.typography.labelSmall) }
        }
        Row(Modifier.padding(start = 4.dp, top = 6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(item.title + (item.part?.let { " · P$it" } ?: ""), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                item.author?.let { a ->
                    val linked = source.supportsCreators && item.authorId != null
                    Text(
                        a, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (linked) Modifier.clickable { app.openCreator(tab, item) } else Modifier,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, S.queueOptions, Modifier.size(18.dp)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    ItemMenu(app, tab, item) { menu = false }
                    extraMenu?.invoke { menu = false }
                }
            }
        }
    }
}

/** Play next / queue / playlist / creator actions, the same as the phone's item menu. */
@Composable
fun ItemMenu(app: AppState, tab: Tab?, item: VideoItem, close: () -> Unit) {
    val source = app.graph.source(item.source)
    val playable = app.isPlayable(item)
    var playlists by remember { mutableStateOf(false) }
    if (playable) {
        DropdownMenuItem(text = { Text(S.playNow) }, onClick = { close(); app.playAll(listOf(item), 0) })
        DropdownMenuItem(text = { Text(S.playNext) }, onClick = { close(); app.player.playNext(item); app.toast(S_addedToQueue()) })
        DropdownMenuItem(text = { Text(S.addToQueue) }, onClick = { close(); app.player.addToQueue(listOf(item)); app.toast(S_addedToQueue()) })
        val later by app.graph.later.items.collectAsState()
        val inLater = LaterLists.contains(later.of(LaterLists.idFor(item)), item)
        DropdownMenuItem(
            text = { Text(S.laterAction(listOf(item), inLater)) },
            leadingIcon = { Icon(Icons.Default.Schedule, null) },
            onClick = {
                close()
                val name = I18n.s.laterAction(listOf(item), inList = false)
                app.toast(if (app.graph.later.toggle(item)) I18n.s.addedToLater(name) else I18n.s.removedFromLater(name))
            },
        )
        DropdownMenuItem(text = { Text(S.addToPlaylist) }, onClick = { playlists = true })
    }
    if (source.supportsCreators && item.authorId != null) {
        DropdownMenuItem(text = { Text(item.author ?: S.savedCreators) }, onClick = { close(); app.openCreator(tab, item) })
    }
    app.creatorOf(item)?.let { c ->
        val followed by app.graph.creators.creators.collectAsState()
        val isFollowed = followed.any { it.source == c.source && it.id == c.id }
        DropdownMenuItem(text = { Text(if (isFollowed) S.unfollow else S.follow) }, onClick = { close(); app.toggleFollow(c) })
    }
    if (SourceLinks.webUrl(item) != null) DropdownMenuItem(
        text = { Text(S.openIn(S.sourceName(item.source))) },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
        onClick = { close(); app.openInBrowser(item) },
    )
    if (blockedVideo(item) != null) {
        DropdownMenuItem(text = { Text(S.block) }, leadingIcon = { Icon(Icons.Default.Block, null) }, onClick = { close(); app.blocking = item })
    }
    if (playlists) AddToPlaylistDialog(app, listOf(item)) { playlists = false; close() }
}

private fun S_addedToQueue() = I18n.s.addedToQueue(1)
