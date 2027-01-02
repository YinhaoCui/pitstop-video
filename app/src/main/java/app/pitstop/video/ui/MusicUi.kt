package app.pitstop.video.ui

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabRow
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.theme.MochiTheme
import app.pitstop.video.BuildConfig
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.compose.runtime.rememberCoroutineScope
import app.pitstop.video.core.I18n
import kotlinx.coroutines.launch
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.Settings
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.formatDuration
import kotlinx.coroutines.delay

/**
 * Music tab: one chip per music service, a sign-in card where an account unlocks more (shown
 * until signed in; managed later in Settings), then the service's feeds and search.
 */
@Composable
internal fun MusicTab(
    graph: AppGraph, sources: List<app.pitstop.video.core.VideoSource>, selected: SourceId?, searches: Searches, onSelect: (SourceId) -> Unit, onSwipe: OnSwipe,
) {
    val source = sources.firstOrNull { it.id == selected } ?: sources.first()
    var pendingQuery by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        val search = searches.of(source.id)
        SourceChips(sources.map { S.sourceName(it.id) }, sources.indexOf(source), search.takeIf { source.supportsSearch }) { onSelect(sources[it].id) }
        val (needsLogin, refreshKey) = when (source.id) {
            SourceId.YT_MUSIC -> {
                val signedIn by graph.youTubeAccount.signedIn.collectAsStateWithLifecycle()
                !signedIn to "yt/$signedIn"
            }
            SourceId.BILI_MUSIC -> {
                val loggedIn by graph.biliCookies.loggedIn.collectAsStateWithLifecycle()
                !loggedIn to "bili/$loggedIn"
            }
            SourceId.NETEASE -> {
                val signedIn by graph.neteaseCookies.signedIn.collectAsStateWithLifecycle()
                !signedIn to "ne/$signedIn"
            }
            SourceId.GDRIVE -> {
                val driveSignedIn by graph.driveAccount.signedIn.collectAsStateWithLifecycle()
                val drivePicked by graph.driveSource.picked.collectAsStateWithLifecycle()
                val googlePicked by graph.driveSource.picker.files.collectAsStateWithLifecycle()
                val driveFolders by graph.driveSource.trees.collectAsStateWithLifecycle()
                if (BuildConfig.DRIVE_FULL_ACCESS && !driveSignedIn) MusicLoginCard(graph, source.id)
                DrivePickerCard(graph, drivePicked, googlePicked.isNotEmpty(), driveFolders)
                false to "gd/$driveSignedIn/${drivePicked.size}/${googlePicked.size}/${driveFolders.size}"
            }
            else -> false to source.id.name
        }
        if (needsLogin) MusicLoginCard(graph, source.id)
        SourceTab(
            graph, source, search,
            refreshKey = refreshKey,
            siblings = sources, pendingQuery = pendingQuery, onPendingConsumed = { pendingQuery = null },
            onSearchIn = { s, q -> onSelect(s.id); pendingQuery = q }, onSwipe = onSwipe,
        )
    }
}

/**
 * Google Drive without the Drive app: Google's own Drive picker (drive.file, the app sees only what
 * the user picks) is the main way; the system file picker, which lists Drive only when the Drive app
 * is installed, stays as the alternative.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrivePickerCard(
    graph: AppGraph,
    picked: List<app.pitstop.video.core.VideoItem>,
    hasGooglePicked: Boolean,
    folders: List<app.pitstop.video.core.VideoItem>,
) {
    val hasFiles = picked.isNotEmpty() || folders.isNotEmpty()
    val drivePicker = graph.driveSource.picker
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        // Songs that lost access (over Android's 512-file limit) are reported by the card below.
        if (uris.isNotEmpty()) graph.driveSource.addPicked(uris)
    }
    // A whole folder at once: one grant covers every song in it (no tapping each file, no 512 limit).
    val folderPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            graph.driveSource.addTree(uri)
            message = I18n.s.driveFolderAdded to false
        }
    }
    // Songs added with the file picker whose access Android dropped (it keeps 512 per app).
    val lost = remember(picked) { graph.driveSource.withoutAccess().size }
    val googleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        scope.launch {
            message = runCatching { I18n.s.drivePickerAdded(drivePicker.completePick(res.data)) to false }
                .getOrElse {
                    // Closing the account chooser or the picker (Back, a tap outside it) isn't an error.
                    val cancelled = res.resultCode == android.app.Activity.RESULT_CANCELED ||
                        (it as? com.google.android.gms.common.api.ApiException)?.statusCode == com.google.android.gms.common.api.CommonStatusCodes.CANCELED
                    if (cancelled) null else I18n.s.drivePickerFailed(it.message) to true
                }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(MochiTheme.shapes.large)
            .background(MochiTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!hasFiles && !hasGooglePicked) Text(S.drivePickHint, style = MochiTheme.textStyles.bodySmall)
        // Both ways in on one line; wraps instead of truncating when the font is too large to fit.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tight = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            Button(contentPadding = tight, onClick = {
                scope.launch {
                    runCatching { drivePicker.beginPick() }
                        .onSuccess { googleLauncher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
                        .onFailure { message = I18n.s.drivePickerFailed(it.message) to true }
                }
            }) { Text(S.driveGooglePick, maxLines = 1) }
            OutlinedButton(contentPadding = tight, onClick = { folderPick.launch(null) }) { Text(S.driveAddFolder, maxLines = 1) }
            OutlinedButton(contentPadding = tight, onClick = { files.launch(arrayOf("audio/*")) }) { Text(S.driveAddSongs, maxLines = 1) }
        }
        if (lost > 0) {
            Text(I18n.s.filesNoAccess(lost), style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.error)
            var fixing by remember { mutableStateOf(false) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Songs that are also in an added folder: point playlists at the folder copies.
                if (folders.isNotEmpty()) Button(enabled = !fixing, onClick = {
                    fixing = true
                    scope.launch {
                        val n = runCatching { graph.driveSource.repairWithFolders(graph.playlists) }.getOrDefault(0)
                        message = I18n.s.repairedFromFolders(n) to false
                        fixing = false
                    }
                }) { Text(if (fixing) S.loading else S.fixWithFolders, maxLines = 1) }
                TextButton(onClick = { graph.driveSource.removeWithoutAccess(); message = null }) { Text(S.removeNoAccess) }
            }
        }
        if (hasGooglePicked || hasFiles) TextButton(onClick = { drivePicker.clear(); graph.driveSource.clearPicked() }) { Text(S.driveClear) }
        message?.let { (text, error) ->
            Text(
                text, style = MochiTheme.textStyles.bodySmall,
                color = if (error) MochiTheme.colorScheme.error else MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Which service / source to browse: a scrollable row of chips under the Video / Music switch, with the
 * icon that shows and hides its search field at the end ([search] null: it has no search).
 */
@Composable
internal fun SourceChips(labels: List<String>, selected: Int, search: SearchState?, onSelect: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    if (picking) PlatformPickerDialog { picking = false }
    Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        MochiTabRow(
            labels.toImmutableList(), selected, onSelect, Modifier.weight(1f), scrollable = true,
            colors = MochiTabBarDefaults.colors(selectedContent = MochiTheme.colorScheme.onSurface, indicator = MochiTheme.colorScheme.primary),
        )
        // Choose which platforms this bar shows.
        IconButton(onClick = { picking = true }) { AppIcon(R.drawable.ic_tune, S.choosePlatforms, tint = MochiTheme.colorScheme.onSurfaceVariant) }
        // With the bar at the bottom, its search button does this.
        if (search != null && !LocalBottomNav.current) IconButton(onClick = search::toggle) {
            AppIcon(
                R.drawable.ic_search, S.search,
                tint = if (search.open || search.active != null) MochiTheme.colorScheme.primary else MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The login portal for one music service: a one-line banner that opens the Settings sign-in
 * section in place, so the song list keeps its room on small screens.
 */
@Composable
private fun MusicLoginCard(graph: AppGraph, id: SourceId) {
    var open by rememberSaveable(id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!open) {
            MochiSurface(Modifier.fillMaxWidth(), onClick = { open = true }, shape = MochiTheme.shapes.large, color = MochiTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(S.signInFor, style = MochiTheme.textStyles.subhead, color = MochiTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(S.signIn, style = MochiTheme.textStyles.labelLarge, color = MochiTheme.colorScheme.primary)
                }
            }
            return@Column
        }
        when (id) {
            SourceId.NETEASE -> NeteaseSection(graph)
            SourceId.GDRIVE -> DriveSection(graph)
            SourceId.YT_MUSIC -> {
                Hint(S.ytMusicSignedOut)
                YouTubeSection(graph)
            }
            SourceId.BILI_MUSIC -> {
                Hint(S.biliMusicLogin)
                BilibiliSection(graph)
            }
            else -> Unit
        }
    }
}

/** Where a song is, followed while it plays. */
private class SongPlace(val fraction: Float, val position: Long, val duration: Long, val onDrag: (Float) -> Unit, val onDrop: () -> Unit)

@Composable
private fun rememberSongPlace(graph: AppGraph, item: app.pitstop.video.core.VideoItem): SongPlace {
    // Reset with the song, so the last one's time doesn't show for a moment.
    var position by remember(item) { mutableLongStateOf(0L) }
    var duration by remember(item) { mutableLongStateOf(0L) }
    var dragging by remember(item) { mutableStateOf<Float?>(null) }
    LaunchedEffect(item) {
        while (true) {
            position = graph.hub.player.currentPosition.coerceAtLeast(0)
            duration = graph.hub.player.duration.takeIf { it > 0 } ?: 0
            delay(250)
        }
    }
    return SongPlace(
        (dragging ?: if (duration > 0) position.toFloat() / duration else 0f).coerceIn(0f, 1f), dragging?.let { (it * duration).toLong() } ?: position, duration,
        onDrag = { dragging = it },
        onDrop = {
            dragging?.let {
                graph.hub.seekToFraction(it)
                // Show the new spot now instead of jumping back until the next update.
                position = (it * duration).toLong()
            }
            dragging = null
        },
    )
}

@Composable
private fun SongSeekBar(graph: AppGraph, item: app.pitstop.video.core.VideoItem) {
    val at = rememberSongPlace(graph, item)
    val quiet = MochiTheme.colorScheme.onSurfaceVariant
    MochiSlider(at.fraction, at.onDrag, Modifier.fillMaxWidth(), enabled = at.duration > 0, onValueChangeFinished = at.onDrop, colors = ui.feice.mochi.basic.MochiSliderDefaults.colors(thumb = MochiTheme.colorScheme.primary))
    Row(Modifier.fillMaxWidth()) {
        Text(formatDuration(at.position / 1000).ifEmpty { "0:00" }, style = MochiTheme.textStyles.labelMedium, color = quiet)
        Spacer(Modifier.weight(1f))
        Text(formatDuration(at.duration / 1000), style = MochiTheme.textStyles.labelMedium, color = quiet)
    }
}

@Composable
private fun Cover(graph: AppGraph, item: app.pitstop.video.core.VideoItem, modifier: Modifier) {
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item, 800) }
    Box(modifier.background(MochiTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: AppIcon(R.drawable.ic_music, null, Modifier.size(40.dp), tint = MochiTheme.colorScheme.onSurfaceVariant)
    }
}

/** A song on the player page: the cover first, then its name, then the seek bar. */
@Composable
internal fun SongStage(graph: AppGraph, onCover: Modifier = Modifier) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val item = s.current ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(onCover.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Cover(graph, item, Modifier.widthIn(max = 300.dp).fillMaxWidth(0.82f).aspectRatio(1f).clip(MochiTheme.shapes.extraLarge))
            Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(
                    listOfNotNull(item.author, S.sourceName(item.source)).joinToString(" · "), Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MochiTheme.textStyles.bodyLarge, color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SongSeekBar(graph, item)
    }
}

/** Now Playing for songs where there is less room: cover, title, artist and a seek bar. [onCover]: gestures on the cover and the title. */
@Composable
fun MusicStage(graph: AppGraph, modifier: Modifier = Modifier, onCover: Modifier = Modifier) {
    val s by graph.hub.state.collectAsStateWithLifecycle()
    val item = s.current ?: return
    Box(modifier.clip(MochiTheme.shapes.extraLarge).background(MochiTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)) {
            Row(onCover.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Cover(graph, item, Modifier.size(112.dp).clip(MochiTheme.shapes.large))
                Spacer(Modifier.size(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    item.author?.let { Text(it, maxLines = 1, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant) }
                    Text(S.sourceName(item.source), style = MochiTheme.textStyles.labelSmall, color = MochiTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            SongSeekBar(graph, item)
        }
    }
}
