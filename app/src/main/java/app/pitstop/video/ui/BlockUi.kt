package app.pitstop.video.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.Category
import app.pitstop.video.core.Creator
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.blockTarget
import app.pitstop.video.core.blockedVideo
import kotlinx.coroutines.launch

/** One choice in [BlockDialog]. */
private sealed interface BlockChoice {
    data class Of(val creator: Creator) : BlockChoice
    data class Video(val item: VideoItem) : BlockChoice
    data class InCategory(val category: Category) : BlockChoice
}

/**
 * Asks what to block (拉黑) about [item]: its creator, the video itself or its category (the platform's
 * own and, where there is one, its parent), or opens the category list to pick any. Only [creator]
 * (a creator's page): just that creator.
 */
@Composable
internal fun BlockDialog(graph: AppGraph, item: VideoItem? = null, creator: Creator? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source = (item?.source ?: creator?.source)?.let(graph::source) ?: return onDismiss()
    val who = creator ?: item?.let(source::blockTarget)
    val categories by produceState(emptyList<Category>(), item) {
        value = item?.let { runCatching { source.blockableCategories(it) }.getOrDefault(emptyList()) }.orEmpty()
    }
    val choices = buildList {
        who?.let { add(BlockChoice.Of(it)) }
        item?.takeIf { blockedVideo(it) != null }?.let { add(BlockChoice.Video(it)) }
        categories.filter { it.title.isNotBlank() }.forEach { add(BlockChoice.InCategory(it)) }
    }
    var picked by remember { mutableStateOf<BlockChoice?>(null) }
    val chosen = picked ?: choices.firstOrNull()
    var typingWord by remember { mutableStateOf(false) }
    if (typingWord && item != null) {
        KeywordDialog(graph, item.title, onDismiss = onDismiss)
        return
    }
    var pickingCategories by remember { mutableStateOf(false) }
    if (pickingCategories) {
        CategoryBlockDialog(graph, source) { pickingCategories = false; onDismiss() }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null && who != null) S.blockTitle(who.name) else S.blockWhat) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (item != null) choices.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = c }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = c == chosen, onClick = { picked = c })
                        Text(
                            when (c) {
                                is BlockChoice.Of -> S.blockCreatorNamed(c.creator.name)
                                is BlockChoice.Video -> S.blockThisVideo
                                is BlockChoice.InCategory -> S.blockCategoryNamed(c.category.title)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                if (item != null) TextButton(onClick = { typingWord = true }) { Text(S.blockByKeyword) }
                if (item != null && source.blocksCategories) {
                    TextButton(onClick = { pickingCategories = true }) { Text(S.blockMoreCategories) }
                }
                Spacer(Modifier.padding(top = 4.dp))
                Text(S.blockItemText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = chosen != null, onClick = {
                val c = chosen ?: return@TextButton
                scope.launch {
                    val name = when (c) {
                        is BlockChoice.Of -> { graph.hub.blockCreator(c.creator); c.creator.name }
                        is BlockChoice.Video -> { blockedVideo(c.item)?.let(graph.hub::blockVideo); c.item.title }
                        is BlockChoice.InCategory -> {
                            graph.hub.blockCategory(runCatching { source.categoryBlock(c.category) }.getOrElse { BlockedCategory.of(source.id, c.category) })
                            c.category.title
                        }
                    }
                    android.widget.Toast.makeText(context, I18n.s.blockedName(name), android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }) { Text(S.blockAction) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

/** Every category of [source], ticked when blocked: ticking blocks it (a parent with what's under it). */
@Composable
internal fun CategoryBlockDialog(graph: AppGraph, source: VideoSource, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rules by Blocklist.rules.collectAsStateWithLifecycle()
    val all by produceState<List<Category>?>(null, source) { value = runCatching { source.categories() }.getOrDefault(emptyList()) }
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
                    else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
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
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        scope.launch { toggleCategory(graph, source, c, blocked) }
                                    },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = blocked, onCheckedChange = { scope.launch { toggleCategory(graph, source, c, blocked) } })
                                    Text(c.title, style = MaterialTheme.typography.bodyLarge)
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

private suspend fun toggleCategory(graph: AppGraph, source: VideoSource, c: Category, blocked: Boolean) {
    if (blocked) Blocklist.unblock(BlockedCategory.of(source.id, c))
    else graph.hub.blockCategory(runCatching { source.categoryBlock(c) }.getOrElse { BlockedCategory.of(source.id, c) })
}

/** A word to block, trimmed down from [title] (selected, so typing replaces it). */
@Composable
private fun KeywordDialog(graph: AppGraph, title: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var word by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(title, androidx.compose.ui.text.TextRange(0, title.length))) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.keywordAdd) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth())
                Text(S.keywordsHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = word.text.isNotBlank(), onClick = {
                graph.hub.blockKeyword(word.text)
                android.widget.Toast.makeText(context, I18n.s.blockedName(word.text.trim()), android.widget.Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text(S.blockAction) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

/** Settings → Blocked words: the words that hide a video by its title; tap one's x to take it out. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun KeywordSection(graph: AppGraph) {
    val words = Blocklist.rules.collectAsStateWithLifecycle().value.keywords
    var input by remember { mutableStateOf("") }
    fun add() {
        // Several at once, separated by commas or line breaks.
        input.split(',', '，', '、', '\n').filter { it.isNotBlank() }.forEach(graph.hub::blockKeyword)
        input = ""
    }
    Text(S.keywordsHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.OutlinedTextField(
            input, { input = it }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text(S.keywordAdd) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
        )
        TextButton(onClick = ::add, enabled = input.isNotBlank()) { Text(S.add) }
    }
    if (words.isEmpty()) Text(S.keywordNone, color = MaterialTheme.colorScheme.onSurfaceVariant)
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        words.forEach { w ->
            androidx.compose.material3.InputChip(
                selected = false, onClick = { Blocklist.unblockKeyword(w) }, label = { Text(w) },
                trailingIcon = {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(app.pitstop.video.R.drawable.ic_close), S.remove, Modifier.size(16.dp),
                    )
                },
            )
        }
    }
}

/** Settings → Platforms: everything blocked (creators, videos, categories) with Unblock, and the category lists. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun BlocklistSection(graph: AppGraph) {
    val rules by Blocklist.rules.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picking by remember { mutableStateOf<VideoSource?>(null) }
    picking?.let { CategoryBlockDialog(graph, it) { picking = null } }
    fun toast(name: String) = android.widget.Toast.makeText(context, I18n.s.unblockedName(name), android.widget.Toast.LENGTH_SHORT).show()

    Text(S.blockedCreators, style = MaterialTheme.typography.titleMedium)
    if (rules.copy(keywords = emptyList()).isEmpty) Text(S.noBlockedCreators, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    @Composable
    fun Entry(title: String, sub: String, onUnblock: () -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onUnblock) { Text(S.unblock) }
        }
    }
    @Composable
    fun Heading(text: String) = Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (rules.creators.isNotEmpty()) {
        Heading(S.blockedCreatorsHeading)
        rules.creators.forEach { c -> Entry(c.name, S.sourceName(c.source)) { Blocklist.unblock(c); toast(c.name) } }
    }
    if (rules.videos.isNotEmpty()) {
        Heading(S.blockedVideosHeading)
        rules.videos.forEach { v -> Entry(v.title, S.sourceName(v.source)) { Blocklist.unblock(v); toast(v.title) } }
    }
    if (rules.categories.isNotEmpty()) {
        Heading(S.blockedCategoriesHeading)
        rules.categories.forEach { c -> Entry(c.title, S.sourceName(c.source)) { Blocklist.unblock(c); toast(c.title) } }
    }
    // Pick categories to block on each platform that has them.
    val withCategories = remember { graph.sources.filter { it.blocksCategories } }
    if (withCategories.isNotEmpty()) {
        Heading(S.blockCategoriesButton)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            withCategories.forEach { src -> OutlinedButton(onClick = { picking = src }) { Text(src.displayName) } }
        }
    }
}
