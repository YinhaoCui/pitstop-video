package app.pitstop.video.desktop

import kotlin.system.exitProcess
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.ExperimentalComposeUiApi
import java.net.URI
import java.io.File
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LocalStrings
import app.pitstop.video.core.S
import app.pitstop.video.core.Strings

fun main() {
    // Menus and dialogs as their own windows, so they show above the native video surface.
    System.setProperty("compose.layers.type", "WINDOW")
    // A second start brings the open window forward instead of running another copy.
    val showRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    if (!SingleInstance.claim { showRequests.tryEmit(Unit) }) exitProcess(0)
    val app = AppState(DesktopGraph())
    application {
        val windowState = rememberWindowState(size = DpSize(1360.dp, 840.dp))
        val lang by I18n.language.collectAsState()
        val strings = Strings(lang)
        LaunchedEffect(app.fullScreen) {
            windowState.placement = if (app.fullScreen) WindowPlacement.Fullscreen else WindowPlacement.Floating
        }
        var visible by remember { mutableStateOf(true) }
        var showTick by remember { mutableStateOf(0) }
        var askClose by remember { mutableStateOf(false) }
        val trayState = rememberTrayState()
        val quit = { app.player.release(); exitApplication() }
        val show: () -> Unit = { visible = true; windowState.isMinimized = false; showTick++ }
        val toTray = {
            visible = false
            if (DesktopSettings.takeTrayHint()) trayState.sendNotification(Notification(strings.appName, strings.trayHint))
        }
        val requestClose = {
            when (DesktopSettings.closeAction.value) {
                CloseAction.TRAY -> toTray()
                CloseAction.QUIT -> quit()
                CloseAction.ASK -> askClose = true
            }
        }
        LaunchedEffect(Unit) { showRequests.collect { show() } }
        Tray(
            icon = AppIcon,
            state = trayState,
            tooltip = strings.appName,
            onAction = show,
            menu = {
                Item(strings.trayShow, onClick = show)
                Item(strings.playPause, onClick = { app.player.togglePause() })
                Item(strings.next, onClick = { app.player.next() })
                Separator()
                Item(strings.closeQuit, onClick = quit)
            },
        )
        Window(
            onCloseRequest = requestClose,
            visible = visible,
            icon = AppIcon,
            state = windowState,
            title = strings.appName,
            // The app draws its own title bar (TitleBar.kt).
            undecorated = true,
            onPreviewKeyEvent = { e ->
                if (app.keyHandler?.invoke(e) == true) return@Window true
                if (e.type != KeyEventType.KeyDown) return@Window false
                // Full screen has no text fields: plain keys control the player there.
                if (app.fullScreen) when (e.key) {
                    Key.Spacebar, Key.K -> { app.player.togglePause(); return@Window true }
                    Key.N, Key.PageDown -> { app.player.next(); return@Window true }
                    Key.P, Key.PageUp -> { app.player.previous(); return@Window true }
                    Key.DirectionRight -> { app.player.seekBy(10_000); return@Window true }
                    Key.DirectionLeft -> { app.player.seekBy(-10_000); return@Window true }
                    Key.Z -> {
                        app.player.toggleZoom()
                        app.toast(if (app.player.state.value.zoomed) strings.zoomFill else strings.zoomFit)
                        return@Window true
                    }
                    else -> Unit
                }
                when (e.key) {
                    Key.Escape -> if (app.fullScreen) { app.fullScreen = false; true } else false
                    Key.F11 -> { app.fullScreen = !app.fullScreen; true }
                    Key.MediaPlayPause -> { app.player.togglePause(); true }
                    Key.MediaNext -> { app.player.next(); true }
                    Key.MediaPrevious -> { app.player.previous(); true }
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(820, 520) }
            LaunchedEffect(showTick) {
                if (showTick > 0) { window.toFront(); window.requestFocus() }
            }
            CompositionLocalProvider(LocalStrings provides Strings(lang)) {
                DesktopTheme {
                    Root(app, titleBar = { TitleBar(app, windowState, requestClose) })
                    if (askClose) CloseDialog(onDismiss = { askClose = false }) { choice ->
                        askClose = false
                        if (choice == CloseAction.TRAY) toTray() else quit()
                    }
                    if (!app.fullScreen) Box(Modifier.fillMaxSize()) { ResizeEdges(window) }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Root(app: AppState, titleBar: @Composable () -> Unit) {
    val player by app.player.state.collectAsState()
    // Where the one VLC surface goes: the player panel's picture box, or the whole window in full screen.
    var slot by remember { mutableStateOf<Rect?>(null) }
    val videoSlot: @Composable (Modifier) -> Unit = { m ->
        Box(m.onGloballyPositioned { slot = it.boundsInRoot() })
        DisposableEffect(Unit) { onDispose { slot = null } }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { app.messages.collect { snackbar.showSnackbar(it) } }
    val full = app.fullScreen && player.current != null && !player.audioOnly
    // Fill (Z) only applies in full screen: the crop comes off when leaving it.
    LaunchedEffect(full) { app.player.applyZoom(full) }
    // Songs, videos and folders dragged in from Explorer (see AppState.dropFiles).
    var dropping by remember { mutableStateOf(false) }
    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dropping = true }
            override fun onExited(event: DragAndDropEvent) { dropping = false }
            override fun onEnded(event: DragAndDropEvent) { dropping = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                dropping = false
                val data = event.dragData() as? DragData.FilesList ?: return false
                val files = data.readFiles().mapNotNull { runCatching { File(URI(it)) }.getOrNull() }
                app.dropFiles(files)
                return files.isNotEmpty()
            }
        }
    }

    BlockHost(app)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { it.dragData() is DragData.FilesList }, target = dropTarget)) {
            if (full) {
                Column(Modifier.fillMaxSize().background(Color.Black)) {
                    videoSlot(Modifier.weight(1f).fillMaxWidth())
                    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) { Controls(app, player, fullScreen = true) }
                }
            } else Column(Modifier.fillMaxSize()) {
                titleBar()
                Row(Modifier.weight(1f).fillMaxWidth()) {
                Rail(app)
                // A playing video takes the main area (watch page); songs, and the back arrow, show the
                // library with the player beside it.
                val watch = app.watching && player.current != null && !player.audioOnly
                if (watch) Box(Modifier.weight(1f).fillMaxHeight()) { WatchScreen(app, videoSlot) }
                else {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (val section = app.section) {
                            Section.LATER -> LaterScreen(app)
                            Section.PLAYLISTS -> PlaylistsScreen(app)
                            Section.SETTINGS -> SettingsScreen(app)
                            else -> TabScreen(app, section.tab!!)
                        }
                    }
                    if (player.current != null) Box(Modifier.width(400.dp).fillMaxHeight()) { PlayerPanel(app, videoSlot) }
                }
                }
            }
            VideoSurface(app, slot)
            if (dropping) Box(
                Modifier.fillMaxSize().padding(12.dp)
                    .border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(S.dropFilesHere, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** The single native video surface, laid over whichever slot is showing (zero-sized when none). */
@Composable
private fun VideoSurface(app: AppState, slot: Rect?) {
    if (!app.player.available) return
    val density = LocalDensity.current
    val modifier = if (slot == null) Modifier.size(0.dp) else with(density) {
        Modifier.offset { IntOffset(slot.left.toInt(), slot.top.toInt()) }.size(slot.width.toDp(), slot.height.toDp())
    }
    SwingPanel(background = Color.Black, factory = { app.player.canvas }, modifier = modifier)
}

@Composable
private fun Rail(app: AppState) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        @Composable
        fun item(section: Section, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) = NavigationRailItem(
            selected = app.section == section,
            onClick = { app.section = section; app.watching = false },
            icon = { Icon(icon, null) },
            label = { Text(label) },
            modifier = Modifier.padding(vertical = 4.dp),
        )
        item(Section.VIDEO, S.video, Icons.Default.OndemandVideo)
        item(Section.MUSIC, S.music, Icons.Default.MusicNote)
        item(Section.LIVE, S.live, Icons.Default.LiveTv)
        item(Section.LATER, S.watchLaterList, Icons.Default.Schedule)
        item(Section.PLAYLISTS, S.playlists, Icons.AutoMirrored.Filled.QueueMusic)
        item(Section.SETTINGS, S.account, Icons.Default.Settings)
    }
}
