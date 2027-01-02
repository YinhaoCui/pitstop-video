package app.pitstop.video.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.BuildConfig
import app.pitstop.video.core.ErrorEntry
import app.pitstop.video.core.ErrorLog
import app.pitstop.video.core.S

/** Settings → Updates & about: what failed, on this device only, to look at or to share in a report. */
@Composable
fun ErrorLogSection() {
    val entries by ErrorLog.entries.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val share = {
        val about = "Pitstop Video ${BuildConfig.VERSION_NAME} (${if (BuildConfig.NAV_ROUTE) "mirror" else "parked"}), " +
            "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ErrorLog.asText(entries, about))
        runCatching { context.startActivity(Intent.createChooser(send, null)) }
        Unit
    }
    SettingsSection(footer = S.errorLogText) {
        MochiListRow(
            S.errorLog, subtitle = if (entries.isEmpty()) S.errorLogEmpty else S.errorLogCount(entries.size), chevron = entries.isNotEmpty(),
            onClick = if (entries.isEmpty()) null else ({ open = true }), colors = settingsColors(),
        )
    }
    if (open) AppListSheet(S.errorLog, { open = false }, action = { MochiButton(share, style = MochiButtonStyle.Tonal, minHeight = 40.dp) { Text(S.errorLogShare) } }) {
        items(entries) { ErrorRow(it) }
        item { MochiButton(ErrorLog::clear, Modifier.fillMaxWidth().padding(top = 12.dp), style = MochiButtonStyle.Outlined) { Text(S.clearHistory) } }
    }
}

@Composable
private fun ErrorRow(e: ErrorEntry) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(e.message, style = MochiTheme.textStyles.subhead)
        Hint("${ErrorLog.formatTime(e.atMs)} · ${e.where} · ${e.action}")
    }
}
