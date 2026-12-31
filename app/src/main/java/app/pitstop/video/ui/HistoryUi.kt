package app.pitstop.video.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.S
import app.pitstop.video.core.Settings
import java.time.LocalDate

/**
 * What was played, newest first, under a heading per day. Tap plays the item, where it was left for long
 * videos (the bar under the platform shows how far); the bin takes one out, Clear empties it (asks first).
 */
@Composable
fun HistoryList(graph: AppGraph, entries: List<HistoryEntry>) {
    val enabled by Settings.historyEnabled.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(S.clearHistoryConfirm(entries.size)) },
        confirmButton = { TextButton(onClick = { graph.history.clear(); confirmClear = false }) { Text(S.clearHistory) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(S.cancel) } },
    )
    val days = remember(entries) { HistoryRules.byDay(entries) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { confirmClear = true }, enabled = entries.isNotEmpty()) { Text(S.clearHistory) }
        }
        if (!enabled) Text(S.historyOffNote, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        if (entries.isEmpty()) Text(S.historyEmpty, Modifier.padding(24.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            days.forEach { (day, played) ->
                item(key = "day:$day") {
                    Text(
                        S.historyDay(day, LocalDate.now()), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(played, key = { "${it.item.source}:${it.item.id}:${it.item.part}" }) { e ->
                    VideoRow(graph, e.item, onClick = { graph.hub.playQueue(listOf(e.item)) }) {
                        Column(horizontalAlignment = Alignment.End) {
                            PlatformBadge(S.sourceName(e.item.source))
                            val at = e.positionMs
                            val length = e.durationMs
                            if (at != null && length != null && length > 0) LinearProgressIndicator(
                                progress = { (at.toFloat() / length).coerceIn(0f, 1f) },
                                modifier = Modifier.padding(top = 6.dp).width(56.dp),
                            )
                        }
                        IconButton(onClick = { graph.history.remove(e.item) }) {
                            Icon(painterResource(R.drawable.ic_delete), S.remove)
                        }
                    }
                }
            }
        }
    }
}

/** Settings → Playback: record Recently played (and resume places) or not, and empty it. Off keeps what is there. */
@Composable
fun HistorySettingsSection(graph: AppGraph) {
    val on by Settings.historyEnabled.collectAsStateWithLifecycle()
    val entries by graph.history.entries.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchRow(S.libraryRecent, S.historySettingText, on, Settings::setHistoryEnabled)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(S.backupHistory(entries.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { graph.history.clear() }, enabled = entries.isNotEmpty()) { Text(S.clearHistory) }
        }
    }
}
