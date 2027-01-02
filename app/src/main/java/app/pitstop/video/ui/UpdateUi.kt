package app.pitstop.video.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.padding
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.theme.MochiTheme
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.BuildConfig
import app.pitstop.video.core.AppRelease
import app.pitstop.video.core.S
import app.pitstop.video.update.AppUpdater.State
import app.pitstop.video.update.PlayInstall

/** Settings → App updates: installed version, check button, and the download / install progress. */
@Composable
fun UpdateSection(graph: AppGraph, inDialog: Boolean = false) {
    val updater = graph.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val auto by updater.autoCheck.collectAsStateWithLifecycle()
    val beta by updater.beta.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Mirror Video installs through Shizuku only; looked at again on resume (the user may just have started it).
    var canInstall by remember { mutableStateOf(updater.canInstall) }
    // Back from "Install unknown apps": carry on if it was allowed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { updater.resumeAfterPermission(); canInstall = updater.canInstall }

    @Composable
    fun Status(onHero: Boolean) {
        val quiet = if (onHero) Color.White.copy(alpha = 0.72f) else MochiTheme.colorScheme.onSurfaceVariant
        when (val s = state) {
            State.Idle -> Unit
            State.Checking -> Hint(S.checkingUpdates, color = quiet)
            State.UpToDate -> Hint(S.upToDate, color = quiet)
            is State.Available -> ReleaseInfo(s.release, quiet)
            is State.Downloading -> {
                Hint(S.downloadingUpdate(s.progress?.let { (it * 100).toInt() }), color = quiet)
                val bar = if (onHero) Color.White else MochiTheme.colorScheme.primary
                if (s.progress != null) MochiProgressBar(s.progress, Modifier.fillMaxWidth(), color = bar) else MochiProgressBar(Modifier.fillMaxWidth(), color = bar)
            }
            is State.Installing -> Hint(S.installingUpdate, color = quiet)
            is State.NeedsPermission -> Hint(S.updatePermission, color = quiet)
            is State.Failed -> Hint(s.message, color = if (onHero) Sakura.PinkLight else MochiTheme.colorScheme.error)
        }
    }
    @Composable
    fun Main(label: String, onClick: () -> Unit) = MochiButton(onClick) { Text(label, maxLines = 1) }
    @Composable
    fun Second(label: String, enabled: Boolean = true, onClick: () -> Unit) = MochiButton(onClick, enabled = enabled, style = MochiButtonStyle.Tonal) { Text(label, maxLines = 1) }

    Column(verticalArrangement = Arrangement.spacedBy(if (inDialog) 10.dp else 16.dp)) {
        if (inDialog) {
            Hint(S.installedVersion(updater.currentVersion))
            Status(onHero = false)
        } else SettingsHero(onClick = rememberVersionTaps()) {
            Text(S.appName, style = MochiTheme.textStyles.footnote, color = Color.White.copy(alpha = 0.72f))
            Text(updater.currentVersion, style = MochiTheme.textStyles.displaySmall.copy(fontWeight = FontWeight.Bold))
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Status(onHero = true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val busy = state is State.Checking || state is State.Downloading
            val release = when (val s = state) {
                is State.Available -> s.release
                is State.Installing -> s.release
                is State.Failed -> s.release
                else -> null
            }
            when {
                state is State.NeedsPermission -> {
                    Main(S.openSettings) { runCatching { context.startActivity(updater.permissionIntent()) } }
                    Second(S.continueLabel, onClick = updater::resumeAfterPermission)
                }
                // Mirror Video without Shizuku: installing here would hide it from Android Auto.
                release != null && !canInstall -> Main(S.releasePage) { openPage(context, release) }
                release != null -> {
                    Main(S.updateNow) { updater.start(release) }
                    Second(S.releasePage) { openPage(context, release) }
                }
                else -> Second(S.checkForUpdates, enabled = !busy, onClick = updater::startCheck)
            }
        }
        if (!canInstall && state is State.Available) Hint(S.mirrorUpdateHow)
        if (!inDialog) {
            if (BuildConfig.NAV_ROUTE) CarSetup(canInstall, onFix = updater::startRepair)
            SettingsSection(header = S.appUpdates) {
                SwitchRow(S.updateAuto, S.updateAutoText, auto, updater::setAutoCheck)
                SwitchRow(S.updateBeta, S.updateBetaText, beta, updater::setBeta)
            }
        }
    }
}

/** Mirror Video: whether Android Auto will list it (Play Store recorded as installer, see [PlayInstall]). */
@Composable
private fun CarSetup(canInstall: Boolean, onFix: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(PlayInstall.isRecordedAsPlay(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ready = PlayInstall.isRecordedAsPlay(context) }
    SettingsSection(header = S.carSetup) {
        SettingsBlock {
            if (ready) Text(S.carSetupReady, style = MochiTheme.textStyles.subhead, color = MochiTheme.colorScheme.primary)
            else {
                Text(S.carSetupNeeded, style = MochiTheme.textStyles.subhead)
                if (canInstall) MochiButton(onFix, style = MochiButtonStyle.Tonal) { Text(S.carSetupFix) }
            }
        }
    }
}

@Composable
private fun ReleaseInfo(release: AppRelease, quiet: Color) {
    Text(S.updateAvailable(release.version), style = MochiTheme.textStyles.titleMedium)
    if (release.notes.isNotBlank()) Text(release.notes, style = MochiTheme.textStyles.footnote, color = quiet, maxLines = 8, overflow = TextOverflow.Ellipsis)
}

/**
 * The launch check (at most once a day, Settings → App updates → Check automatically): offers a new
 * version in a dialog. "Later" doesn't offer that version again; Settings still shows it.
 */
@Composable
fun UpdatePrompt(graph: AppGraph) {
    // Phone only: never a dialog on the car screen.
    if (LocalCarInstance.current) return
    val updater = graph.updater
    var offer by remember { mutableStateOf<AppRelease?>(null) }
    LaunchedEffect(Unit) { offer = updater.checkIfDue() }
    val release = offer ?: return
    val state by updater.state.collectAsStateWithLifecycle()
    val started = state !is State.Available
    // The same view as Settings → App updates: download progress and the permission step show here too.
    AppSheet(S.updateTitle, { offer = null }) { close ->
        UpdateSection(graph, inDialog = true)
        if (!started) MochiButton({ updater.skip(release); close() }, style = MochiButtonStyle.Text) { Text(S.later) }
    }
}

private fun openPage(context: android.content.Context, release: AppRelease) {
    val url = release.pageUrl.ifEmpty { return }
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
