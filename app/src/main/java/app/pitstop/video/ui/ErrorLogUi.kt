package app.pitstop.video.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(S.errorLog, style = MaterialTheme.typography.titleMedium)
        Text(S.errorLogText, style = MaterialTheme.typography.bodySmall)
        Text(if (entries.isEmpty()) S.errorLogEmpty else S.errorLogCount(entries.size), style = MaterialTheme.typography.bodyMedium)
        if (entries.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { open = true }) { Text(S.errorLogView) }
            OutlinedButton(onClick = share) { Text(S.errorLogShare) }
            TextButton(onClick = ErrorLog::clear) { Text(S.clearHistory) }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(S.errorLog) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(entries) { ErrorRow(it) }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(S.close) } },
        dismissButton = { TextButton(onClick = share) { Text(S.errorLogShare) } },
    )
}

@Composable
private fun ErrorRow(e: ErrorEntry) {
    Column {
        Text("${ErrorLog.formatTime(e.atMs)} · ${e.where} · ${e.action}", style = MaterialTheme.typography.labelMedium)
        Text(e.message, style = MaterialTheme.typography.bodySmall)
    }
}
