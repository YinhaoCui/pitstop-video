package app.pitstop.video.ui

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.ColumnScope
import app.pitstop.video.core.VideoItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.S
import app.pitstop.video.core.Creator

/**
 * Narrow phones: a slim bar pinned under the library while something plays. Tapping it opens the
 * full player screen; the buttons control playback without leaving the library.
 */
@Composable
fun MiniPlayer(graph: AppGraph, onOpen: () -> Unit) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val item = s.current ?: return
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .swipeMiniPlayer(onOpen, if (s.soloLive) null else graph.hub::skipInList)
            .clickable(onClick = onOpen),
    ) {
        if (s.loading || s.buffering) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(painterResource(if (s.isMusic) R.drawable.ic_music else R.drawable.ic_video), null)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val sub = s.error ?: item.author.orEmpty()
                if (sub.isNotEmpty()) Text(
                    sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = graph.hub::togglePause) {
                Icon(painterResource(if (s.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), S.playPause)
            }
            // A stream playing on its own has nothing next.
            if (!s.soloLive) IconButton(onClick = { graph.hub.skipInList(1) }) { Icon(painterResource(R.drawable.ic_skip_next), S.next) }
        }
    }
}

/**
 * Narrow phones: the player on its own screen, closed with the arrow, Back or a pull down on the picture, cover or title bar ([drag]). Below the controls the
 * queue (jump to any queued track) with the saved playlists above it; a song also gets its lyrics (Settings.phoneLyrics).
 */
@Composable
internal fun PlayerScreen(graph: AppGraph, songTab: MutableIntState, liveTab: MutableIntState, onClose: () -> Unit, onFullscreen: () -> Unit, drag: PageDrag) {
    BackHandler(onBack = onClose)
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val playlists by graph.playlists.playlists.collectAsStateWithLifecycle()
    var tab by songTab
    // Keys are queue places: a queue change (parts expanding, a removal) ends the selection.
    val queueSelection = rememberItemSelection(tab, s.queue)
    // The selection bar is a list row that can scroll away; Back still ends the selection, not the player.
    BackHandler(enabled = queueSelection.active) { queueSelection.clear() }
    // The uploader's page, opened from the player (their name, or ⋮ → Creator's page), over this page.
    var creatorOpen by remember { mutableStateOf<Creator?>(null) }
    // Something else starts playing (picked on that page): back to the player.
    androidx.compose.runtime.LaunchedEffect(s.current?.id) { creatorOpen = null }
    creatorOpen?.let { c ->
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            CreatorPage(graph, graph.source(c.source), c.id, c.name, onBack = { creatorOpen = null })
        }
        return
    }
    val videoHere = !s.shownElsewhere() && !s.isMusic
    if (videoHere) LightStatusIcons()
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    val padding = if (videoHere) Modifier.windowInsetsPadding(sides) else Modifier.safeDrawingPadding()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().then(padding)) {
        // A video starts at the very top of the screen, edge to edge below a black status bar, and stays there
        // while the rest scrolls.
        if (videoHere) Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) { PhonePlayer(
            graph, Modifier.fillMaxWidth().aspectRatio(app.pitstop.video.player.VideoFit.inline(s.videoAspect)), showControls = true,
            onFullscreen = onFullscreen, compact = !LocalCarInstance.current, queueButtons = true, onBack = onClose, page = drag,
            topEnd = { onBusy ->
                s.liveOptions?.let { LiveOptionChips(graph, it, onPicture = true) }
                PlayerMenuButton(graph, s, queue = false, onBusy = onBusy, light = true)
            },
        ) }
        else Row(Modifier.fillMaxWidth().songGestures(null, drag).padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_arrow_down), S.back) }
            Text(S.nowPlaying, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            // The player's ⋮ menu, outside the picture (songs and the car keep theirs in the button row).
            // A live room's own quality / line menu, beside the title (like the platform's app).
            s.liveOptions?.let { LiveOptionChips(graph, it) }
        }
        val live = s.current?.takeIf { s.soloLive }
        if (live != null) {
            val liveNow by rememberFollowedLive(graph, live)
            LiveBelowPlayer(graph, live, liveNow, liveTab, onFullscreen, videoHere) { creatorOpen = it }
            return@Column
        }
        // Songs: a Lyrics | Queue switch. Videos: the queue alone. Either way the saved playlists sit
        // above the queue as one row of chips (an endless queue never reaches its end, so not after it).
        // Lyrics turned off for the phone: songs get the queue alone, like videos.
        val lyricsStyle by app.pitstop.video.core.Settings.phoneLyrics.collectAsStateWithLifecycle()
        val music = s.isMusic && lyricsStyle != app.pitstop.video.core.LyricsStyle.OFF
        val showQueue = !music || tab == 1
        val listState = rememberLazyListState()
        val reorder = rememberReorderState(listState)
        // List rows before the first queued item: player, (songs: the switch), playlist chips, queue header.
        reorder.bind(first = if (music) 4 else 3, count = s.queue.size, onMove = graph.hub::moveInQueue)
        if (showQueue) ExploreAtEnd(graph, listState, s.endless)
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "player") {
                if (videoHere) VideoBelow(graph, s) { creatorOpen = it }
                else NowPlayingCard(
                    graph, onFullscreen = onFullscreen, queueBelow = true, onCreator = { creatorOpen = it }, menuInHeader = true,
                    onCover = Modifier.songGestures(graph.hub::skip, drag) { !listState.canScrollBackward },
                )
            }
            if (music) item(key = "tabs") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    listOf(S.lyrics, S.queueCount(s.index + 1, s.queue.size)).forEachIndexed { i, label ->
                        SegmentedButton(
                            selected = tab == i, onClick = { tab = i },
                            shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        ) { Text(label, maxLines = 1) }
                    }
                }
            }
            if (!showQueue) {
                item(key = "lyrics") { PhoneLyrics(graph, s, lyricsStyle) }
                return@LazyColumn
            }
            item(key = "playlists") { PlaylistChips(playlists) { p -> graph.hub.playQueue(p.items) } }
            item(key = "qhead") {
                if (queueSelection.active) QueueSelectionHeader(graph, queueSelection, s.queue)
                else Spacer(Modifier.height(4.dp))
            }
            itemsIndexed(s.queue, key = { i, it -> "q$i:${it.id}:${it.part}" }) { i, item ->
                QueueRow(graph, item, i, s.index, s.queue.size, reorder, onPlay = { graph.hub.jumpTo(i) }, selection = queueSelection)
            }
            if (s.endless) item(key = "more") { MoreFooter(s.loadingMore) }
        }
    }
    QueueUndoBar(graph, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(sides))
    }
}

/** What the player page says about the video, under its picture. */
@Composable
private fun VideoBelow(graph: AppGraph, s: app.pitstop.video.player.HubState, onCreator: (Creator) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
        VideoInfo(graph, s, onCreator)
        PlayerExtrasRow(graph, s)
    }
}

/** White status bar icons while this is shown: the bar is black above the video. */
@Composable
private fun LightStatusIcons() {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    androidx.compose.runtime.DisposableEffect(activity) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

/**
 * A stream playing on its own: the player, then the room's chat (弹幕) filling the rest of the screen,
 * or the followed streamers who are live now.
 */
@Composable
private fun ColumnScope.LiveBelowPlayer(
    graph: AppGraph, live: VideoItem, liveNow: List<VideoItem>, liveTab: MutableIntState, onFullscreen: () -> Unit,
    /** The stream's picture is already above, at the top of the page. */
    videoAbove: Boolean, onCreator: (Creator) -> Unit,
) {
    var tab by liveTab
    var settings by rememberSaveable { mutableStateOf(false) }
    if (settings) ChatSettingsDialog(onDismiss = { settings = false })
    // The page header already shows the room's quality / line menu and the ⋮ menu: not a second row here.
    if (videoAbove) VideoBelow(graph, graph.hub.state.collectAsStateWithLifecycle().value, onCreator)
    else NowPlayingCard(graph, onFullscreen = onFullscreen, menuInHeader = true)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            listOf(S.liveChat, S.liveFollowingTab).forEachIndexed { i, label ->
                SegmentedButton(
                    selected = tab == i, onClick = { tab = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                ) { Text(label, maxLines = 1) }
            }
        }
        // Chat settings: text size and blocked words.
        IconButton(onClick = { settings = true }) { Icon(painterResource(R.drawable.ic_settings), S.chatSettings) }
    }
    if (tab == 0) LiveChatPanel(graph, live, Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
    else LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        if (liveNow.isEmpty()) item { Text(S.noneLiveNow, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(liveNow, key = { "live:${it.source}:${it.id}" }) { item ->
            VideoRow(graph, item, onClick = { graph.hub.playQueue(listOf(item)) })
        }
    }
}

/**
 * A recommendation queue never ends ([enabled] = [app.pitstop.video.player.HubState.endless]): near the
 * bottom of [listState] the next batch is fetched, again each time the list grows while still there.
 */
@Composable
internal fun ExploreAtEnd(graph: AppGraph, listState: androidx.compose.foundation.lazy.LazyListState, enabled: Boolean) {
    if (!enabled) return
    androidx.compose.runtime.LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (info.totalItemsCount > 0 && last >= info.totalItemsCount - 4) info.totalItemsCount else -1
        }.collect { total -> if (total >= 0) graph.hub.exploreMore() }
    }
}

/** The end of a recommendation queue: a spinner while the next batch loads. */
@Composable
internal fun MoreFooter(loading: Boolean) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        if (loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp))
        else Spacer(Modifier.size(28.dp))
    }
}

/**
 * Narrow phones, "floating window" style: a small card over the library (the video itself, or
 * the cover for songs) that can be dragged anywhere; tapping it opens the full player page.
 * Call inside the BoxWithConstraints that fills the library area.
 */
@Composable
fun BoxWithConstraintsScope.FloatingPlayer(graph: AppGraph, onOpen: () -> Unit) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val item = s.current ?: return
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item) }
    val density = LocalDensity.current
    val width = 200.dp
    val maxX = with(density) { (maxWidth - width - 12.dp).toPx() }.coerceAtLeast(0f)
    val maxY = with(density) { (maxHeight - 200.dp).toPx() }.coerceAtLeast(0f)
    // Starts in the bottom-right corner; position survives rotation.
    var x by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var y by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    if (x.isNaN() || y.isNaN()) { x = maxX; y = maxY }
    x = x.coerceIn(0f, maxX); y = y.coerceIn(0f, maxY)
    val moveAndTap = Modifier
        .pointerInput(maxX, maxY) {
            detectDragGestures { change, drag ->
                change.consume()
                x = (x + drag.x).coerceIn(0f, maxX)
                y = (y + drag.y).coerceIn(0f, maxY)
            }
        }
        .pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }) }

    Column(
        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.padding(6.dp).width(width)
            .shadow(8.dp, MaterialTheme.shapes.large)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (s.isMusic) 1.6f else 16f / 9f).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (!s.isMusic && !s.shownElsewhere() && !s.lockedHere()) {
                PhonePlayer(graph, Modifier.fillMaxSize(), showControls = false)
            } else {
                art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Icon(painterResource(R.drawable.ic_music), null, Modifier.align(Alignment.Center))
            }
            // Covers the video view so drags and taps reach the window instead of the player.
            Box(Modifier.matchParentSize().then(moveAndTap))
        }
        if (s.loading || s.buffering) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().then(moveAndTap).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = graph.hub::togglePause) {
                Icon(painterResource(if (s.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play), S.playPause)
            }
            // A stream playing on its own has nothing next.
            if (!s.soloLive) IconButton(onClick = graph.hub::next) { Icon(painterResource(R.drawable.ic_skip_next), S.next) }
        }
    }
}

/**
 * The playing song's lyrics on the phone, looked up online: KTV (the same view as the car screen, on its
 * own dark card) or scrolling (the whole song in the page's own colours; drag to look ahead, tap a line
 * to jump there).
 */
@Composable
private fun PhoneLyrics(graph: AppGraph, s: app.pitstop.video.player.HubState, style: app.pitstop.video.core.LyricsStyle) {
    val item = s.current ?: return
    // null = still looking; the pair's second is null when nothing was found.
    val result by produceState<Pair<Unit, app.pitstop.video.core.Lyrics?>?>(null, item) {
        value = null
        value = Unit to graph.lyrics.find(item)
    }
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item, 600) }
    val found = result?.second
    val scrolling = style == app.pitstop.video.core.LyricsStyle.SCROLLING
    val textColor = if (scrolling) MaterialTheme.colorScheme.onSurface else Color.White
    val sungColor = MaterialTheme.colorScheme.primary
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).height(if (scrolling) 340.dp else 260.dp)
            .clip(MaterialTheme.shapes.large).then(if (scrolling) Modifier else Modifier.background(Color(0xFF141217))).songGestures(graph.hub::skip),
        contentAlignment = Alignment.Center,
    ) {
        if (found == null) {
            Text(
                if (result == null) S.lyricsLoading else S.noLyrics,
                color = if (scrolling) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else LyricsCanvas(
            graph = graph,
            item = item,
            lyrics = found,
            cover = art,
            style = style,
            playing = s.wantsToPlay,
            car = false,
            textColor = textColor,
            sungColor = sungColor,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Shared AndroidView host for KTV / scrolling lyrics, used on both phone and car screens. */
@Composable
internal fun LyricsCanvas(
    graph: AppGraph,
    item: VideoItem,
    lyrics: app.pitstop.video.core.Lyrics,
    cover: android.graphics.Bitmap?,
    style: app.pitstop.video.core.LyricsStyle,
    playing: Boolean,
    car: Boolean,
    modifier: Modifier = Modifier,
    textColor: Color? = null,
    sungColor: Color? = null,
) {
    val scrolling = style == app.pitstop.video.core.LyricsStyle.SCROLLING
    androidx.compose.runtime.key(style) {
        androidx.compose.ui.viewinterop.AndroidView<android.view.View>(
            modifier = modifier,
            factory = { ctx ->
                if (scrolling) app.pitstop.video.car.ScrollingLyricsView(ctx, { graph.hub.player.currentPosition }, car = car).apply {
                    player = graph.hub.player
                    if (!car) onSeek = { ms -> graph.hub.seekBy(ms - graph.hub.player.currentPosition) }
                } else app.pitstop.video.car.KtvLyricsView(ctx) { graph.hub.player.currentPosition }
            },
            update = { view ->
                val v = view as app.pitstop.video.car.LyricsPane
                v.setSong(item.title, item.author)
                v.setLyrics(lyrics)
                v.setCover(cover)
                if (textColor != null && sungColor != null) {
                    (view as? app.pitstop.video.car.ScrollingLyricsView)?.setColors(textColor.toArgb(), sungColor.toArgb())
                }
                v.playing = playing
                view.invalidate()
            },
            onRelease = { (it as app.pitstop.video.car.LyricsPane).playing = false },
        )
    }
}

/**
 * The saved playlists as one scrolling row of chips. A tap asks first, then plays that playlist in place
 * of the current queue (the chips sit right above the queue, easy to touch by mistake).
 */
@Composable
private fun PlaylistChips(playlists: List<app.pitstop.video.core.Playlist>, onPlay: (app.pitstop.video.core.Playlist) -> Unit) {
    val shown = playlists.filter { it.items.isNotEmpty() }
    if (shown.isEmpty()) return
    var asking by remember { mutableStateOf<app.pitstop.video.core.Playlist?>(null) }
    asking?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(S.playPlaylistTitle(p.name)) },
            text = { Text(S.playPlaylistText(p.items.size)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = null; onPlay(p) }) { Text(S.play) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = null }) { Text(S.cancel) } },
        )
    }
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(shown, key = { it.id }) { p ->
            androidx.compose.material3.AssistChip(
                onClick = { asking = p },
                label = { Text("${p.name} · ${p.items.size}", maxLines = 1) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)) },
            )
        }
    }
}
