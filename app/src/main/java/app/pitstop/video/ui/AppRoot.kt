package app.pitstop.video.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.ui.AspectRatioFrameLayout
import app.pitstop.video.player.VideoFit
import app.pitstop.video.core.I18n
import ui.feice.mochi.theme.LocalContentColor
import app.pitstop.video.core.followedWorks
import app.pitstop.video.core.isFollowFeed
import app.pitstop.video.core.FOLLOWED_WORKS_FEED
import app.pitstop.video.player.SubtitleStyling
import app.pitstop.video.core.Settings
import app.pitstop.video.core.PlayerStyle
import app.pitstop.video.core.S
import app.pitstop.video.core.Creator
import app.pitstop.video.core.SourceLinks
import app.pitstop.video.core.LiveOption
import app.pitstop.video.core.LiveOptions
import app.pitstop.video.core.blockedVideo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabRow
import ui.feice.mochi.basic.rememberMochiTabBarScrollBehavior
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import app.pitstop.video.car.CarConnections
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.formatDuration
import app.pitstop.video.local.PermissionSource
import app.pitstop.video.core.LiveFollow
import app.pitstop.video.core.SAVED_CREATORS_FEED
import app.pitstop.video.core.feedsWith
import app.pitstop.video.core.loadFeedPage
import app.pitstop.video.core.playsInOrder
import app.pitstop.video.core.asFeed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.Category
import app.pitstop.video.core.ListView
import app.pitstop.video.core.Picked
import app.pitstop.video.player.DisplayMode
import app.pitstop.video.player.HubState
import app.pitstop.video.player.RepeatMode
import app.pitstop.video.player.PlaybackSpeed
import app.pitstop.video.player.SleepChoice
import kotlinx.coroutines.launch

/** Each time the car connects while this screen is open: a reminder not to look at the phone while driving. */
@Composable
private fun DriveSafelyReminder() {
    val connections by CarConnections.count.collectAsStateWithLifecycle()
    // Connections that happened before this screen appeared were already shown on the car screen.
    var seen by rememberSaveable { mutableStateOf(connections) }
    // On the car screen itself (parked app): once each time the app opens there.
    val carInstance = LocalCarInstance.current
    var shownOnCar by rememberSaveable { mutableStateOf(false) }
    if (connections > seen || (carInstance && !shownOnCar)) {
        val dismiss = { seen = connections; shownOnCar = true }
        AskDialog(S.driveSafelyTitle, S.ok, dismiss, text = S.driveSafely, cancel = null)
    }
}

/** True inside the activity that Android Auto shows on the car screen (parked app). */
val LocalCarInstance = staticCompositionLocalOf { false }

/**
 * This phone shows a notice instead of the picture: the car screen is in use (its template surface, or the
 * car activity while this is the phone) and plays sound only with the phone app closed. Otherwise the
 * phone and the car both show the video.
 */
@Composable
fun HubState.shownElsewhere(): Boolean = (carActive || (onCarDisplay && !LocalCarInstance.current)) && audioOnly && !phoneOpen

/**
 * The picture is locked on this screen: a car screen (Android Auto's car activity, or a device installed
 * in the car) while moving. The phone itself keeps the picture, for a passenger.
 */
@Composable
fun HubState.lockedHere(): Boolean = drivingLocked && (LocalCarInstance.current || inCarDevice)

/**
 * The car screen in "video only" mode: the picture fills the screen (cover art for music). Tapping
 * shows the player's own controls and a button that brings the whole app back.
 */
@Composable
private fun CarVideoOnly(graph: AppGraph) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    DriveSafelyReminder()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            s.current == null -> Text(
                S.carPickOnPhone, Modifier.align(Alignment.Center),
                color = Color.White, style = MochiTheme.textStyles.titleLarge,
            )
            s.isMusic -> CarMusic(graph, s)
            else -> PhonePlayer(graph, Modifier.fillMaxSize(), showControls = true)
        }
        IconButton(onClick = { Settings.setCarVideoOnly(false) }, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Icon(painterResource(R.drawable.ic_split), contentDescription = S.carShowApp, tint = Color.White.copy(alpha = 0.7f))
        }
    }
}

/** A song on the car screen (parked app): KTV or scrolling lyrics (Settings.carLyrics) when there are some, else the cover card. */
@Composable
private fun CarMusic(graph: AppGraph, s: HubState) {
    val item = s.current ?: return
    val style by Settings.carLyrics.collectAsStateWithLifecycle()
    val enabled = style != app.pitstop.video.core.LyricsStyle.OFF
    val lyrics by produceState<app.pitstop.video.core.Lyrics?>(null, item, enabled) {
        value = null
        if (enabled) value = graph.lyrics.find(item)
    }
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item, 600) }
    val found = lyrics
    // Parked only, like the picture (Android Auto closes this screen when driving anyway).
    if (found == null || s.lockedHere()) {
        MusicStage(graph, Modifier.fillMaxSize())
        return
    }
    LyricsCanvas(
        graph = graph,
        item = item,
        lyrics = found,
        cover = art,
        style = style,
        playing = s.wantsToPlay,
        car = true,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
fun AppRoot(graph: AppGraph, inPip: Boolean, fullscreen: Boolean, onFullscreenChange: (Boolean) -> Unit) {
    val state by graph.hub.state.collectAsStateWithLifecycle()
    // A queue can mix videos and songs: whatever is playing now decides between picture and cover.
    val playingMusic = state.isMusic
    if (!inPip && LocalCarInstance.current && Settings.carVideoOnly.collectAsStateWithLifecycle().value) {
        CarVideoOnly(graph)
        return
    }
    // Full screen and picture-in-picture cover the app, they don't replace it: the page, open folder, scroll
    // position and the open player are still there afterwards, also when the queue moved on meanwhile.
    val pages = @Composable { AppPages(graph, state, covered = inPip || fullscreen, fullscreen = fullscreen, onFullscreenChange = onFullscreenChange) }
    if (LocalCarInstance.current) pages() else KeepWhileRunning(pages)
    if (inPip) {
        if (playingMusic) MusicStage(graph, Modifier.fillMaxSize())
        else PhonePlayer(graph, Modifier.fillMaxSize(), showControls = false)
    } else if (fullscreen) {
        BackHandler { onFullscreenChange(false) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // A song after a video in a mixed playlist: its cover, not a black video surface.
            if (playingMusic) {
                MusicStage(graph, Modifier.fillMaxSize(), Modifier.songGestures(graph.hub::skip))
                Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { ExitFullscreenButton { onFullscreenChange(false) } }
            } else PhonePlayer(
                graph, Modifier.fillMaxSize(), showControls = true, queueButtons = true,
                onFullscreen = { onFullscreenChange(false) }, isFullscreen = true, menuOnPicture = true,
            )
        }
    }
}

/**
 * The app's pages: the library with the player beside or over it. While [covered] (full screen or
 * picture-in-picture) they stay composed, so nothing the user had open is lost, but are not drawn or
 * touchable, and the player's own views are left out (the cover shows the video).
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AppPages(graph: AppGraph, state: HubState, covered: Boolean, fullscreen: Boolean, onFullscreenChange: (Boolean) -> Unit) {
    if (!covered) {
        DriveSafelyReminder()
        UpdatePrompt(graph)
    }
    // Outside the narrow layout below: turning sideways for full screen swaps that for the two-pane one.
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var autoOpenedFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Lyrics or queue, chat or followed streamers: as last picked, also after full screen or closing the player.
    val songTab = rememberSaveable { mutableIntStateOf(0) }
    val liveTab = rememberSaveable { mutableIntStateOf(0) }
    // Full screen is left to the player it was opened from.
    LaunchedEffect(fullscreen) { if (fullscreen) playerOpen = true }
    // A brightness swiped on the video goes back to the phone's own after full screen: nothing on the page could change it.
    val activity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(fullscreen) { if (!fullscreen) VideoGestures.resetBrightness(activity) }
    // The search field left open under the player must not keep its keyboard over the video.
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(playerOpen, covered) { if (playerOpen || covered) focus.clearFocus() }
    // Kept inside movableContentOf so rotating between portrait and two-pane landscape preserves
    // tab selection, open folders, and scroll positions without tearing down the browser subtree.
    val browser = remember(graph) {
        androidx.compose.runtime.movableContentOf<Boolean> { narrow ->
            val hidden by Settings.hiddenSources.collectAsStateWithLifecycle()
            val order by Settings.sourceOrder.collectAsStateWithLifecycle()
            val videoSources = remember(hidden, order) { graph.shownVideoSources }
            val liveSources = remember(hidden, order) { graph.shownLiveSources }
            var page by rememberSaveable { mutableStateOf(Page.VIDEO) }
            var videoSourceId by rememberSaveable { mutableStateOf(videoSources.firstOrNull()?.id) }
            var liveSourceId by rememberSaveable { mutableStateOf(liveSources.firstOrNull()?.id) }
            val musicSources = remember(hidden, order) { graph.shownMusicSources }
            var musicSourceId by rememberSaveable { mutableStateOf(musicSources.firstOrNull()?.id) }
            var pendingQuery by remember { mutableStateOf<String?>(null) }
            val searches = rememberSearches()
            // Each page keeps what was open on it while another one is shown.
            val kept = rememberSaveableStateHolder()
            val ytSignedIn by graph.youTubeAccount.signedIn.collectAsStateWithLifecycle()
            val biliLoggedIn by graph.biliCookies.loggedIn.collectAsStateWithLifecycle()

            // Swiping goes through the platforms of a page, then on to the page beside it.
            fun swipe(step: Int): Boolean {
                val bars = listOf(Page.VIDEO to videoSources, Page.MUSIC to musicSources, Page.LIVE to liveSources).filter { it.second.isNotEmpty() }
                fun select(p: Page, id: SourceId) {
                    page = p
                    when (p) { Page.VIDEO -> videoSourceId = id; Page.MUSIC -> musicSourceId = id; else -> liveSourceId = id }
                }
                val at = bars.indexOfFirst { it.first == page }
                if (at < 0) return false
                val now = when (page) { Page.VIDEO -> videoSourceId; Page.MUSIC -> musicSourceId; else -> liveSourceId }
                val sources = bars[at].second
                sources.getOrNull(sources.indexOfFirst { it.id == now }.coerceAtLeast(0) + step)?.let { select(page, it.id); return true }
                val (p, next) = bars.getOrNull(at + step) ?: return false
                select(p, (if (step > 0) next.first() else next.last()).id)
                return true
            }

            // Narrow phones: the pages are picked at the bottom, History / Playlists / Settings together as Library.
            val hub by graph.hub.state.collectAsStateWithLifecycle()
            val playerStyle by Settings.playerStyle.collectAsStateWithLifecycle()
            val strip = hub.current != null && playerStyle != PlayerStyle.FLOATING
            val typing = WindowInsets.isImeVisible
            val scroll = rememberMochiTabBarScrollBehavior()
            var libraryPage by rememberSaveable { mutableStateOf(Page.LATER) }
            LaunchedEffect(page) { if (page in LIBRARY) libraryPage = page }
            val shownSource = when (page) {
                Page.VIDEO -> videoSources.firstOrNull { it.id == videoSourceId } ?: videoSources.firstOrNull()
                Page.MUSIC -> musicSources.firstOrNull { it.id == musicSourceId } ?: musicSources.firstOrNull()
                Page.LIVE -> liveSources.firstOrNull { it.id == liveSourceId } ?: liveSources.firstOrNull()
                else -> null
            }
            // Another list starts at its top, which may be too short to scroll the bar back.
            LaunchedEffect(page, shownSource?.id) { scroll.expand() }
            val room = if (narrow && !typing) homeBarRoom(strip) else 0.dp

            Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomNav provides narrow, LocalBottomRoom provides room) {
            Column(if (narrow) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier) {
                if (!narrow) AppHeader(page, onPage = { page = it })
                else if (page in LIBRARY) LibrarySwitch(page, onPage = { page = it })
                kept.SaveableStateProvider(page.name) { when (page) {
                    Page.VIDEO -> if (videoSources.isNotEmpty()) {
                        val index = videoSources.indexOfFirst { it.id == videoSourceId }.coerceAtLeast(0)
                        val search = searches.of(videoSources[index].id)
                        SourceChips(videoSources.map { S.sourceName(it.id) }, index, search.takeIf { _ -> videoSources[index].supportsSearch }) { videoSourceId = videoSources[it].id }
                        SourceTab(
                            graph, videoSources[index], search, refreshKey = "$ytSignedIn/$biliLoggedIn",
                            siblings = videoSources, pendingQuery = pendingQuery, onPendingConsumed = { pendingQuery = null },
                            onSearchIn = { s, q -> videoSourceId = s.id; pendingQuery = q }, onSwipe = ::swipe,
                        )
                    }
                    Page.LIVE -> if (liveSources.isNotEmpty()) {
                        val index = liveSources.indexOfFirst { it.id == liveSourceId }.coerceAtLeast(0)
                        val search = searches.of(liveSources[index].id)
                        SourceChips(liveSources.map { S.sourceName(it.id) }, index, search.takeIf { _ -> liveSources[index].supportsSearch }) { liveSourceId = liveSources[it].id }
                        SourceTab(
                            graph, liveSources[index], search, refreshKey = "$ytSignedIn/$biliLoggedIn",
                            siblings = liveSources, pendingQuery = pendingQuery, onPendingConsumed = { pendingQuery = null },
                            onSearchIn = { s, q -> liveSourceId = s.id; pendingQuery = q }, onSwipe = ::swipe,
                        )
                    }
                    Page.MUSIC -> MusicTab(graph, musicSources, musicSourceId, searches, onSelect = { musicSourceId = it }, onSwipe = ::swipe)
                    Page.LATER -> LaterTab(graph)
                    Page.PLAYLISTS -> PlaylistsTab(graph)
                    Page.SETTINGS -> AccountScreen(graph)
                } }
            }
            }
            if (narrow && !typing) HomeBar(
                graph, selected = MAIN.indexOf(page).takeIf { it >= 0 } ?: MAIN.size,
                onSelect = { page = MAIN.getOrNull(it) ?: libraryPage }, scroll = scroll,
                onSearch = shownSource?.takeIf { it.supportsSearch }?.let { src -> { searches.peek(src.id).toggle() } },
                player = strip, onOpenPlayer = { playerOpen = true }, modifier = Modifier.align(Alignment.BottomCenter),
            )
            }
        }
    }

    val shown = if (!covered) Modifier else Modifier.layout { measurable, constraints ->
        // Measured but not placed: kept, without being drawn, touched or read out.
        val p = measurable.measure(constraints)
        layout(p.width, p.height) {}
    }
    AppBackground(Modifier.fillMaxSize().then(shown)) {
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Tablets, foldables, landscape phones and in-car / head-unit screens: player and
            // library side by side. Narrow portrait phones: player stacked above the library.
            // Covered, the layout stays as it was: nothing moves for a window that isn't seen.
            val fits = maxWidth >= 600.dp && maxWidth > maxHeight * 0.9f
            val before = remember { booleanArrayOf(fits) }
            if (!covered) before[0] = fits
            val twoPane = before[0]
            if (twoPane) {
                Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Column(Modifier.weight(0.55f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        val cur = state.current
                        if (covered) Unit
                        else if (cur != null) {
                            NowPlayingCard(graph, onFullscreen = { onFullscreenChange(true) })
                            // A stream: its chat under the player (scroll down on short screens).
                            if (state.soloLive && !LocalCarInstance.current) {
                                LiveChatPanel(
                                    graph, cur,
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(maxOf(this@BoxWithConstraints.maxHeight * 0.6f, 320.dp)),
                                    settingsButton = true,
                                )
                            }
                        } else {
                            EmptyStage()
                        }
                    }
                    Box(Modifier.weight(0.45f).fillMaxHeight()) { browser(false) }
                }
            } else {
                // Narrow phones: library and player are separate screens. The strip of the bottom
                // bar opens the player; a new video opens it by itself (it needs to be seen).
                val current = state.current
                val style by Settings.playerStyle.collectAsStateWithLifecycle()
                val floating = style == PlayerStyle.FLOATING
                LaunchedEffect(current?.id, state.isMusic, floating, state.restored, state.movedOn) {
                    if (current == null) playerOpen = false
                    // Picking the earlier video again opens the player again.
                    else if (state.movedOn) autoOpenedFor = null
                    // The floating window already shows the video, so only the page style auto-opens.
                    // The queue of last time waits in the mini bar until it's played, and the next item
                    // that comes on by itself (the last one ended) doesn't pull the user out of a list.
                    else if (!floating && !state.isMusic && !state.restored && autoOpenedFor != current.id) { autoOpenedFor = current.id; playerOpen = true }
                }
                // The library stays composed under the player, so open folders / scroll survive.
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
                        // The library is directly in this layout, not inside the floating player's BoxWithConstraints:
                        // movable content moved into another subcomposition stops updating.
                        Box(Modifier.weight(1f)) {
                            browser(true)
                            if (current != null && floating && !playerOpen && !covered) BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = homeBarRoom(player = false))) {
                                FloatingPlayer(graph, onOpen = { playerOpen = true })
                            }
                        }
                    }
                    // The page slides in from the right and leaves the same way. Coming back from full screen it is
                    // just there: composed anew as already visible, it doesn't slide.
                    if (!covered) androidx.compose.animation.AnimatedVisibility(
                        visible = playerOpen && current != null,
                        enter = slideInHorizontally(tween(PAGE_SLIDE_MS)) { it },
                        exit = slideOutHorizontally(tween(PAGE_SLIDE_MS)) { it },
                    ) {
                        val scope = rememberCoroutineScope()
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val drag = remember { PageDrag(scope, density, onClose = { playerOpen = false }, onFullScreen = { onFullscreenChange(true) }) }
                        // Opened again while it was still leaving.
                        LaunchedEffect(playerOpen) { if (playerOpen) drag.shift.snapTo(0f) }
                        Box(Modifier.fillMaxSize().then(drag.watch)) {
                            AppBackground(Modifier.fillMaxSize().graphicsLayer { translationY = drag.shift.value }) {
                                PlayerScreen(graph, songTab, liveTab, onClose = { playerOpen = false }, onFullscreen = { onFullscreenChange(true) }, drag = drag)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

private const val PAGE_SLIDE_MS = 300

private enum class Page { VIDEO, MUSIC, LIVE, LATER, PLAYLISTS, SETTINGS }

/** The bottom bar's own pages; the others share its last tab. */
private val MAIN = listOf(Page.VIDEO, Page.MUSIC, Page.LIVE)
private val LIBRARY = listOf(Page.LATER, Page.PLAYLISTS, Page.SETTINGS)

/** The pages of the bottom bar's Library tab. */
@Composable
private fun LibrarySwitch(page: Page, onPage: (Page) -> Unit) {
    MochiTabRow(
        tabs = persistentListOf(S.libraryRecent, S.playlists, S.account),
        selectedIndex = LIBRARY.indexOf(page), onSelect = { onPage(LIBRARY[it]) },
        colors = MochiTabBarDefaults.colors(selectedContent = MochiTheme.colorScheme.primary),
    )
}

/** One row: avatar, the Video / Music / Live switch, then History (with Watch later), Playlists and Settings. */
@Composable
private fun AppHeader(page: Page, onPage: (Page) -> Unit) = androidx.compose.foundation.layout.BoxWithConstraints {
    // Narrow screens (or a large display / font size): the avatar gives its room to the switch, whose labels would be cut.
    val compact = maxWidth < 380.dp
    Row(
        Modifier.fillMaxWidth().padding(start = if (compact) 8.dp else 16.dp, end = if (compact) 0.dp else 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) {
            Avatar(36.dp)
            Spacer(Modifier.width(12.dp))
        }
        // None of them on History, Playlists and Settings.
        MochiTabRow(
            tabs = persistentListOf(S.video, S.music, S.live), selectedIndex = MAIN.indexOf(page), onSelect = { onPage(MAIN[it]) }, modifier = Modifier.weight(1f),
            colors = MochiTabBarDefaults.colors(selectedContent = MochiTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(4.dp))
        val on = MochiTheme.colorScheme.primary
        val off = MochiTheme.colorScheme.onSurfaceVariant
        IconButton(onClick = { onPage(Page.LATER) }) {
            Icon(painterResource(R.drawable.ic_history), S.libraryRecent, tint = if (page == Page.LATER) on else off)
        }
        IconButton(onClick = { onPage(Page.PLAYLISTS) }) {
            Icon(painterResource(R.drawable.ic_playlist_play), S.playlists, tint = if (page == Page.PLAYLISTS) on else off)
        }
        IconButton(onClick = { onPage(Page.SETTINGS) }) {
            Icon(painterResource(R.drawable.ic_settings), S.account, tint = if (page == Page.SETTINGS) on else off)
        }
    }
}

/** Two-pane layout before anything plays. */
@Composable
private fun EmptyStage() {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().aspectRatio(16f / 9f)
            .clip(MochiTheme.shapes.large)
            .background(MochiTheme.colorScheme.surfaceContainer)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(R.drawable.ic_play), null, tint = MochiTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(S.pickVideo, style = MochiTheme.textStyles.titleLarge, textAlign = TextAlign.Center)
        Text(S.pickVideoHint, color = MochiTheme.colorScheme.onSurfaceVariant, style = MochiTheme.textStyles.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** Play / pause: the one filled control on the screen. */
@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit) {
    MochiIconButton(onClick, style = MochiButtonStyle.Filled, size = 64.dp) {
        Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), S.playPause, Modifier.size(32.dp))
    }
}

@Composable
internal fun NowPlayingCard(
    graph: AppGraph,
    onFullscreen: () -> Unit,
    /** The queue is listed under the card (the player page): no queue button. */
    queueBelow: Boolean = false,
    /** Opens a creator's page (the uploader's name, the ⋮ menu); null where none can open. */
    onCreator: ((Creator) -> Unit)? = null,
    /** The page shows the ⋮ menu in its own header (the player page). */
    menuInHeader: Boolean = false,
    /** A song's cover: skips by a swipe, and on the player page closes it when pulled down ([songGestures]). */
    onCover: Modifier = Modifier.songGestures(graph.hub::skip),
) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val elsewhere = s.shownElsewhere()
    // A video on the phone carries its buttons on the picture; songs, the car and live streams keep a row.
    val videoHere = !elsewhere && !s.isMusic
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // The ⋮ menu sits above the picture, outside it, at the top right.
        if (videoHere && !menuInHeader) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            s.liveOptions?.let { LiveOptionChips(graph, it) }
            PlayerMenuButton(graph, s, queue = !queueBelow)
        }
        if (elsewhere) {
            Box(
                Modifier.fillMaxWidth().height(96.dp).clip(MochiTheme.shapes.large)
                    .background(MochiTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (s.audioOnly) S.audioOnlyPhone else if (s.drivingLocked) S.pausedCarMoving else S.playingOnCar,
                    style = MochiTheme.textStyles.titleMedium,
                )
            }
        } else {
            if (s.isMusic) { if (menuInHeader) SongStage(graph, onCover) else MusicStage(graph, Modifier.fillMaxWidth(), onCover) }
            else PhonePlayer(
                // The video's own shape (a tall clip gets a square box, not a strip with black sides).
                graph, Modifier.fillMaxWidth().aspectRatio(VideoFit.inline(s.videoAspect)).clip(MochiTheme.shapes.large), showControls = true,
                // On the car screen the buttons stay in reach on the picture.
                onFullscreen = onFullscreen, queueButtons = true, compact = !LocalCarInstance.current,
            )
        }
        Spacer(Modifier.height(if (s.isMusic) 4.dp else 10.dp))
        // Songs show title + artist inside the music card; only loading / errors appear here.
        if (!s.isMusic) VideoInfo(graph, s, onCreator)
        else if (s.error != null || s.loading) Text(
            s.error ?: S.loading, Modifier.padding(horizontal = 4.dp), maxLines = 2, style = MochiTheme.textStyles.bodySmall,
            color = if (s.error != null) MochiTheme.colorScheme.error else MochiTheme.colorScheme.onSurfaceVariant,
        )
        // While a video plays as audio only there is no video view (and no button on it): offer the switch here.
        if (s.noPicture && hasQualityChoice(s.current)) {
            Box(Modifier.padding(horizontal = 4.dp)) { QualityButton(graph) }
        }
        PlayerExtrasRow(graph, s)
        if (videoHere) return@Column
        Spacer(Modifier.height(4.dp))
        PlayerButtonRow(graph, s, playerActions(graph, s, queue = !queueBelow, queueOnBar = true))
    }
}

/** Under the picture: the title, the uploader (tap: their page) and the day it was published in one line; loading and errors take that line. */
@Composable
internal fun VideoInfo(graph: AppGraph, s: HubState, onCreator: ((Creator) -> Unit)?) {
    val cur = s.current ?: return
    val creator = cur.takeIf { onCreator != null && it.authorId != null && graph.source(it.source).supportsCreators }
        ?.let { Creator(it.source, it.authorId!!, it.author?.trim().orEmpty().ifEmpty { it.title }) }
        ?.takeIf { s.error == null && !s.loading }
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text(cur.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        val small = MochiTheme.textStyles.bodySmall
        val quiet = MochiTheme.colorScheme.onSurfaceVariant
        if (s.error != null || s.loading) {
            Text(s.error ?: S.loading, maxLines = 2, style = small, color = if (s.error != null) MochiTheme.colorScheme.error else quiet)
            return@Column
        }
        val author = cur.author?.trim().orEmpty()
        Row {
            if (author.isNotEmpty()) Text(
                author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = small,
                color = if (creator != null) MochiTheme.colorScheme.onSurface else quiet, fontWeight = if (creator != null) FontWeight.SemiBold else null,
                modifier = Modifier.weight(1f, fill = false).then(if (creator != null) Modifier.clickable { onCreator?.invoke(creator) } else Modifier),
            )
            s.published?.let { Text((if (author.isNotEmpty()) " · " else "") + S.published(it), maxLines = 1, style = small, color = quiet) }
        }
    }
}

/**
 * The player's extra buttons: car layout, queue, shuffle, repeat, then (menu only) follow, add to
 * playlist and download. Holds the dialogs they open. [queue]: offer the queue window (not on the
 * player page, which lists the queue); [queueOnBar]: as a bar button rather than in the ⋮ menu.
 */
@Composable
private fun playerActions(
    graph: AppGraph, s: HubState, queue: Boolean, queueOnBar: Boolean,
    /** Whether one of the dialogs is open. */
    onDialog: (Boolean) -> Unit = {},
): List<PlayerAction> {
    var blocking by remember { mutableStateOf<VideoItem?>(null) }
    blocking?.let { BlockDialog(graph, item = it) { blocking = null } }
    val blockable = s.current?.takeIf { blockedVideo(it) != null }
    var adding by remember { mutableStateOf<VideoItem?>(null) }
    adding?.let { AddToPlaylistDialog(graph, it) { adding = null } }
    var downloading by remember { mutableStateOf<VideoItem?>(null) }
    downloading?.let { DownloadDialog(graph, it) { downloading = null } }
    var showQueue by remember { mutableStateOf(false) }
    if (showQueue) QueueDialog(graph) { showQueue = false }
    val settings = playbackSettings(graph, s)
    val dialog = blocking != null || adding != null || downloading != null || showQueue
    LaunchedEffect(dialog) { onDialog(dialog) }
    // A stream playing on its own has no queue: only play / pause, follow and the extras.
    val solo = s.soloLive
    val context = androidx.compose.ui.platform.LocalContext.current
    val cur = s.current
    // In the order they give way: the first ones stay on the bar, the rest go to the ⋮ menu when it's narrow.
    return buildList {
            addAll(settings)
            if (s.carActive) add(PlayerAction(
                if (s.mode == DisplayMode.FULL) R.drawable.ic_split else R.drawable.ic_fullscreen, S.carLayout, onClick = graph.hub::toggleMode,
            ))
            if (!solo && queue) add(PlayerAction(R.drawable.ic_playlist_play, S.queue, menuOnly = !queueOnBar) { showQueue = true })
            if (!solo) add(PlayerAction(R.drawable.ic_shuffle, S.shuffle, lit = s.shuffle, onClick = graph.hub::toggleShuffle))
            // Repeat cycles off → all → one.
            if (!solo) add(PlayerAction(
                if (s.repeat == RepeatMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                when (s.repeat) { RepeatMode.OFF -> S.repeatOff; RepeatMode.ALL -> S.repeatAll; RepeatMode.ONE -> S.repeatOne },
                lit = s.repeat != RepeatMode.OFF, onClick = graph.hub::cycleRepeat,
            ))
            // The item's page on its platform (in the platform's app when installed, else the browser).
            val link = cur?.let(SourceLinks::webUrl)
            if (cur != null && link != null) add(PlayerAction(R.drawable.ic_open_in_new, S.openIn(S.sourceName(cur.source)), menuOnly = true) {
                openLink(context, link)
            })
            if (cur != null) add(PlayerAction(R.drawable.ic_playlist_add, S.addToPlaylist, menuOnly = true) { adding = cur })
            if (cur != null && graph.downloads.canDownload(cur)) add(PlayerAction(R.drawable.ic_download, S.download, menuOnly = true) { downloading = cur })
            if (blockable != null) add(PlayerAction(R.drawable.ic_close, S.block, menuOnly = true) { blocking = blockable })
            // Full screen is a button on the picture itself (PhonePlayer).
    }
}

/**
 * A live room's own menu, like its platform's app: the quality (原画 / 蓝光 / 1080p60 ...) and, where the
 * platform has several, the line (CDN server). Picking one reloads the room at once. [onPicture]: drawn on
 * the video (full screen), white on a dark chip.
 */
@Composable
internal fun LiveOptionChips(graph: AppGraph, options: LiveOptions, onPicture: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (options.qualities.size > 1) LiveOptionChip(options.qualities, options.quality, null, onPicture, graph.hub::setLiveQuality)
        if (options.lines.size > 1) LiveOptionChip(options.lines, options.line, S.liveLines, onPicture, graph.hub::setLiveLine)
    }
}

@Composable
private fun LiveOptionChip(choices: List<LiveOption>, current: String?, fallback: String?, onPicture: Boolean, onPick: (String) -> Unit) {
    val at = choices.indexOfFirst { it.key == current }
    PickChip(choices.getOrNull(at)?.label ?: fallback ?: choices.first().label, choices.map { it.label }, at, onPicture) { i ->
        if (i != at) onPick(choices[i].key)
    }
}

/** Opens [url] with whatever handles it (the platform's app, else the browser); a toast when nothing can. */
internal fun openLink(context: android.content.Context, url: String) {
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, I18n.s.cantOpenLink, android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * The player's ⋮ menu: everything of [playerActions] except shuffle and repeat (those are on the
 * player's bar). [onPicture]: drawn on the video (full screen), white on a dark chip.
 */
@Composable
internal fun PlayerMenuButton(
    graph: AppGraph, s: HubState, queue: Boolean, onPicture: Boolean = false,
    onBusy: (Boolean) -> Unit = {},
    /** White, for the dark top of a picture. */
    light: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    LaunchedEffect(menu || dialog) { onBusy(menu || dialog) }
    val inMenu = playerActions(graph, s, queue = queue, queueOnBar = false, onDialog = { dialog = it })
        .filter { it.menuOnly || it.lit == null }
    if (inMenu.isNotEmpty()) PlayerOverflowMenu(inMenu, onPicture = onPicture, light = light, onOpen = { menu = it })
}

/**
 * The ⋮ button and its panel, which comes up from the bottom of the screen: one row per action, with what
 * is set now at its end. A row with [PlayerAction.choices] lists them in the same panel.
 */
@Composable
private fun PlayerOverflowMenu(actions: List<PlayerAction>, onPicture: Boolean = false, light: Boolean = false, onOpen: (Boolean) -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(menu) { onOpen(menu) }
    val chip = if (onPicture) Modifier.size(40.dp).clip(MochiTheme.shapes.small).background(Color.Black.copy(alpha = 0.55f)) else Modifier
    IconButton(onClick = { menu = true }, modifier = chip) {
        Icon(painterResource(R.drawable.ic_more), S.moreOptions, tint = if (onPicture || light) Color.White else LocalContentColor.current)
    }
    if (!menu) return
    // Runs once the panel is gone.
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    // The action whose choices are listed, by its icon (labels change while the panel is open).
    var opened by remember { mutableStateOf<Int?>(null) }
    val picking = actions.firstOrNull { it.icon == opened && it.choices.isNotEmpty() }
    AppSheet(picking?.label ?: S.moreOptions, { menu = false; after?.invoke() }, back = if (picking != null) ({ opened = null }) else null) { close ->
        if (picking != null) SettingsSection {
            picking.choices.forEach { ch -> MochiListRow(ch.label, onClick = { ch.onPick(); close() }, checked = ch.selected, colors = settingsColors()) }
        }
        // What is set for playing first, then what can be done with the item.
        else actions.partition { it.choices.isNotEmpty() }.toList().filter { it.isNotEmpty() }.forEach { group ->
            SettingsSection {
                group.forEach { a ->
                    MochiListRow(
                        a.label, value = a.value, chevron = a.choices.isNotEmpty(), checked = a.lit == true, colors = settingsColors(),
                        leading = { AppIcon(a.icon, null, tint = if (a.lit == true) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant) },
                        // Shuffle / repeat / follow keep the panel open, so the new state shows.
                        onClick = { if (a.choices.isNotEmpty()) opened = a.icon else if (a.lit != null) a.onClick() else { after = a.onClick; close() } },
                    )
                }
            }
        }
    }
}

/**
 * [menuOnly]: always in the ⋮ menu (follow, add to playlist, download), never on the bar. [value]: what is
 * set now; [choices]: what can be picked there instead of running [onClick].
 */
private class PlayerAction(
    val icon: Int, val label: String, val lit: Boolean? = null, val menuOnly: Boolean = false,
    val value: String? = null, val choices: List<Choice> = emptyList(), val onClick: () -> Unit = {},
) {
    class Choice(val label: String, val selected: Boolean, val onPick: () -> Unit)
}

/** The panel's settings for what plays: quality, speed, sleep timer, subtitles and sound track, as far as they apply. */
@Composable
private fun playbackSettings(graph: AppGraph, s: HubState): List<PlayerAction> {
    val hub = graph.hub
    val cur = s.current ?: return emptyList()
    val metered by hub.onMeteredNetwork.collectAsStateWithLifecycle()
    val wifi by Settings.qualityWifi.collectAsStateWithLifecycle()
    val mobile by Settings.qualityMobile.collectAsStateWithLifecycle()
    val quality = if (metered) mobile else wifi
    val speed = PlaybackSpeed.snap(Settings.playbackSpeed.collectAsStateWithLifecycle().value)
    val sleep = sleepLeft(s) ?: S.sleepOff
    val danmakuArea by Settings.danmakuArea.collectAsStateWithLifecycle()
    fun setting(icon: Int, label: String, value: String?, choices: List<PlayerAction.Choice>) =
        PlayerAction(icon, label, menuOnly = true, value = value, choices = choices)
    val qualityNow = currentQualityLabel(graph)
    val qualities = VideoQuality.entries.map { q -> PlayerAction.Choice(qualityLabel(q), q == quality) { hub.pickQuality(q) } }
    val sleeps = SleepChoice.entries.map { ch -> PlayerAction.Choice(sleepChoiceLabel(ch), ch == s.sleep.choice) { hub.setSleepTimer(ch) } }
    return buildList {
        // A live room has its own quality menu.
        if (s.liveOptions == null && hasQualityChoice(cur)) add(setting(R.drawable.ic_tune, S.quality, qualityNow, qualities))
        if (s.speedApplies) add(setting(
            R.drawable.ic_speed, S.playbackSpeed, PlaybackSpeed.label(speed),
            PlaybackSpeed.steps.map { v -> PlayerAction.Choice(PlaybackSpeed.label(v), v == speed) { hub.setSpeed(v) } },
        ))
        add(setting(R.drawable.ic_schedule, S.sleepTimer, sleep, sleeps))
        if (s.subtitleOptions.isNotEmpty()) add(setting(
            R.drawable.ic_subtitles, S.subtitlesTitle, s.subtitle ?: S.sleepOff,
            listOf(PlayerAction.Choice(S.sleepOff, s.subtitle == null) { hub.pickSubtitle(null) }) +
                s.subtitleOptions.mapIndexed { i, l -> PlayerAction.Choice(l, l == s.subtitle) { hub.pickSubtitle(i) } },
        ))
        if (graph.source(cur.source).supportsDanmaku) add(setting(
            R.drawable.ic_danmaku, S.danmaku, S.danmakuArea(danmakuArea),
            Settings.DANMAKU_AREAS.map { a -> PlayerAction.Choice(S.danmakuArea(a), a == danmakuArea) { Settings.setDanmakuArea(a) } },
        ))
        if (s.audioOptions.size > 1) add(setting(
            R.drawable.ic_music, S.audioTrack, s.audioOptions.getOrNull(s.audioTrack),
            s.audioOptions.mapIndexed { i, l -> PlayerAction.Choice(l, i == s.audioTrack) { hub.pickAudioTrack(i) } },
        ))
    }
}

/**
 * Previous / play / next, then as many bar [actions] as fit the width (screens, display size and font
 * size differ a lot between phones); the rest, and the menu-only ones, are in a ⋮ menu at the end.
 */
@Composable
private fun PlayerButtonRow(graph: AppGraph, s: HubState, actions: List<PlayerAction>) {
    val solo = s.soloLive
    val on = MochiTheme.colorScheme.primary
    val off = MochiTheme.colorScheme.onSurfaceVariant
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val button = 48.dp
        val fixed = 64.dp + if (solo) 0.dp else button * 2
        val room = ((maxWidth - fixed) / button).toInt().coerceAtLeast(0)
        val bar = actions.filter { !it.menuOnly }
        val menuOnly = actions.filter { it.menuOnly }
        // All bar buttons, or all that fit with one place kept for the ⋮ button.
        val shown = if (bar.size <= room - (if (menuOnly.isEmpty()) 0 else 1)) bar.size else (room - 1).coerceAtLeast(0)
        val inMenu = bar.drop(shown) + menuOnly
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!solo) IconButton(onClick = graph.hub::previous) { Icon(painterResource(R.drawable.ic_skip_previous), S.previous) }
            PlayButton(s.wantsToPlay, graph.hub::togglePause)
            if (!solo) IconButton(onClick = graph.hub::next) { Icon(painterResource(R.drawable.ic_skip_next), S.next) }
            bar.take(shown).forEach { a ->
                IconButton(onClick = a.onClick) {
                    Icon(painterResource(a.icon), a.label, tint = when (a.lit) { null -> LocalContentColor.current; true -> on; false -> off })
                }
            }
            if (inMenu.isNotEmpty()) PlayerOverflowMenu(inMenu)
        }
    }
}

/** Only streamed videos have a quality to choose (music and local files don't). */
private fun hasQualityChoice(item: VideoItem?) = item != null && !item.source.music && item.source != SourceId.LOCAL

/** The quality chosen for the network in use, with what really plays where that isn't the same (the video itself, the account or a slow connection can mean less). */
@Composable
private fun currentQualityLabel(graph: AppGraph): String {
    val metered by graph.hub.onMeteredNetwork.collectAsStateWithLifecycle()
    val wifi by Settings.qualityWifi.collectAsStateWithLifecycle()
    val mobile by Settings.qualityMobile.collectAsStateWithLifecycle()
    val current = if (metered) mobile else wifi
    val playing = graph.hub.state.collectAsStateWithLifecycle().value.videoLines
    return qualityLabel(current) + if (playing != null && playing != current.maxHeight.takeIf { current != VideoQuality.AUTO }) " · ${playing}p" else ""
}

/** Quick quality / data-saver switch for the network in use (Wi-Fi or mobile data); also in Settings. */
@Composable
private fun QualityButton(graph: AppGraph, onVideo: Boolean = false) {
    val metered by graph.hub.onMeteredNetwork.collectAsStateWithLifecycle()
    val wifi by Settings.qualityWifi.collectAsStateWithLifecycle()
    val mobile by Settings.qualityMobile.collectAsStateWithLifecycle()
    val current = if (metered) mobile else wifi
    val label = if (onVideo) currentQualityLabel(graph) else "${S.quality}: ${qualityLabel(current)}"
    PickChip(label, VideoQuality.entries.map { qualityLabel(it) }, VideoQuality.entries.indexOf(current), onPicture = onVideo) { graph.hub.pickQuality(VideoQuality.entries[it]) }
}

/** Full screen, top left: back to the page. */
@Composable
private fun ExitFullscreenButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, Modifier.size(40.dp).clip(MochiTheme.shapes.small).background(Color.Black.copy(alpha = 0.55f))) {
        Icon(painterResource(R.drawable.ic_back), S.exitFullScreen, tint = Color.White)
    }
}

/** The phone's video view. It detaches while the car screen owns the video output. */
@OptIn(UnstableApi::class)
@Composable
internal fun PhonePlayer(
    graph: AppGraph,
    modifier: Modifier,
    showControls: Boolean,
    onFullscreen: (() -> Unit)? = null,
    /**
     * Queue controls in the player's own controls: previous / next beside play, shuffle and repeat in the
     * bottom bar (there is no button row under the picture).
     */
    queueButtons: Boolean = false,
    /** Already full screen: the full screen button leaves it. */
    isFullscreen: Boolean = false,
    /** Full screen: the ⋮ menu on the picture, top right (elsewhere it is outside the player). */
    menuOnPicture: Boolean = false,
    /**
     * The small picture on a page: [CompactControls] instead of the player's own controls. Quality and subtitles
     * are in the ⋮ menu ([PlayerMenuButton]), the rest is in full screen.
     */
    compact: Boolean = false,
    /** Compact, on the player page: the way back and what goes at the top right of the picture (the ⋮ menu). */
    onBack: (() -> Unit)? = null,
    topEnd: (@Composable (onBusy: (Boolean) -> Unit) -> Unit)? = null,
    /** The player page this is on: swiping up and down moves it. */
    page: PageDrag? = null,
) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val subtitleStyle by Settings.subtitles.collectAsStateWithLifecycle()
    // The quality button shows and hides together with the player's own controls.
    var controlsShown by remember { mutableStateOf(false) }
    // The ⋮ menu stays while it or one of its windows is open, also when the controls hide.
    var menuBusy by remember { mutableStateOf(false) }
    val elsewhere = s.shownElsewhere()
    val lit = MochiTheme.colorScheme.primary.toArgb()
    val screenPlayer = remember { graph.hub.screenPlayer() }
    val shuffleLabel = S.shuffle
    val repeatLabel = when (s.repeat) { RepeatMode.OFF -> S.repeatOff; RepeatMode.ALL -> S.repeatAll; RepeatMode.ONE -> S.repeatOne }
    // Full screen: a pinch fills the screen (edges cropped, no black bars on a tall phone) or fits it again.
    var zoomed by rememberSaveable { mutableStateOf(false) }
    var zoomHint by remember { mutableStateOf<String?>(null) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    val locked = s.lockedHere()
    val chapterMarks = remember(s.chapters) { app.pitstop.video.player.ChapterMarks.times(s.chapters) }
    // The marks last given to the time bar (set again only when the chapters change).
    val marksShown = remember { arrayOfNulls<LongArray>(1) }
    val pinchable by rememberUpdatedState(isFullscreen && !locked)
    LaunchedEffect(zoomHint) { if (zoomHint != null) { kotlinx.coroutines.delay(1200); zoomHint = null } }
    val activity = androidx.activity.compose.LocalActivity.current
    val gestureContext = androidx.compose.ui.platform.LocalContext.current
    var briefHint by remember { mutableStateOf(false) }
    val gestures = remember { VideoGestures(graph.hub, activity, gestureContext) { text, brief -> gestureHint = text; briefHint = brief } }
    androidx.compose.runtime.SideEffect { gestures.page = page }
    LaunchedEffect(gestureHint, briefHint) { if (gestureHint != null && briefHint) { kotlinx.coroutines.delay(900); gestureHint = null } }
    val touchable = showControls && !locked && !elsewhere && !s.restored && !LocalCarInstance.current
    Box(
        modifier.background(Color.Black).then(
            if (touchable) Modifier.videoGestures(
                // On the player page as in full screen; elsewhere the page itself scrolls under the finger.
                gestures, swipes = isFullscreen || page != null,
                top = { if (compact || controlsShown) 56.dp else 24.dp }, bottom = { if (compact) 56.dp else if (controlsShown) 110.dp else 24.dp },
                middle = { compact || !controlsShown },
            ) else Modifier,
        ),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    setShowNextButton(false); setShowPreviousButton(false); setShowSubtitleButton(!menuOnPicture)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> controlsShown = v == android.view.View.VISIBLE })
                    tag = BarButtons.addTo(this, onShuffle = graph.hub::toggleShuffle, onRepeat = graph.hub::cycleRepeat)
                    // Chapter marks are drawn as the time bar's ad markers: light, like the bar itself.
                    findViewById<androidx.media3.ui.DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)
                        ?.setAdMarkerColor(0xCCFFFFFF.toInt())
                    var pinchScale = 1f
                    var pinched = false
                    val pinch = android.view.ScaleGestureDetector(ctx, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        override fun onScaleBegin(d: android.view.ScaleGestureDetector): Boolean { pinchScale = 1f; pinched = true; return pinchable }
                        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                            pinchScale *= d.scaleFactor
                            VideoFit.afterPinch(zoomed, pinchScale)?.let { z -> zoomed = z; zoomHint = if (z) I18n.s.zoomFill else I18n.s.zoomFit }
                            return true
                        }
                    })
                    // Two fingers belong to the pinch; the lift that ends it must not also toggle the controls.
                    setOnTouchListener { _, e ->
                        if (!pinchable) return@setOnTouchListener false
                        pinch.onTouchEvent(e)
                        // A second finger makes it a pinch, even one too small to change the zoom.
                        if (e.actionMasked == android.view.MotionEvent.ACTION_POINTER_DOWN) pinched = true
                        val consume = pinched || e.pointerCount > 1
                        if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) pinched = false
                        consume
                    }
                }
            },
            update = { view ->
                SubtitleStyling.apply(view.subtitleView, subtitleStyle)
                view.resizeMode = if (isFullscreen && zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                view.useController = showControls && !locked && !compact
                // A mark on the time bar where each chapter starts.
                if (marksShown[0] !== chapterMarks) {
                    marksShown[0] = chapterMarks
                    view.setExtraAdGroupMarkers(chapterMarks, BooleanArray(chapterMarks.size))
                }
                // Previous / next go to the hub's queue (a live stream playing alone has none).
                view.setShowPreviousButton(queueButtons && !s.soloLive)
                view.setShowNextButton(queueButtons && !s.soloLive)
                // The player's own settings (speed, sound track) and its subtitle button are in the ⋮ panel, where there is one on the picture.
                if (menuOnPicture) view.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_settings)?.visibility = android.view.View.GONE
                (view.tag as? BarButtons)?.show(
                    queueButtons && !s.soloLive, s.shuffle, s.repeat, lit, shuffleLabel, repeatLabel,
                )
                // Full screen is the player's own bottom-bar button, beside the subtitles and settings.
                if (onFullscreen != null) {
                    // setFullscreenButtonState also reports the new state to this listener (media3 1.8):
                    // only a press that asks for the other state may switch, or full screen left right away.
                    view.setFullscreenButtonClickListener { wantsFull -> if (wantsFull != isFullscreen) onFullscreen() }
                    view.setFullscreenButtonState(isFullscreen)
                } else view.setFullscreenButtonClickListener(null)
                // Don't let the phone screen time out mid-video.
                view.keepScreenOn = s.wantsToPlay && !elsewhere
                val wanted = if (elsewhere || locked) null else screenPlayer
                if (view.player !== wanted) view.player = wanted
            },
            onRelease = { it.player = null },
        )
        // Bullet comments: over the picture, under the controls; not in the small windows (their text would be too tiny).
        val danmakuArea by Settings.danmakuArea.collectAsStateWithLifecycle()
        val danmakuItem = s.current.takeIf { showControls && !s.loading && !s.restored && !elsewhere && !locked && danmakuArea > 0f }
        if (danmakuItem != null) DanmakuOverlay(
            graph, danmakuItem, s.isPlaying, Modifier.fillMaxSize(), remember(danmakuArea) { app.pitstop.video.core.DanmakuStyle(area = danmakuArea) },
        )
        // Switching items: the next one's cover and a spinner, not the last frame of the previous video.
        val loadingItem = s.current.takeIf { (s.loading || s.restored) && !elsewhere && !locked }
        if (loadingItem != null) {
            val cover by produceState(graph.thumbnails.cached(loadingItem), loadingItem) { value = graph.thumbnails.load(loadingItem, 600) }
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                cover?.let {
                    androidx.compose.foundation.Image(
                        it.asImageBitmap(), null, Modifier.fillMaxSize(), alpha = 0.5f,
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                }
                // The queue of last time: the player is still empty, so its own play button can't work.
                if (s.restored) PlayButton(false, graph.hub::togglePause)
                else Spinner(color = Color.White)
            }
        }
        if (compact && showControls && !locked && !elsewhere) CompactControls(graph, s, onFullscreen, onBack, topEnd)
        (gestureHint ?: zoomHint)?.let { hint ->
            Text(
                hint, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f), MochiTheme.shapes.medium)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = Color.White, style = MochiTheme.textStyles.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        val liveOptions = s.liveOptions
        if (!compact && showControls && controlsShown && !locked && !elsewhere) Row(
            Modifier.align(Alignment.TopStart).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isFullscreen && onFullscreen != null) ExitFullscreenButton(onFullscreen)
            // A live room with its own menu shows that instead (in the page header; on the picture in full screen).
            if (liveOptions != null) { if (menuOnPicture) LiveOptionChips(graph, liveOptions, onPicture = true) }
            // With the ⋮ menu on the picture, the quality is there.
            else if (!menuOnPicture && hasQualityChoice(s.current)) QualityButton(graph, onVideo = true)
        }
        // Full screen has no space outside the picture: the ⋮ menu sits on it, top right, with the controls.
        if (menuOnPicture && showControls && (controlsShown || menuBusy) && !locked && !elsewhere) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { PlayerMenuButton(graph, s, queue = false, onPicture = true, onBusy = { menuBusy = it }) }
        }
        // On a car screen (Automotive OS / head unit) video is hidden while moving.
        if (locked && !elsewhere) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Text(
                    if (s.audioOnly) "${S.audioOnlyDriving}\n${S.audioOnlyPark}" else S.pausedMoving,
                    color = Color.White, style = MochiTheme.textStyles.titleMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/** A platform's page: its lists, or the creator's page / folder opened from them. Each platform keeps what was open on it. */
@Composable
internal fun SourceTab(
    graph: AppGraph,
    source: VideoSource,
    search: SearchState,
    refreshKey: String,
    /** The other platforms of this tab, for search everywhere. */
    siblings: List<VideoSource> = emptyList(),
    /** A search handed over from search everywhere's More. */
    pendingQuery: String? = null,
    onPendingConsumed: () -> Unit = {},
    onSearchIn: ((VideoSource, String) -> Unit)? = null,
    onSwipe: OnSwipe = { false },
) = rememberSaveableStateHolder().SaveableStateProvider(source.id.name) {
    SourcePages(graph, source, search, refreshKey, siblings, pendingQuery, onPendingConsumed, onSearchIn, onSwipe)
}

@Composable
private fun SourcePages(
    graph: AppGraph,
    source: VideoSource,
    search: SearchState,
    refreshKey: String,
    siblings: List<VideoSource>,
    pendingQuery: String?,
    onPendingConsumed: () -> Unit,
    onSearchIn: ((VideoSource, String) -> Unit)?,
    onSwipe: OnSwipe,
) {
    if (source is PermissionSource) {
        var granted by remember { mutableStateOf(source.hasPermission()) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            granted = source.hasPermission()
        }
        if (!granted) {
            Column(Modifier.fillMaxSize().swipePages(onSwipe).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (source.id.music) S.allowMusicText else S.allowLocalText)
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    launcher.launch(source.requiredPermissions)
                }) { Text(if (source.id.music) S.allowMusicAccess else S.allowVideoAccess) }
            }
            return
        }
    }

    // A creator's page replaces the list until Back (or until the search field is opened).
    var creatorId by rememberSaveable(source.id) { mutableStateOf<String?>(null) }
    var creatorName by rememberSaveable(source.id) { mutableStateOf("") }
    var openFolders by rememberSaveable(source.id, stateSaver = FoldersSaver) { mutableStateOf(listOf<VideoItem>()) }
    // Opening the field, or a search handed over, goes to the lists; opening something from them hides the field.
    LaunchedEffect(search.open, pendingQuery) { if (search.open || pendingQuery != null) { creatorId = null; openFolders = emptyList() } }
    // What is in front replaces the lists; they (feed, category, options, place) are kept for when it closes.
    val kept = rememberSaveableStateHolder()
    creatorId?.let { id ->
        Box(Modifier.fillMaxSize().swipePages { step -> (step < 0).also { if (it) creatorId = null } }) {
            CreatorPage(graph, source, id, creatorName, onBack = { creatorId = null })
        }
        return
    }

    // Opened folders (Google Drive): the innermost one replaces the list until Back.
    openFolders.lastOrNull()?.let { folder ->
        val key = "folder ${openFolders.size} ${folder.id}"
        kept.SaveableStateProvider(key) {
            FolderPage(
                graph, source, folder, onOpen = { openFolders = openFolders + it },
                onBack = { kept.removeState(key); openFolders = openFolders.dropLast(1) },
            )
        }
        return
    }
    kept.SaveableStateProvider("lists") {
        SourceLists(
            graph, source, search, refreshKey, siblings, pendingQuery, onPendingConsumed, onSearchIn, onSwipe,
            onCreator = { id, name -> creatorId = id; creatorName = name; search.close() },
            onFolder = { openFolders = openFolders + it; search.close() },
        )
    }
}

/** A platform's feeds, categories and search results. */
@Composable
private fun SourceLists(
    graph: AppGraph,
    source: VideoSource,
    search: SearchState,
    refreshKey: String,
    siblings: List<VideoSource>,
    pendingQuery: String?,
    onPendingConsumed: () -> Unit,
    onSearchIn: ((VideoSource, String) -> Unit)?,
    onSwipe: OnSwipe,
    onCreator: (id: String?, name: String) -> Unit,
    onFolder: (VideoItem) -> Unit,
) {
    val savedCreators by graph.creators.creators.collectAsStateWithLifecycle()
    val feeds = remember(source, refreshKey, savedCreators) { source.feedsWith(graph.creators) }
    // A live platform opens on "Following" once someone is followed there; otherwise a platform opens on
    // its own first feed, not on a follow list (those ask the platform once per creator).
    var feedKey by rememberSaveable(source.id) {
        val followsHere = savedCreators.any { c -> c.source == source.id }
        mutableStateOf(
            (feeds.firstOrNull { it.key == LiveFollow.FEED && followsHere } ?: feeds.firstOrNull { !isFollowFeed(it.key) } ?: feeds.firstOrNull())?.key,
        )
    }
    val activeQuery = search.active
    // A category picked in the Categories window replaces the feed until it's cleared.
    var categoryKey by rememberSaveable(source.id) { mutableStateOf<String?>(null) }
    var categoryTitle by rememberSaveable(source.id) { mutableStateOf("") }
    var everywhere by rememberSaveable(source.id) { mutableStateOf(false) }
    LaunchedEffect(pendingQuery, source.id) {
        pendingQuery?.let { search.run(it); everywhere = false; categoryKey = null; onPendingConsumed() }
    }
    // Back hides the search field, then leaves the search results, then the picked category, before it leaves the app.
    BackHandler(enabled = search.open || activeQuery != null || categoryKey != null) {
        if (search.open) search.close() else if (activeQuery != null) search.clear() else categoryKey = null
    }
    var reload by rememberSaveable(source.id) { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf<VideoItem?>(null) }
    adding?.let { AddToPlaylistDialog(graph, it) { adding = null } }
    val feed = feeds.firstOrNull { it.key == feedKey } ?: feeds.firstOrNull()

    // The platform's categories (loaded once per platform); no button when there are none.
    val categories by produceState(emptyList<Category>(), source.id, refreshKey) {
        value = runCatching { source.categories() }.getOrDefault(emptyList())
    }
    var showCategories by remember { mutableStateOf(false) }
    // Sort & filter: platform options (search only) reload the list; the in-app view sorts / filters what loaded.
    var searchPicked by rememberSaveable(source.id, stateSaver = PickedSaver) { mutableStateOf<Picked>(emptyMap()) }
    var view by rememberSaveable(source.id, stateSaver = ListViewSaver) { mutableStateOf(ListView()) }
    var showSortFilter by remember { mutableStateOf(false) }
    val platformGroups = if (activeQuery != null) remember(source.id) { source.searchOptions() } else emptyList()
    if (showSortFilter) SortFilterDialog(
        S.sourceName(source.id), platformGroups, searchPicked, view,
        onApply = { p, v -> searchPicked = p; view = v }, onDismiss = { showSortFilter = false },
    )
    if (showCategories) CategoryDialog(graph, source, categories, categoryKey, onPick = { c ->
        categoryKey = c.key; categoryTitle = c.title; search.clear(); showCategories = false
    }, onDismiss = { showCategories = false })

    Column(Modifier.fillMaxSize().swipePages(onSwipe)) {
        if (source.supportsSearch && search.open) {
            SearchField(source, search.query, onQuery = { search.query = it }, onSearch = search::run)
        }
        // The search field takes this row's place while it is open.
        else Row(verticalAlignment = Alignment.CenterVertically) {
            val browsingFeed = activeQuery == null && categoryKey == null
            // The platform's own lists, its categories, then what the user follows.
            val (follows, own) = feeds.partition { isFollowFeed(it.key) }
            @Composable
            fun FeedChip(f: app.pitstop.video.core.Feed) {
                val picked = browsingFeed && f.key == feed?.key
                val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                LaunchedEffect(picked) { if (picked) inView.bringIntoView() }
                Chip(f.title, picked, Modifier.bringIntoViewRequester(inView)) {
                    search.clear(); categoryKey = null
                    if (f.key == feed?.key && browsingFeed) reload++ else feedKey = f.key
                }
            }
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                // Active search first; a tap goes back to browsing.
                activeQuery?.let { q ->
                    Chip("${S.searchResults}: $q", selected = true, icon = R.drawable.ic_close, iconLabel = S.clearHistory, onClick = search::clear)
                    // Same search on every platform of this tab.
                    if (siblings.count { it.supportsSearch } > 1) Chip(S.searchEverywhere, everywhere) { everywhere = !everywhere }
                }
                own.forEach { FeedChip(it) }
                // Categories: opens the panel with every category; the picked one shows here and a tap on it clears it.
                if (categories.isNotEmpty()) {
                    if (categoryKey != null) Chip(categoryTitle, selected = activeQuery == null, icon = R.drawable.ic_close, iconLabel = S.clearCategory) { categoryKey = null }
                    Chip(S.categories, icon = R.drawable.ic_category) { showCategories = true }
                }
                follows.forEach { FeedChip(it) }
            }
            if (!(activeQuery != null && everywhere)) SortFilterButton(active = !view.isDefault || (activeQuery != null && searchPicked.isNotEmpty())) { showSortFilter = true }
        }
        val q = activeQuery
        val cat = categoryKey?.let { Category(it, categoryTitle).asFeed() }
        if (q != null && everywhere) {
            EverywhereResults(
                graph, siblings, q,
                onMore = { s -> if (s.id == source.id) everywhere = false else onSearchIn?.invoke(s, q) },
                onFolder = { s, item -> if (s.id == source.id) onFolder(item) else onSearchIn?.invoke(s, q) },
            )
            return@Column
        }
        if (q == null && cat == null && feed?.key == LiveFollow.FEED) {
            FollowingList(graph, source, reloadKey = listOf(reload, refreshKey))
            return@Column
        }
        if (q == null && cat == null && feed?.key == FOLLOWED_WORKS_FEED && savedCreators.none { it.source == source.id }) {
            Text(S.noSavedCreators, Modifier.padding(24.dp))
            return@Column
        }
        if (q == null && cat == null && feed?.key == SAVED_CREATORS_FEED) {
            SavedCreatorsList(graph, source) { c -> onCreator(c.id, c.name) }
            return@Column
        }
        PagedVideoList(
            graph, source,
            loadKey = listOf(
                source.id, q, cat?.key, feed?.key, reload, refreshKey, if (q != null) searchPicked else null,
                if (feed?.key == FOLLOWED_WORKS_FEED) savedCreators.filter { it.source == source.id } else null,
            ),
            view = view,
            playlist = q == null && (cat ?: feed)?.let(source::isPlaylistFeed) == true,
            inOrder = q == null && (cat ?: feed)?.let(source::playsInOrder) == true,
            page = { cursor ->
                when {
                    q != null -> source.searchPage(q, cursor, searchPicked)
                    cat != null -> source.loadFeedPage(cat, cursor)
                    feed?.key == FOLLOWED_WORKS_FEED -> if (cursor == null) FeedPage(source.followedWorks(graph.creators)) else FeedPage(emptyList())
                    feed != null -> source.loadFeedPage(feed, cursor)
                    else -> FeedPage(emptyList())
                }
            },
            onFolder = onFolder,
            onCreator = { item -> onCreator(item.authorId, item.author.orEmpty()) },
            onAdd = { adding = it },
            // Browsing opens on one large item; results and the user's own lists are read row by row.
            lead = q == null,
        )
    }
}

@Composable
fun VideoRow(
    graph: AppGraph,
    item: VideoItem,
    onClick: () -> Unit,
    onAuthor: (() -> Unit)? = null,
    /** Long-press: usually starts multi-select (see [ItemSelection]); some lists open the item's menu. */
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Shown before the cover, e.g. a drag handle; the row's left padding shrinks to make room. */
    leading: (@Composable () -> Unit)? = null,
    /** Multi-select: null = not selecting, else a checkbox (the row's tap toggles it). */
    selected: Boolean? = null,
    trailing: @Composable () -> Unit = {},
) {
    val thumb by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { l -> { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); l() } },
            )
            .padding(start = if (leading != null || selected != null) 0.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) MochiCheckbox(checked = selected, onCheckedChange = null, Modifier.padding(horizontal = 12.dp))
        else leading?.invoke()
        Box(
            // Songs and playlists get square covers; videos 16:9.
            Modifier.width(if (item.source.music) 76.dp else 140.dp).aspectRatio(if (item.source.music) 1f else 16f / 9f)
                .clip(MochiTheme.shapes.medium)
                .background(MochiTheme.colorScheme.surfaceContainerHighest),
        ) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            val d = formatDuration(item.durationSec)
            if (d.isNotEmpty()) Text(
                d, color = Color.White, style = MochiTheme.textStyles.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                    .clip(MochiTheme.shapes.extraSmall).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.bodyLarge, fontWeight = FontWeight.Medium)
            item.author?.let {
                Spacer(Modifier.height(2.dp))
                // A tap on the creator's name opens their videos.
                Text(
                    it, maxLines = 1, style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = if (onAuthor != null) Modifier.clickable(onClick = onAuthor).padding(vertical = 4.dp) else Modifier,
                )
            }
        }
        trailing()
    }
}

