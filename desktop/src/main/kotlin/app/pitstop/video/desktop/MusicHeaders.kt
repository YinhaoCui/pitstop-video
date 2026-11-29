package app.pitstop.video.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager

/** Platform names, with the desktop's own name for local music. */
@Composable
fun desktopSourceName(id: SourceId): String = if (id == SourceId.LOCAL_MUSIC) S.onThisComputer else S.sourceName(id)

/** The system folder chooser (Swing, in the system look). Null when cancelled. */
fun chooseFolder(): File? {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = I18n.s.driveAddFolder
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** Folder and account controls above the lists of "On this computer" and "Google Drive". */
@Composable
fun SourceHeader(app: AppState, tab: Tab, source: VideoSource) {
    when (source) {
        is ComputerMusicSource -> FolderHeader(app, tab, source, source.folders, emptyText = S.musicFoldersEmpty)
        is DesktopDriveSource -> DriveHeader(app, tab, source)
        else -> {}
    }
}

@Composable
private fun FolderHeader(app: AppState, tab: Tab, source: VideoSource, list: FolderList, emptyText: String, detected: File? = null) {
    val folders by list.folders.collectAsState()
    fun refresh() = app.selectSource(tab, source)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (folders.isEmpty() && detected == null) Text(emptyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip(
                onClick = { chooseFolder()?.let { list.add(it); refresh() } },
                label = { Text(S.driveAddFolder) },
                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, Modifier.size(18.dp)) },
            )
            detected?.let { AssistChip(onClick = {}, label = { Text(it.path) }) }
            folders.forEach { f ->
                // Clicking a folder chip removes it (the × says so).
                InputChip(
                    selected = false,
                    onClick = { list.remove(f); refresh() },
                    label = { Text(f.name.ifEmpty { f.path }) },
                    trailingIcon = { Icon(Icons.Default.Close, S.removeFolder, Modifier.size(16.dp)) },
                )
            }
        }
    }
}

@Composable
private fun DriveHeader(app: AppState, tab: Tab, source: DesktopDriveSource) {
    val cloud = source.cloud
    val signedIn by cloud.signedIn.collectAsState()
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.toast((e as? UserFacingException)?.message ?: I18n.s.googleFailed(e.message))
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(if (signedIn) S.driveSignedIn else S.driveSignedOut, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                !GoogleConfig.configured -> Text(S.googleNotConfigured, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                !signedIn -> Button(enabled = !busy, onClick = { run { app.toast(I18n.s.finishInBrowser); cloud.signIn(); app.selectSource(tab, source) } }) { Text(S.googleSignIn) }
                else -> {
                    Button(enabled = !busy, onClick = {
                        run {
                            app.toast(I18n.s.finishInBrowser)
                            val n = cloud.pick()
                            app.toast(I18n.s.drivePickerAdded(n))
                            app.openFeedKey(tab, source, DesktopDriveSource.PICKED_FEED)
                        }
                    }) { Text(S.driveGooglePick) }
                    OutlinedButton(onClick = { cloud.clearPicked(); app.selectSource(tab, source) }) { Text(S.driveClear) }
                    TextButton(onClick = { cloud.signOut(); app.selectSource(tab, source) }) { Text(S.signOutDrive) }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.width(1.dp))
        if (source.detected == null) Text(S.driveSyncMissing, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FolderHeader(app, tab, source, source.folders, emptyText = "", detected = source.detected)
}
