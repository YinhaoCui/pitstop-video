package app.pitstop.video.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.Settings
import app.pitstop.video.core.chapterAt
import app.pitstop.video.core.formatDuration
import app.pitstop.video.player.HubState
import app.pitstop.video.player.PlaybackSpeed
import app.pitstop.video.player.SleepChoice

/**
 * Under the phone player: the speed (videos and podcasts only), the sleep timer with the time left, and
 * the chapters (the one playing; tap to pick another). One row of chips that scrolls when narrow.
 */
@Composable
internal fun PlayerExtrasRow(graph: AppGraph, s: HubState) {
    if (s.current == null) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s.speedApplies) SpeedChip(graph)
        SleepChip(graph, s)
        // Chapter titles are text to read: not on a car screen while the car moves.
        if (s.chapters.isNotEmpty() && !s.lockedHere()) ChapterChip(graph, s)
    }
}

@Composable
private fun SpeedChip(graph: AppGraph) {
    val speed by Settings.playbackSpeed.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, label = { Text("${S.playbackSpeed} ${PlaybackSpeed.label(speed)}", maxLines = 1) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PlaybackSpeed.steps.forEach { v ->
                DropdownMenuItem(
                    text = { Text(PlaybackSpeed.label(v) + if (v == PlaybackSpeed.snap(speed)) "  ✓" else "") },
                    onClick = { open = false; graph.hub.setSpeed(v) },
                )
            }
        }
    }
}

@Composable
private fun SleepChip(graph: AppGraph, s: HubState) {
    val timer = s.sleep
    // The time left, counted down every second while the timer runs.
    val now by produceState(android.os.SystemClock.elapsedRealtime(), timer) {
        while (timer.untilMs != null) {
            value = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000)
        }
    }
    var open by remember { mutableStateOf(false) }
    val label = when {
        timer.atEnd -> S.sleepAtEnd
        timer.on -> timer.clock(now)?.let(S::sleepIn) ?: S.sleepTimer
        else -> S.sleepTimer
    }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text(label, maxLines = 1) },
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_schedule), null, Modifier.size(18.dp),
                    tint = if (timer.on) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current,
                )
            },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SleepChoice.entries.forEach { c ->
                DropdownMenuItem(
                    text = { Text(sleepChoiceLabel(c) + if (c == timer.choice) "  ✓" else "") },
                    onClick = { open = false; graph.hub.setSleepTimer(c) },
                )
            }
        }
    }
}

/** A sleep timer choice as the menus name it. */
internal fun sleepChoiceLabel(c: SleepChoice): String = when (c) {
    SleepChoice.OFF -> I18n.s.sleepOff
    SleepChoice.END_OF_ITEM -> I18n.s.sleepEndOfItem
    else -> I18n.s.sleepMinutes(c.minutes)
}

@Composable
private fun ChapterChip(graph: AppGraph, s: HubState) {
    val chapters = s.chapters
    // Which chapter plays, checked twice a second.
    val position by produceState(graph.hub.player.currentPosition, chapters) {
        while (true) {
            value = graph.hub.player.currentPosition
            kotlinx.coroutines.delay(500)
        }
    }
    val current = chapterAt(chapters, position)
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            label = {
                Text(
                    chapters.getOrNull(current)?.title ?: S.chapters, Modifier.widthIn(max = 220.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(painterResource(R.drawable.ic_list), S.chapters, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (current >= 0) Text(
                S.chapterOf(current + 1, chapters.size), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
            )
            chapters.forEachIndexed { i, c ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "${formatDuration(c.startMs / 1000).ifEmpty { "0:00" }}  ${c.title}" + if (i == current) "  ✓" else "",
                            Modifier.widthIn(max = 320.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { open = false; graph.hub.seekToChapter(i) },
                )
            }
        }
    }
}
