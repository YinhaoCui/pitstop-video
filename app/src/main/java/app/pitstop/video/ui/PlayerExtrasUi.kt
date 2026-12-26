package app.pitstop.video.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.chapterAt
import app.pitstop.video.core.formatDuration
import app.pitstop.video.player.HubState
import app.pitstop.video.player.SleepChoice

/** Under the phone player: the video's comments and its chapters (the one playing; tap to pick another). */
@Composable
internal fun PlayerExtrasRow(graph: AppGraph, s: HubState) {
    val item = s.current ?: return
    // Text to read: not on a car screen while the car moves.
    if (s.lockedHere()) return
    val comments = remember(item.source) { graph.sources.any { it.id == item.source && it.supportsComments } }
    if (!comments && s.chapters.isEmpty()) return
    var reading by remember(item) { mutableStateOf(false) }
    if (reading) CommentsSheet(graph, item) { reading = false }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (comments) AssistChip(onClick = { reading = true }, label = { Text(S.comments, maxLines = 1) })
        if (s.chapters.isNotEmpty()) ChapterChip(graph, s)
    }
}

/** The sleep timer's time left, counted down every second; null while it is off. */
@Composable
internal fun sleepLeft(s: HubState): String? {
    val timer = s.sleep
    val now by produceState(android.os.SystemClock.elapsedRealtime(), timer) {
        while (timer.untilMs != null) {
            value = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000)
        }
    }
    return when {
        timer.atEnd -> S.sleepAtEndShort
        timer.on -> timer.clock(now)
        else -> null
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
