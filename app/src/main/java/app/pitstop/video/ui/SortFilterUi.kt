package app.pitstop.video.ui

import androidx.compose.foundation.layout.padding
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pitstop.video.R
import app.pitstop.video.core.LengthFilter
import app.pitstop.video.core.ListSort
import app.pitstop.video.core.ListView
import app.pitstop.video.core.OptionGroup
import app.pitstop.video.core.Picked
import app.pitstop.video.core.S
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.normalized

/** Opens Sort & filter; lit while anything differs from the defaults. */
@Composable
fun SortFilterButton(active: Boolean, onClick: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    IconButton(onClick, Modifier.padding(end = 6.dp)) { AppIcon(R.drawable.ic_sort, S.sortFilter, tint = if (active) scheme.primary else scheme.onSurfaceVariant) }
}

/**
 * Sort & filter: first what the platform itself can do ([groups], e.g. YouTube's upload date), which
 * reloads the list; then what the app does with the loaded list ([view]: order, length, words,
 * platforms when [platforms] has more than one).
 */
@Composable
fun SortFilterDialog(
    platformName: String?,
    groups: List<OptionGroup>,
    picked: Picked,
    view: ListView,
    platforms: List<SourceId> = emptyList(),
    onApply: (Picked, ListView) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftPicked by remember { mutableStateOf(picked) }
    var draft by remember { mutableStateOf(view) }
    AppSheet(S.sortFilter, onDismiss, action = { TextButton(onClick = { draftPicked = emptyMap(); draft = ListView() }) { Text(S.filterReset) } }) { close ->
        ChoiceGroup(
            S.optSort,
            listOf(
                ListSort.DEFAULT to S.sortAsListed, ListSort.TITLE to S.sortTitle, ListSort.AUTHOR to S.sortAuthor,
                ListSort.SHORTEST to S.sortShortest, ListSort.LONGEST to S.sortLongest,
            ),
            { it == draft.sort },
        ) { draft = draft.copy(sort = it) }
        ChoiceGroup(
            S.optLength,
            listOf(
                LengthFilter.ANY to S.optAny, LengthFilter.SHORT to S.optUnderMin(4),
                LengthFilter.MEDIUM to S.optMinRange(4, 20), LengthFilter.LONG to S.optOverMin(20),
            ),
            { it == draft.length },
        ) { draft = draft.copy(length = it) }
        if (platforms.size > 1) ChoiceGroup(S.filterPlatforms, platforms.map { it to S.sourceName(it) }, { it in draft.platforms }) { p ->
            draft = draft.copy(platforms = if (p in draft.platforms) draft.platforms - p else draft.platforms + p)
        }
        Field(draft.text, { draft = draft.copy(text = it) }, Modifier.fillMaxWidth(), placeholder = S.filterTextHint)
        Hint(S.inThisListHint)
        // What the platform itself can do reloads the list, so it comes apart from the rest.
        if (groups.isNotEmpty()) {
            Text(platformName?.let(S::onPlatform) ?: "", Modifier.padding(top = 8.dp), style = MochiTheme.textStyles.titleLarge)
            groups.forEach { g ->
                ChoiceGroup(g.title, g.options.map { it.key to it.title }, { it == (draftPicked[g.key] ?: g.default) }) { draftPicked = draftPicked + (g.key to it) }
            }
        }
        Button(onClick = { onApply(draftPicked.normalized(groups), draft); close() }, Modifier.fillMaxWidth()) { Text(S.filterDone) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceGroup(label: String, options: List<Pair<T, String>>, selected: (T) -> Boolean, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MochiTheme.textStyles.titleSmall, color = MochiTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (key, title) -> Chip(title, selected(key)) { onPick(key) } }
        }
    }
}
