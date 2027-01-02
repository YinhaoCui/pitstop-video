package app.pitstop.video.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pitstop.video.R
import app.pitstop.video.core.S
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiLazySheetScaffold
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListDisclosure
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.mochiListDivider
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme

/*
 * How the settings pages are built, so what matters stands out at a glance: one contrasting card at the top
 * ([SettingsHero]) with what the page is about, then quiet groups ([SettingsSection]). Explanations are small
 * print under a group; the accent colour is kept for what is on and for the one main button of a page.
 */

/** An icon of the app in the text's own colour. */
@Composable
internal fun AppIcon(icon: Int, label: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Image(painterResource(icon), label, modifier.size(24.dp), colorFilter = ColorFilter.tint(tint))

@Composable
internal fun settingsColors(): MochiListColors = MochiListDefaults.colors(container = MochiTheme.colorScheme.surfaceContainer)

/** Rows that belong together, with a heading above and small print below. */
@Composable
internal fun SettingsSection(header: String? = null, footer: String? = null, content: @Composable () -> Unit) =
    MochiListSection(header = header, footer = footer, colors = settingsColors(), content = content)

/** Anything that isn't a row, inside a [SettingsSection]. */
@Composable
internal fun SettingsBlock(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.mochiListDivider(16.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
)

/** The card a page is about: dark on the light theme, wine red at night. */
@Composable
internal fun SettingsHero(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiSurface(
        Modifier.fillMaxWidth(), shape = MochiTheme.shapes.extraLarge, onClick = onClick,
        color = if (scheme.isDark) scheme.primaryContainer else Sakura.Plum, contentColor = Color.White,
    ) { Column(Modifier.fillMaxWidth().padding(20.dp), content = content) }
}

/** A state in one or two words: filled with [on], quiet without. [onHero]: on the dark card. */
@Composable
internal fun StatePill(text: String, on: Boolean, onHero: Boolean = false) {
    val scheme = MochiTheme.colorScheme
    MochiListStatusChip(
        text,
        containerColor = when { onHero && on -> Color.White; onHero -> Color.White.copy(alpha = 0.16f); on -> scheme.primaryContainer; else -> scheme.surfaceContainerHighest },
        contentColor = when { onHero && on -> Sakura.Plum; onHero -> Color.White.copy(alpha = 0.8f); on -> scheme.onPrimaryContainer; else -> scheme.onSurfaceVariant },
    )
}

/** The name of a settings page with the way back. */
@Composable
internal fun SettingsTitle(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { AppIcon(R.drawable.ic_back, S.back) }
        Text(
            title, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.Bold),
        )
    }
}

/** A setting that is on or off; the whole row switches it. */
@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.mochiListDivider(16.dp).fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MochiTheme.textStyles.body)
            subtitle?.let { Text(it, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(16.dp))
        MochiSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * Settings that are seldom changed, behind one row: [title] with what is set now ([summary]), so it can be
 * read without opening; a tap shows the rows below it. Anything that needs the user (a missing
 * permission, a failed download) stays outside. Inside a [SettingsSection].
 */
@Composable
internal fun ExpandRow(title: String, summary: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    MochiListDisclosure(title, open, { open = it }, subtitle = summary, colors = settingsColors(), content = content)
}

/** Small explaining text. */
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, color: Color = MochiTheme.colorScheme.onSurfaceVariant) =
    Text(text, modifier, color = color, style = MochiTheme.textStyles.footnote)

/** A panel from the bottom of the screen (in the middle on wide ones). [content] gets what closes it. */
@Composable
internal fun AppSheet(title: String, onDismiss: () -> Unit, back: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberMochiSheetState()
    LaunchedEffect(Unit) { state.show() }
    MochiSheet(state, onDismiss = onDismiss, color = MochiTheme.colorScheme.background) {
        MochiSheetScaffold(header = { SheetTop(title, action, back) { state.hide() } }) { content { state.hide() } }
    }
}

/** [AppSheet] for a long list. */
@Composable
internal fun AppListSheet(title: String, onDismiss: () -> Unit, action: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val state = rememberMochiSheetState(listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { state.show() }
    MochiSheet(state, onDismiss = onDismiss, color = MochiTheme.colorScheme.background) {
        MochiLazySheetScaffold(header = { SheetTop(title, action) { state.hide() } }, verticalArrangement = Arrangement.spacedBy(0.dp), content = content)
    }
}

/** [AppSheet] for content that scrolls itself: as tall as the screen, or opening [half] as tall. */
@Composable
internal fun AppFixedSheet(title: String, onDismiss: () -> Unit, half: Boolean = false, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberMochiSheetState(if (half) listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large) else listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { state.show() }
    MochiSheet(state, onDismiss = onDismiss, color = MochiTheme.colorScheme.background) {
        SheetTop(title, action) { state.hide() }
        Column(Modifier.fillMaxWidth().weight(1f)) { content { state.hide() } }
    }
}

@Composable
private fun SheetTop(title: String, action: (@Composable () -> Unit)?, back: (() -> Unit)? = null, onClose: () -> Unit) = MochiSheetHeader(
    title, actions = action,
    navigationIcon = {
        MochiIconButton(onClick = back ?: onClose, size = 40.dp) {
            AppIcon(if (back != null) R.drawable.ic_back else R.drawable.ic_close, if (back != null) S.back else S.close, Modifier.size(20.dp))
        }
    },
)
