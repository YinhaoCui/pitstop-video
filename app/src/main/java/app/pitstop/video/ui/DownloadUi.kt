package app.pitstop.video.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.download.DownloadNames
import app.pitstop.video.download.DownloadTask
import kotlinx.coroutines.launch

/** Videos offer a resolution or sound only; songs and local files are downloaded as they are. */
private fun qualityChoices(item: VideoItem): List<VideoQuality> =
    if (item.source.music || item.source == SourceId.LOCAL) emptyList()
    else listOf(VideoQuality.AUTO, VideoQuality.P720, VideoQuality.P480, VideoQuality.P360, VideoQuality.AUDIO)

/**
 * Download one video or song: pick a format, then where to save it (this phone, Google Drive, or
 * both). Drive asks for `drive.file` access the first time.
 */
@Composable
fun DownloadDialog(graph: AppGraph, item: VideoItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloads = graph.downloads
    val choices = remember(item) { qualityChoices(item) }
    var quality by rememberSaveable { mutableStateOf(if (choices.isEmpty()) VideoQuality.AUDIO else VideoQuality.P720) }
    val local = item.source == SourceId.LOCAL || item.source == SourceId.LOCAL_MUSIC
    var toPhone by rememberSaveable { mutableStateOf(!local) }
    var toDrive by rememberSaveable { mutableStateOf(local) }
    var error by remember { mutableStateOf<String?>(null) }

    var started by remember { mutableStateOf(false) }
    fun start() {
        downloads.enqueue(item, quality, toPhone, toDrive)
        android.widget.Toast.makeText(context, I18n.s.downloadStarted, android.widget.Toast.LENGTH_SHORT).show()
        started = true
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        runCatching { downloads.drive.account.completeSignIn(res.data) }
        if (downloads.drive.account.signedIn.value) start() else error = I18n.s.driveUploadSignIn
    }

    AppSheet(S.downloadTitle, onDismiss) { close ->
        LaunchedEffect(started) { if (started) close() }
        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge)
        if (choices.isNotEmpty()) SettingsSection(header = S.downloadFormat) {
            choices.forEach { q ->
                MochiListRow(
                    if (q == VideoQuality.AUDIO) S.downloadAudioOnly else S.downloadVideoP(q.maxHeight), onClick = { quality = q },
                    checked = quality == q, selected = quality == q, role = Role.RadioButton, colors = settingsColors(),
                )
            }
        }
        SettingsSection(header = S.downloadSaveTo) {
            if (!local) {
                CheckRow(S.downloadToPhoneOnly, toPhone) { toPhone = it }
                if (toPhone) PhoneFolderRow(graph, Modifier.padding(start = 16.dp, end = 8.dp))
            }
            CheckRow(S.downloadToDriveOnly, toDrive) { toDrive = it }
            if (toDrive) DriveFolderRow(graph, Modifier.padding(start = 16.dp, end = 8.dp))
        }
        error?.let { Hint(it, color = MochiTheme.colorScheme.error) }
        Button(enabled = toPhone || toDrive, modifier = Modifier.fillMaxWidth(), onClick = {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            if (!toDrive) { start(); return@Button }
            scope.launch {
                runCatching { downloads.drive.account.beginSignIn() }
                    .onSuccess { pi ->
                        if (pi == null) start() else driveConsent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    }
                    .onFailure { error = I18n.s.googleFailed(it.message) }
            }
        }) { Text(S.downloadStart) }
    }
}

/** Where phone downloads go (Download/Pitstop or a folder from the system picker), with Change / Default. */
@Composable
fun PhoneFolderRow(graph: AppGraph, modifier: Modifier = Modifier, title: String? = null) {
    val downloads = graph.downloads
    val folder by downloads.phoneFolder.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching { downloads.setPhoneFolder(uri) }.onFailure { error = it.message }
    }
    FolderRow(
        title = title,
        name = folder?.name ?: S.downloadPhoneDefault, isDefault = folder == null, error = error, modifier = modifier,
        onChange = { error = null; pick.launch(null) }, onDefault = { downloads.setPhoneFolder(null) },
    )
}

/** Where Drive uploads go (the app's Pitstop folder, or a folder picked in Google's Drive picker). */
@Composable
fun DriveFolderRow(graph: AppGraph, modifier: Modifier = Modifier, title: String? = null) {
    val drive = graph.downloads.drive
    val folder by drive.chosenFolder.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        scope.launch {
            runCatching { drive.completePickFolder(res.data) }
                .onSuccess { if (!it) error = I18n.s.drivePickAFolder }
                .onFailure { error = it.message }
        }
    }
    FolderRow(
        title = title,
        name = folder?.name ?: S.downloadDriveDefault, isDefault = folder == null, error = error, modifier = modifier,
        onChange = {
            error = null
            scope.launch {
                runCatching { drive.beginPickFolder() }
                    .onSuccess { pick.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
                    .onFailure { error = I18n.s.googleFailed(it.message) }
            }
        },
        onDefault = { drive.setFolder(null) },
    )
}

/** [title]: a row of the settings; without it, the line under a choice of the download panel. */
@Composable
private fun FolderRow(
    title: String?, name: String, isDefault: Boolean, error: String?, modifier: Modifier,
    onChange: () -> Unit, onDefault: () -> Unit,
) {
    if (title != null) {
        MochiListRow(title, subtitle = error ?: name, onClick = onChange, chevron = true, colors = settingsColors())
        if (!isDefault) MochiListButton(S.downloadDefaultFolder, onClick = onDefault, colors = settingsColors())
        return
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint(S.downloadFolder(name), Modifier.weight(1f))
            MochiButton(onChange, style = MochiButtonStyle.Text, minHeight = 40.dp) { Text(S.downloadChangeFolder) }
            if (!isDefault) MochiButton(onDefault, style = MochiButtonStyle.Text, minHeight = 40.dp) { Text(S.downloadDefaultFolder) }
        }
        error?.let { Hint(it, color = MochiTheme.colorScheme.error) }
    }
}

/** Settings → Downloads: what runs or failed on top, then the folders, then what has finished. */
@Composable
internal fun DownloadsSection(graph: AppGraph) {
    val tasks by graph.downloads.tasks.collectAsStateWithLifecycle()
    // What is running, or failed and may be retried, stays in view; the rest is one row.
    val (done, current) = tasks.asReversed().partition { it.stage == DownloadTask.Stage.DONE || it.stage == DownloadTask.Stage.CANCELLED }
    if (current.isNotEmpty()) SettingsSection(header = S.downloads) { current.forEach { DownloadTaskRow(graph, it) } }
    SettingsSection(header = S.downloadFolders, footer = if (tasks.isEmpty()) S.downloadNothing else null) {
        PhoneFolderRow(graph, title = S.downloadToPhoneOnly)
        DriveFolderRow(graph, title = S.downloadToDriveOnly)
    }
    if (tasks.any { it.finished }) SettingsSection {
        if (done.isNotEmpty()) ExpandRow(S.downloadsFinished, S.downloadsFinishedCount(done.size)) { done.forEach { DownloadTaskRow(graph, it) } }
        MochiListButton(S.downloadClearFinished, onClick = graph.downloads::clearFinished, colors = settingsColors())
    }
}

@Composable
private fun DownloadTaskRow(graph: AppGraph, t: DownloadTask) = SettingsBlock {
    val context = LocalContext.current
    val running = !t.finished && t.stage != DownloadTask.Stage.QUEUED
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(t.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.body)
            val where = listOfNotNull(if (t.toPhone) S.downloadPhoneShort else null, if (t.toDrive) S.googleDrive else null).joinToString(" + ")
            Hint(
                listOfNotNull(I18n.s.downloadStage(t.stage), t.error, where).joinToString(" · "),
                color = if (t.stage == DownloadTask.Stage.FAILED) MochiTheme.colorScheme.error else MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (running && t.progress >= 0) Text("${(t.progress * 100).toInt()}%", Modifier.padding(start = 12.dp), style = MochiTheme.textStyles.titleLarge)
        val saved = t.savedUri
        @Composable
        fun Act(label: String, onClick: () -> Unit) = MochiButton(onClick, Modifier.padding(start = 8.dp), style = MochiButtonStyle.Tonal, minHeight = 36.dp) { Text(label, maxLines = 1) }
        if (!t.finished) Act(S.cancel) { graph.downloads.cancel(t.id) }
        if (t.stage == DownloadTask.Stage.FAILED || t.stage == DownloadTask.Stage.CANCELLED) Act(S.retry) { graph.downloads.retry(t.id) }
        if (t.stage == DownloadTask.Stage.DONE && saved != null) Act(S.downloadOpen) {
            val ext = t.fileName?.substringAfterLast('.', "").orEmpty()
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(saved), DownloadNames.mimeFor(ext))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
    if (running) { if (t.progress < 0) MochiProgressBar(Modifier.fillMaxWidth()) else MochiProgressBar(t.progress, Modifier.fillMaxWidth()) }
}
