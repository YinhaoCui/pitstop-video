package app.pitstop.video.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.S
import app.pitstop.video.core.Settings
import java.time.LocalDate

/**
 * What was played, newest first, under a heading per day. Tap plays the item, where it was left for long
 * videos (the bar under the platform shows how far); a swipe to the side takes one out (with Undo), Clear empties it (asks first).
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
    val removed = remember { RemovedRows() }
    val days = remember(entries) { HistoryRules.byDay(entries) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { confirmClear = true }, enabled = entries.isNotEmpty()) { Text(S.clearHistory) }
            if (entries.isNotEmpty()) SwipeHint()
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
                    val remove = { graph.history.remove(e.item); removed.add(e.item.title) { graph.history.putBack(e) } }
                    SwipeAway(enabled = true, onRemove = remove) { VideoRow(
                        graph, e.item, onClick = { graph.hub.playQueue(listOf(e.item)) }, modifier = Modifier.removeAction(S.remove, onRemove = remove),
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            PlatformBadge(S.sourceName(e.item.source))
                            val at = e.positionMs
                            val length = e.durationMs
                            if (at != null && length != null && length > 0) LinearProgressIndicator(
                                progress = { (at.toFloat() / length).coerceIn(0f, 1f) },
                                modifier = Modifier.padding(top = 6.dp).width(56.dp),
                            )
                        }
                    } }
                }
            }
        }
    }
    UndoBar(removed.titles, removed::undo, removed::forget, Modifier.align(Alignment.BottomCenter))
    }
}

/** How a row is taken out, where nothing else shows it. */
@Composable
internal fun SwipeHint() = Text(
    S.swipeToRemoveHint, Modifier.padding(horizontal = 12.dp),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Settings → Playback: record Recently played (and resume places) or not. Off keeps what is there; the history page empties it. */
@Composable
fun HistorySettingsSection() {
    val on by Settings.historyEnabled.collectAsStateWithLifecycle()
    SwitchRow(S.libraryRecent, S.historySettingText, on, Settings::setHistoryEnabled)
}
