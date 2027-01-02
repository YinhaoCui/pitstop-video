package app.pitstop.video.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import app.pitstop.video.R
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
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
    AppSheet(if (item == null && who != null) S.blockTitle(who.name) else S.blockWhat, onDismiss) { close ->
        if (item != null) SettingsSection {
            choices.forEach { c ->
                MochiListRow(
                    when (c) {
                        is BlockChoice.Of -> S.blockCreatorNamed(c.creator.name)
                        is BlockChoice.Video -> S.blockThisVideo
                        is BlockChoice.InCategory -> S.blockCategoryNamed(c.category.title)
                    },
                    onClick = { picked = c }, checked = c == chosen, selected = c == chosen, role = Role.RadioButton, colors = settingsColors(),
                )
            }
        }
        if (item != null) SettingsSection {
            MochiListRow(S.blockByKeyword, onClick = { typingWord = true }, chevron = true, colors = settingsColors())
            if (source.blocksCategories) MochiListRow(S.blockMoreCategories, onClick = { pickingCategories = true }, chevron = true, colors = settingsColors())
        }
        Hint(S.blockItemText)
        Button(enabled = chosen != null, modifier = Modifier.fillMaxWidth(), onClick = {
            val c = chosen ?: return@Button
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
                close()
            }
        }) { Text(S.blockAction) }
    }
}

/** Every category of [source], ticked when blocked: ticking blocks it (a parent with what's under it). */
@Composable
internal fun CategoryBlockDialog(graph: AppGraph, source: VideoSource, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rules by Blocklist.rules.collectAsStateWithLifecycle()
    val all by produceState<List<Category>?>(null, source) { value = runCatching { source.categories() }.getOrDefault(emptyList()) }
    AppListSheet(S.blockCategoriesOf(source.displayName), onDismiss) {
        item(key = "hint") { Hint(S.blockCategoriesHint, Modifier.padding(bottom = 12.dp)) }
        val list = all
        if (list == null) item(key = "loading") { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { MochiActivityIndicator(size = 28.dp) } }
        else if (list.isEmpty()) item(key = "none") { Text(S.noCategories) }
        else list.fold(mutableListOf<Pair<String?, MutableList<Category>>>()) { groups, c ->
            // The platform's order; a new group whenever its name changes.
            if (groups.isEmpty() || (c.group != null && c.group != groups.last().first)) groups += c.group to mutableListOf(c) else groups.last().second += c
            groups
        }.forEachIndexed { i, (group, items) ->
            mochiListSection("g$i", header = group) {
                rows(items, key = { "${it.key}" }) { c ->
                    val blocked = rules.categories.any { it.key == c.key && BlockMatcher.platform(it.source) == BlockMatcher.platform(source.id) }
                    MochiListRow(
                        c.title, onClick = { scope.launch { toggleCategory(graph, source, c, blocked) } }, role = Role.Checkbox, toggleableState = ToggleableState(blocked),
                        trailing = { MochiCheckbox(blocked, onCheckedChange = null) },
                    )
                }
            }
            item(key = "gap$i") { Spacer(Modifier.size(20.dp)) }
        }
    }
}

private suspend fun toggleCategory(graph: AppGraph, source: VideoSource, c: Category, blocked: Boolean) {
    if (blocked) Blocklist.unblock(BlockedCategory.of(source.id, c))
    else graph.hub.blockCategory(runCatching { source.categoryBlock(c) }.getOrElse { BlockedCategory.of(source.id, c) })
}

/** A word to block, trimmed down from [title] (selected, so typing replaces it). */
@Composable
private fun KeywordDialog(graph: AppGraph, title: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    InputDialog(S.keywordAdd, title, S.blockAction, onDismiss, hint = S.keywordsHint, selectAll = true) { word ->
        graph.hub.blockKeyword(word)
        android.widget.Toast.makeText(context, I18n.s.blockedName(word.trim()), android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** Settings → Blocked words: the words that hide a video by its title; tap one to take it out. */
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(
                input, { input = it }, Modifier.weight(1f), placeholder = S.keywordAdd,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
            )
            MochiButton(onClick = ::add, enabled = input.isNotBlank()) { Text(S.add) }
        }
        Hint(S.keywordsHint, Modifier.padding(horizontal = 16.dp))
    }
    if (words.isEmpty()) MochiEmptyState(S.keywordNone, Modifier.fillMaxWidth().padding(top = 32.dp), icon = { AppIcon(R.drawable.ic_block, null, Modifier.size(40.dp)) })
    else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        words.forEach { w ->
            MochiChip(w, selected = false, onClick = { Blocklist.unblockKeyword(w) }, leadingIcon = { AppIcon(R.drawable.ic_close, S.remove, Modifier.size(16.dp)) })
        }
    }
}

/** Settings → Platforms: everything blocked (creators, videos, categories) with Unblock, and the category lists. */
@Composable
internal fun BlocklistSection(graph: AppGraph) {
    val rules by Blocklist.rules.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var picking by remember { mutableStateOf<VideoSource?>(null) }
    picking?.let { CategoryBlockDialog(graph, it) { picking = null } }
    fun toast(name: String) = android.widget.Toast.makeText(context, I18n.s.unblockedName(name), android.widget.Toast.LENGTH_SHORT).show()

    @Composable
    fun Entry(title: String, sub: String, onUnblock: () -> Unit) = MochiListRow(
        title, subtitle = sub, colors = settingsColors(),
        trailing = { MochiButton(onUnblock, style = MochiButtonStyle.Tonal, minHeight = 36.dp) { Text(S.unblock, maxLines = 1) } },
    )
    val withCategories = remember { graph.sources.filter { it.blocksCategories } }
    SettingsSection(header = S.blockedCreators, footer = if (rules.copy(keywords = emptyList()).isEmpty) S.noBlockedCreators else null) {
        if (rules.creators.isNotEmpty()) ExpandRow(S.blockedCreatorsHeading, S.blockedCount(rules.creators.size)) {
            rules.creators.forEach { c -> Entry(c.name, S.sourceName(c.source)) { Blocklist.unblock(c); toast(c.name) } }
        }
        if (rules.videos.isNotEmpty()) ExpandRow(S.blockedVideosHeading, S.blockedCount(rules.videos.size)) {
            rules.videos.forEach { v -> Entry(v.title, S.sourceName(v.source)) { Blocklist.unblock(v); toast(v.title) } }
        }
        if (rules.categories.isNotEmpty()) ExpandRow(S.blockedCategoriesHeading, S.blockedCount(rules.categories.size)) {
            rules.categories.forEach { c -> Entry(c.title, S.sourceName(c.source)) { Blocklist.unblock(c); toast(c.title) } }
        }
        // Pick categories to block on each platform that has them.
        if (withCategories.isNotEmpty()) ExpandRow(S.blockCategoriesButton, S.blockCategoriesSummary) {
            withCategories.forEach { src -> MochiListRow(src.displayName, onClick = { picking = src }, chevron = true, colors = settingsColors()) }
        }
    }
}
