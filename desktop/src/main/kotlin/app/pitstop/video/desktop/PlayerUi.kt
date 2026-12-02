package app.pitstop.video.desktop

import app.pitstop.video.player.VideoFit
import app.pitstop.video.core.I18n
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceLinks
import app.pitstop.video.core.blockTarget
import app.pitstop.video.core.Settings
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.formatDuration

/**
 * The right-hand player column. The picture itself is not drawn here: [videoSlot] is the empty box
 * where the window lays the one VLC surface (see Main.kt), so the native surface never moves between
 * parents (that would break VLC's output).
 */
@Composable
fun PlayerPanel(app: AppState, videoSlot: @Composable (Modifier) -> Unit) {
    val s by app.player.state.collectAsState()
    val item = s.current ?: return
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        // The video's own shape (a tall clip gets a square box rather than a strip with black sides).
        val shape = if (s.audioOnly) 16f / 9f else VideoFit.inline(s.videoAspect)
        Box(Modifier.fillMaxWidth().aspectRatio(shape).background(Color.Black)) {
            if (s.audioOnly) {
                val cover = rememberThumb(app.thumbs, item.thumbnailUrl)
                if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else videoSlot(Modifier.fillMaxSize())
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            NowPlayingInfo(app, s, expandable = !s.audioOnly)
            Controls(app, s, fullScreen = false)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        UpNext(app, s, Modifier.weight(1f))
    }
}

/**
 * The watch page: the playing video takes the main area, title and controls under it, the queue
 * on the right. [PlayerPanel] is the small version beside the library.
 */
@Composable
fun WatchScreen(app: AppState, videoSlot: @Composable (Modifier) -> Unit) {
    val s by app.player.state.collectAsState()
    if (s.current == null) return
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.padding(start = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { app.watching = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                Text(S.nowPlaying, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                videoSlot(Modifier.fillMaxSize())
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                NowPlayingInfo(app, s, expandable = false, large = true)
                Controls(app, s, fullScreen = false)
            }
        }
        Column(Modifier.width(360.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            UpNext(app, s, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NowPlayingInfo(app: AppState, s: PlayerState, expandable: Boolean, large: Boolean = false) {
    val item = s.current ?: return
    val followed by app.graph.creators.creators.collectAsState()
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                item.author?.let { a ->
                    Text(
                        a, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { app.openCreator(null, item) },
                    )
                }
                val creator = app.creatorOf(item)
                if (large && creator != null) {
                    val isFollowed = followed.any { it.source == creator.source && it.id == creator.id }
                    Spacer(Modifier.width(12.dp))
                    TextButton(onClick = { app.toggleFollow(creator) }) { Text(if (isFollowed) S.savedCreator else S.saveCreator) }
                }
                val blockTarget = app.graph.source(item.source).blockTarget(item)
                if (large && blockTarget != null) TextButton(onClick = { app.block(blockTarget) }) { Text(S.blockCreator) }
                if (large && SourceLinks.webUrl(item) != null) TextButton(onClick = { app.openInBrowser(item) }) {
                    Text(S.openIn(S.sourceName(item.source)))
                }
            }
        }
        if (expandable) IconButton(onClick = { app.watching = true }) { Icon(Icons.Default.OpenInFull, S.nowPlaying) }
    }
    val error = s.error
    when {
        !app.player.available -> {
            Text(S.vlcMissing, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Text(S.vlcMissingText, style = MaterialTheme.typography.bodySmall)
        }
        error != null -> Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun UpNext(app: AppState, s: PlayerState, modifier: Modifier) {
    Text(S.upNextCount((s.queue.size - s.index - 1).coerceAtLeast(0)), Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.titleSmall)
    val listState = rememberLazyListState()
    val reorder = rememberListReorder(listState)
    // A recommendation queue never ends: near its bottom the next batch is fetched (again each time the
    // list grows while still there).
    if (s.endless) LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (info.totalItemsCount > 0 && last >= info.totalItemsCount - 4) info.totalItemsCount else -1
        }.collect { total -> if (total >= 0) app.player.exploreMore() }
    }
    // Drag a row to reorder the queue (the playing one too: it keeps playing).
    LazyColumn(modifier.dragReorder(reorder, s.queue.size) { from, to -> app.player.move(from, to) }, state = listState) {
        itemsIndexed(s.queue, key = { i, it -> "$i:${it.source}:${it.id}" }) { i, q ->
            val current = i == s.index
            Row(
                Modifier.reorderItem(reorder, i).fillMaxWidth()
                    .background(if (reorder.dragging == i) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .clickable { app.player.jumpTo(i) }
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val t = rememberThumb(app.thumbs, q.thumbnailUrl)
                Box(Modifier.width(72.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.SemiBold else null)
                    q.author?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (!current) IconButton(onClick = { app.player.removeAt(i) }, Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, S.removeFromQueue, Modifier.size(16.dp))
                }
            }
        }
        if (s.endless) item(key = "more") {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                if (s.loadingMore) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                else Spacer(Modifier.size(24.dp))
            }
        }
    }
}

/** Seek bar and buttons; also the bottom bar in full screen. */
@Composable
fun Controls(app: AppState, s: PlayerState, fullScreen: Boolean) {
    val p = app.player
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fg = if (fullScreen) Color.White else MaterialTheme.colorScheme.onSurface
    Column {
        if (!s.live) {
            // Kept (empty, disabled) while the length is unknown, so the panel doesn't jump on every new track.
            val length = s.lengthMs
            Slider(
                value = dragging ?: if (length > 0) (s.positionMs.toFloat() / length).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { if (length > 0) p.seekTo((it * length).toLong()) }; dragging = null },
                enabled = length > 0,
            )
            Row(Modifier.fillMaxWidth()) {
                val shown = dragging?.let { (it * length).toLong() } ?: s.positionMs
                Text(formatDuration(shown / 1000).ifEmpty { "0:00" }, color = fg, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text(formatDuration(length / 1000).ifEmpty { "0:00" }, color = fg, style = MaterialTheme.typography.labelSmall)
            }
        } else if (s.live) {
            Text(S.live, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = p::cycleRepeat) {
                Icon(
                    if (s.repeat == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    when (s.repeat) { RepeatMode.OFF -> S.repeatOff; RepeatMode.ALL -> S.repeatAll; RepeatMode.ONE -> S.repeatOne },
                    tint = if (s.repeat == RepeatMode.OFF) fg.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(onClick = p::previous) { Icon(Icons.Default.SkipPrevious, S.previous, tint = fg) }
            FilledIconButton(onClick = p::togglePause, Modifier.size(48.dp)) {
                if (s.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Icon(if (s.playing) Icons.Default.Pause else Icons.Default.PlayArrow, S.playPause)
            }
            IconButton(onClick = p::next) { Icon(Icons.Default.SkipNext, S.next, tint = fg) }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = p::toggleMute) {
                Icon(if (s.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, S.mute, tint = fg)
            }
            Slider(value = s.volume / 100f, onValueChange = { p.setVolume((it * 100).toInt()) }, modifier = Modifier.weight(1f).widthIn(max = 180.dp))
            // A live room's own menu (原画 / 蓝光 ..., and its lines), like the platform's app; else the app's quality.
            val live = s.liveOptions
            if (live != null) {
                if (live.qualities.size > 1) LiveMenu(live.qualities, live.quality, null, fg, app.player::setLiveQuality)
                if (live.lines.size > 1) LiveMenu(live.lines, live.line, S.liveLines, fg, app.player::setLiveLine)
            } else if (!s.audioOnly && !s.current?.source?.music.orFalse()) QualityButton(app, s, fg)
            // Full screen: fill the screen (edges cropped) or fit the whole picture; the Z key does the same.
            if (fullScreen && !s.audioOnly) IconButton(onClick = {
                p.toggleZoom()
                app.toast(if (p.state.value.zoomed) I18n.s.zoomFill else I18n.s.zoomFit)
            }) {
                Icon(
                    if (s.zoomed) Icons.Default.FitScreen else Icons.Default.AspectRatio,
                    if (s.zoomed) S.zoomFit else S.zoomFill, tint = fg,
                )
            }
            if (!s.audioOnly) IconButton(onClick = { app.fullScreen = !app.fullScreen }) {
                Icon(if (fullScreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, if (fullScreen) S.exitFullScreen else S.fullScreen, tint = fg)
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

private fun Boolean?.orFalse() = this == true

@Composable
fun qualityName(q: VideoQuality): String = when (q) {
    VideoQuality.AUTO -> S.qualityAuto
    VideoQuality.AUDIO -> S.qualityAudio
    else -> "${q.maxHeight}p"
}

/**
 * The quality (清晰度) menu: the choice, with the height actually playing when it is Auto
 * ("Auto · 1080p"). Picking one reopens the video at the same moment.
 */
/** One of a live room's menus (quality or line): the current choice, a click lists the rest. */
@Composable
private fun LiveMenu(
    choices: List<app.pitstop.video.core.LiveOption>, current: String?, fallback: String?, fg: Color, onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            val label = choices.firstOrNull { it.key == current }?.label ?: fallback ?: choices.first().label
            Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            choices.forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.label, fontWeight = if (c.key == current) FontWeight.SemiBold else null) },
                    leadingIcon = { if (c.key == current) Icon(Icons.Default.Check, null, Modifier.size(18.dp)) else Spacer(Modifier.size(18.dp)) },
                    onClick = { open = false; if (c.key != current) onPick(c.key) },
                )
            }
        }
    }
}

@Composable
private fun QualityButton(app: AppState, s: PlayerState, fg: Color) {
    val chosen by Settings.qualityWifi.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            val now = if (chosen == VideoQuality.AUTO && s.videoHeight > 0) "${qualityName(chosen)} · ${s.videoHeight}p" else qualityName(chosen)
            Text(now, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Text(S.quality, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VideoQuality.entries.forEach { q ->
                DropdownMenuItem(
                    text = { Text(qualityName(q), fontWeight = if (q == chosen) FontWeight.SemiBold else null) },
                    leadingIcon = { if (q == chosen) Icon(Icons.Default.Check, null, Modifier.size(18.dp)) else Spacer(Modifier.size(18.dp)) },
                    onClick = { open = false; if (q != chosen) app.player.changeQuality(q) },
                )
            }
        }
    }
}
