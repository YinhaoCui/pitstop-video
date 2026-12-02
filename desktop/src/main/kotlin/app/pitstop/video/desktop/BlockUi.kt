package app.pitstop.video.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.Category
import app.pitstop.video.core.Creator
import app.pitstop.video.core.S
import app.pitstop.video.core.I18n
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.blockTarget
import app.pitstop.video.core.blockedVideo
import kotlinx.coroutines.launch

/** The block dialogs opened from menus anywhere in the window ([AppState.blocking], [AppState.pickingCategories]). */
@Composable
fun BlockHost(app: AppState) {
    app.blocking?.let { item -> BlockDialog(app, item) { app.blocking = null } }
    app.pickingCategories?.let { source -> CategoryBlockDialog(app, source) { app.pickingCategories = null } }
}

private sealed interface Choice {
    data class Of(val creator: Creator) : Choice
    data class Video(val item: VideoItem) : Choice
    data class InCategory(val category: Category) : Choice
}

/** What to block about [item]: its creator, the video itself or its category (own, then parent), or pick categories. */
@Composable
private fun BlockDialog(app: AppState, item: VideoItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val source = app.graph.source(item.source)
    val who = source.blockTarget(item)
    val categories by produceState(emptyList<Category>(), item) {
        value = runCatching { source.blockableCategories(item) }.getOrDefault(emptyList())
    }
    val choices = buildList {
        who?.let { add(Choice.Of(it)) }
        if (blockedVideo(item) != null) add(Choice.Video(item))
        categories.filter { it.title.isNotBlank() }.forEach { add(Choice.InCategory(it)) }
    }
    var picked by remember { mutableStateOf<Choice?>(null) }
    val chosen = picked ?: choices.firstOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.blockWhat) },
        text = {
            Column {
                choices.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { picked = c }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = c == chosen, onClick = { picked = c })
                        Text(
                            when (c) {
                                is Choice.Of -> S.blockCreatorNamed(c.creator.name)
                                is Choice.Video -> S.blockThisVideo
                                is Choice.InCategory -> S.blockCategoryNamed(c.category.title)
                            },
                        )
                    }
                }
                if (source.blocksCategories) TextButton(onClick = { onDismiss(); app.pickingCategories = source }) { Text(S.blockMoreCategories) }
                Spacer(Modifier.padding(top = 4.dp))
                Text(S.blockItemText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = chosen != null, onClick = {
                val c = chosen ?: return@TextButton
                scope.launch {
                    when (c) {
                        is Choice.Of -> app.block(c.creator)
                        is Choice.Video -> blockedVideo(c.item)?.let(app::blockVideo)
                        is Choice.InCategory -> app.blockCategory(
                            runCatching { source.categoryBlock(c.category) }.getOrElse { BlockedCategory.of(source.id, c.category) },
                        )
                    }
                    onDismiss()
                }
            }) { Text(S.blockAction) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

/** Every category of [source], ticked when blocked; ticking blocks it (a parent with what's under it). */
@Composable
private fun CategoryBlockDialog(app: AppState, source: VideoSource, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rules by Blocklist.rules.collectAsState()
    val all by produceState<List<Category>?>(null, source) { value = runCatching { source.categories() }.getOrDefault(emptyList()) }
    suspend fun toggle(c: Category, blocked: Boolean) {
        if (blocked) Blocklist.unblock(BlockedCategory.of(source.id, c))
        else app.blockCategory(runCatching { source.categoryBlock(c) }.getOrElse { BlockedCategory.of(source.id, c) }, quiet = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.blockCategoriesOf(source.displayName)) },
        text = {
            Column {
                Text(S.blockCategoriesHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val list = all
                when {
                    list == null -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
                    list.isEmpty() -> Text(S.noCategories, Modifier.padding(top = 12.dp))
                    else -> LazyColumn(Modifier.heightIn(max = 460.dp)) {
                        var lastGroup: String? = null
                        list.forEach { c ->
                            if (c.group != null && c.group != lastGroup) {
                                lastGroup = c.group
                                item(key = "g:${c.group}") {
                                    Text(c.group, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            item(key = "c:${c.key}") {
                                val blocked = rules.categories.any { it.key == c.key && BlockMatcher.platform(it.source) == BlockMatcher.platform(source.id) }
                                Row(Modifier.fillMaxWidth().clickable { scope.launch { toggle(c, blocked) } }, verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = blocked, onCheckedChange = { scope.launch { toggle(c, blocked) } })
                                    Text(c.title)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(S.done) } },
    )
}

/** Settings: everything blocked (creators, videos, categories) with Unblock, and each platform's category list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockedList(app: AppState) {
    val rules by Blocklist.rules.collectAsState()
    if (rules.isEmpty) Text(S.noBlockedCreators, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    @Composable
    fun Entry(title: String, sub: String, onUnblock: () -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onUnblock) { Text(S.unblock) }
        }
    }
    @Composable
    fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (rules.creators.isNotEmpty()) {
        Heading(S.blockedCreatorsHeading)
        rules.creators.forEach { c -> Entry(c.name, S.sourceName(c.source)) { app.unblock(c) } }
    }
    if (rules.videos.isNotEmpty()) {
        Heading(S.blockedVideosHeading)
        rules.videos.forEach { v -> Entry(v.title, S.sourceName(v.source)) { Blocklist.unblock(v); app.toast(I18n.s.unblockedName(v.title)) } }
    }
    if (rules.categories.isNotEmpty()) {
        Heading(S.blockedCategoriesHeading)
        rules.categories.forEach { c -> Entry(c.title, S.sourceName(c.source)) { Blocklist.unblock(c); app.toast(I18n.s.unblockedName(c.title)) } }
    }
    val withCategories = remember { app.graph.sources.filter { it.blocksCategories } }
    if (withCategories.isNotEmpty()) {
        Heading(S.blockCategoriesButton)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            withCategories.forEach { src -> OutlinedButton(onClick = { app.pickingCategories = src }) { Text(src.displayName) } }
        }
    }
}
