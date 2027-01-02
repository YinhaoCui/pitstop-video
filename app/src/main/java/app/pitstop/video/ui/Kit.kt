package app.pitstop.video.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.R
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.formatDuration
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipColors
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiHorizontalDivider
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiTextFieldDefaults
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.LocalTextStyle
import ui.feice.mochi.theme.MochiTheme

/*
 * The app's own small parts, all drawn by Mochi. One filled [Button] a page at most: what else can be done is
 * tonal ([OutlinedButton]) or plain text ([TextButton]), so the eye finds the main one first.
 */

@Composable
internal fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, textAlign: TextAlign = TextAlign.Unspecified,
    fontWeight: FontWeight? = null, onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val full = if (textAlign == TextAlign.Unspecified && fontWeight == null) style
    else style.copy(textAlign = if (textAlign == TextAlign.Unspecified) style.textAlign else textAlign, fontWeight = fontWeight ?: style.fontWeight)
    if (onTextLayout == null) ui.feice.mochi.basic.Text(text, modifier, color, full, maxLines, overflow)
    else Text(AnnotatedString(text), modifier, color, full, maxLines, overflow, onTextLayout)
}

@Composable
internal fun Text(
    text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) = BasicText(
    text, modifier, style.copy(color = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }),
    onTextLayout = onTextLayout, maxLines = maxLines, overflow = overflow,
)

@Composable
internal fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Image(painter, contentDescription, modifier.defaultMinSize(1.dp).then(Modifier.size(24.dp)), colorFilter = ColorFilter.tint(tint))

@Composable
internal fun IconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) = MochiIconButton(
    onClick, modifier, enabled, MochiButtonStyle.Text, size = 44.dp,
    colors = MochiButtonDefaults.colors(MochiButtonStyle.Text).copy(content = LocalContentColor.current), content = content,
)

private val TIGHT = PaddingValues(horizontal = 18.dp, vertical = 8.dp)

/** The main thing to do here. */
@Composable
internal fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = TIGHT, content: @Composable RowScope.() -> Unit) =
    MochiButton(onClick, modifier, enabled, MochiButtonStyle.Filled, contentPadding = contentPadding, minHeight = 44.dp, content = content)

/** Something else that can be done here. */
@Composable
internal fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = TIGHT, content: @Composable RowScope.() -> Unit) =
    MochiButton(onClick, modifier, enabled, MochiButtonStyle.Tonal, contentPadding = contentPadding, minHeight = 44.dp, content = content)

@Composable
internal fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    MochiButton(onClick, modifier, enabled, MochiButtonStyle.Text, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), minHeight = 44.dp, content = content)

@Composable
internal fun HorizontalDivider(modifier: Modifier = Modifier) = MochiHorizontalDivider(modifier)

@Composable
internal fun Spinner(modifier: Modifier = Modifier, size: Dp = 32.dp, color: Color = MochiTheme.colorScheme.onSurfaceVariant) = MochiActivityIndicator(modifier, size, color)

/** A choice among several; the one picked is tinted, not filled: the list below matters more. */
@Composable
internal fun Chip(label: String, selected: Boolean = false, modifier: Modifier = Modifier, icon: Int? = null, iconLabel: String? = null, onClick: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiChip(
        label, selected, onClick, modifier,
        leadingIcon = icon?.let { { AppIcon(it, iconLabel, Modifier.size(16.dp)) } },
        colors = MochiChipColors(
            container = scheme.surfaceContainer, content = scheme.onSurfaceVariant,
            selectedContainer = scheme.primaryContainer, selectedContent = scheme.onPrimaryContainer,
            disabledContainer = scheme.surfaceContainer, disabledContent = scheme.onSurface.copy(alpha = 0.38f),
        ),
    )
}

/** Two or three choices side by side; the one picked stands out on both themes. */
@Composable
internal fun Segments(selectedIndex: Int, onSelect: (Int) -> Unit, items: ImmutableList<String>, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    MochiSegmentedControl(
        selectedIndex, onSelect, items, modifier,
        colors = MochiSegmentedDefaults.colors(
            track = scheme.surfaceContainerHighest, thumb = if (scheme.isDark) scheme.primaryContainer else Color.White,
            selectedContent = if (scheme.isDark) scheme.onPrimaryContainer else scheme.onSurface, content = scheme.onSurfaceVariant,
        ),
    )
}

/** A text field that shows on any of the app's grounds. */
@Composable
internal fun Field(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "", singleLine: Boolean = true, icon: Int? = null,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    selectAll: Boolean = false,
) = MochiTextField(
    value, onValueChange, modifier, placeholder, singleLine = singleLine, maxLines = if (singleLine) 1 else 8, selectAllOnFocus = selectAll,
    keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
    leading = icon?.let { { AppIcon(it, null, Modifier.size(20.dp), tint = MochiTheme.colorScheme.onSurfaceVariant) } },
    colors = MochiTextFieldDefaults.colors(container = MochiTheme.colorScheme.surfaceContainerHigh),
)

/**
 * Asks before something happens, or tells something ([cancel] null). [onConfirm] runs at once, [onDismiss] when the
 * window is gone, whatever was picked: that is where the caller stops showing it.
 */
@Composable
internal fun AskDialog(
    title: String, confirm: String, onDismiss: () -> Unit, text: String? = null, destructive: Boolean = false, cancel: String? = S.cancel, enabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null, onConfirm: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(visible) { if (!visible) { kotlinx.coroutines.delay(220); onDismiss() } }
    val yes = MochiDialogAction(confirm, if (destructive) MochiDialogActionRole.Destructive else MochiDialogActionRole.Primary, enabled = enabled, onClick = onConfirm)
    MochiDialog(
        visible, { visible = false }, title, message = text, dismissOnOutsideTap = true, content = content,
        actions = if (cancel == null) persistentListOf(yes) else persistentListOf(MochiDialogAction(cancel, MochiDialogActionRole.Cancel), yes),
    )
}

/** Asks for a few words; [selectAll]: typing replaces what is there. */
@Composable
internal fun InputDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, hint: String? = null, selectAll: Boolean = false, onConfirm: (String) -> Unit) {
    var word by remember { mutableStateOf(initial) }
    AskDialog(title, confirm, onDismiss, text = hint, enabled = word.isNotBlank(), onConfirm = { onConfirm(word) }, content = {
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(200); runCatching { focus.requestFocus() } }
        Field(word, { word = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = S.name, selectAll = selectAll, singleLine = !selectAll)
    })
}

/** Nothing here yet, and what would put something here. */
@Composable
internal fun Empty(text: String, icon: Int) = ui.feice.mochi.basic.MochiEmptyState(
    "", Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 56.dp), message = text,
    icon = { AppIcon(icon, null, Modifier.size(48.dp), tint = MochiTheme.colorScheme.outline) },
)

/** (A lambda after [MochiItem] would be its panel, not what a tap does.) */
internal fun menuItem(label: String, destructive: Boolean = false, onClick: () -> Unit) = MochiItem(label, destructive, onClick = onClick)

/** A round button that opens a menu. */
@Composable
internal fun MenuButton(icon: Int, label: String, items: ImmutableList<MochiItem>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    MochiIconDropdown(
        open, { open = it }, items, {}, modifier, size = 40.dp, menuWidth = 260.dp,
        colors = MochiDropdownDefaults.iconDropdownColors(buttonColor = Color.Transparent, buttonContentColor = MochiTheme.colorScheme.onSurfaceVariant),
    ) { AppIcon(icon, label) }
}

/** What is set, and a menu of what else can be. [onPicture]: on a video, white on dark glass. */
@Composable
internal fun PickChip(label: String, options: List<String>, selected: Int, onPicture: Boolean = false, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MochiTheme.colorScheme
    MochiDropdown(
        open, { open = it }, options.map { MochiItem(it) }.toImmutableList(), onPick, selectedIndex = selected,
        buttonPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), buttonMinHeight = 34.dp,
        colors = MochiDropdownDefaults.dropdownColors(
            buttonColor = if (onPicture) Color.Black.copy(alpha = 0.55f) else scheme.surfaceContainerHigh,
            buttonContentColor = if (onPicture) Color.White else scheme.onSurface,
        ),
    ) { Text("$label ▾", maxLines = 1, style = MochiTheme.textStyles.labelLarge) }
}

/** The name of a page that was opened from a list, large, with the way back and its [actions]. */
@Composable
internal fun PageTitle(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { AppIcon(R.drawable.ic_back, S.back) }
        Text(title, modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.headlineSmall, fontWeight = FontWeight.Bold)
        actions()
    }
}

/**
 * The first item of a list, larger than the rest, so a page has a place to start: a video as a wide picture with
 * its title on it, a song on a dark card beside its cover. [progress]: how far it was watched.
 */
@Composable
internal fun LeadCard(
    graph: AppGraph, item: VideoItem, onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null, progress: Float? = null,
    onLongClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {},
) {
    val art by produceState(graph.thumbnails.cached(item), item) { value = graph.thumbnails.load(item, 800) }
    val scheme = MochiTheme.colorScheme
    val shape = MochiTheme.shapes.extraLarge
    val soft = Color.White.copy(alpha = 0.78f)
    val frame = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(shape).combinedClickable(onClick = onClick, onLongClick = onLongClick)
    androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides Color.White) {
        if (item.source.music) Row(
            frame.background(if (scheme.isDark) scheme.primaryContainer else Sakura.Plum).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(112.dp).clip(MochiTheme.shapes.large).background(Color.White.copy(alpha = 0.12f))) {
                art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                label?.let { Text(it, style = MochiTheme.textStyles.labelMedium, color = soft) }
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge, fontWeight = FontWeight.Bold)
                item.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.bodyMedium, color = soft) }
            }
            trailing()
        } else Box(frame.aspectRatio(16f / 9f).background(scheme.surfaceContainerHighest)) {
            art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))))
            Row(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 6.dp, bottom = if (progress != null) 16.dp else 12.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    label?.let { Text(it, style = MochiTheme.textStyles.labelMedium, color = soft) }
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.titleLarge, fontWeight = FontWeight.Bold)
                    val sub = listOfNotNull(item.author, formatDuration(item.durationSec).ifEmpty { null }).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.bodySmall, color = soft)
                }
                trailing()
            }
            if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).size(4.dp).background(Sakura.PinkLight))
            }
        }
    }
}
