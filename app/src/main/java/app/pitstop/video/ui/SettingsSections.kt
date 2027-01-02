package app.pitstop.video.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSliderRow
import ui.feice.mochi.list.mochiListDivider
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import app.pitstop.video.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.core.AppLanguage
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.Settings
import app.pitstop.video.core.ThemeMode
import app.pitstop.video.core.PlayerStyle
import app.pitstop.video.core.LyricsStyle
import app.pitstop.video.core.SubtitleStyle

/** One of a few choices, side by side; for more, [MochiListPickerRow]. */
@Composable
internal fun <T> ChoiceBlock(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) = SettingsBlock {
    Text(title, style = MochiTheme.textStyles.body)
    Segments(
        selectedIndex = options.indexOfFirst { it.first == selected }, onSelect = { onPick(options[it].first) },
        items = options.map { it.second }.toImmutableList(), modifier = Modifier.fillMaxWidth(),
    )
}

/** A row that names what is set and opens the list of [options]. */
@Composable
private fun <T> PickRow(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) = MochiListPickerRow(
    title, options.map { it.second }.toImmutableList(), options.indexOfFirst { it.first == selected }, { onPick(options[it].first) }, colors = settingsColors(),
)

private val subtitleLanguages = listOf(
    "" to null, "en" to "English", "zh-Hans" to "简体中文", "zh-Hant" to "繁體中文", "ja" to "日本語",
    "ko" to "한국어", "es" to "Español", "fr" to "Français", "de" to "Deutsch", "ru" to "Русский",
)

private val subtitleColors = listOf(0xFFFFFFFF.toInt(), 0xFFFFEB3B.toInt(), 0xFF4DD0E1.toInt(), 0xFF69F0AE.toInt())

@Composable
internal fun subtitleLanguageName(tag: String): String = subtitleLanguages.firstOrNull { it.first == tag }?.second ?: S.subLanguageAuto

/** Subtitles: how they look first, then whether and in which language, then the style. */
@Composable
fun SubtitleSettingsSection() {
    val st by Settings.subtitles.collectAsStateWithLifecycle()
    SubtitlePreview(st)
    SettingsSection {
        SwitchRow(S.subShowByDefault, null, st.showByDefault, { v -> Settings.updateSubtitles { it.copy(showByDefault = v) } })
        PickRow(S.subLanguage, subtitleLanguages.map { (tag, name) -> tag to (name ?: S.subLanguageAuto) }, st.language) { tag ->
            Settings.updateSubtitles { it.copy(language = tag) }
        }
    }
    SettingsSection(header = S.subStyle) { SubtitleStyleControls(st) }
}

@Composable
private fun subtitleColorName(argb: Int): String {
    val i = subtitleColors.indexOfFirst { (it and 0xFFFFFF) == (argb and 0xFFFFFF) }
    return subtitleColorNames().getOrElse(i) { S.subColor }
}

@Composable
private fun subtitleColorNames() = listOf(S.colorWhite, S.colorYellow, S.colorCyan, S.colorGreen)

@Composable
private fun edgeName(e: SubtitleStyle.Edge) = when (e) {
    SubtitleStyle.Edge.NONE -> S.edgeNone
    SubtitleStyle.Edge.OUTLINE -> S.edgeOutline
    SubtitleStyle.Edge.SHADOW -> S.edgeShadow
}

/** A sample on a dusky picture, as large as it shows on a phone. */
@Composable
private fun SubtitlePreview(st: SubtitleStyle) {
    val shadow = when (st.edge) {
        SubtitleStyle.Edge.NONE -> null
        SubtitleStyle.Edge.OUTLINE -> Shadow(Color.Black, blurRadius = 3f)
        SubtitleStyle.Edge.SHADOW -> Shadow(Color.Black, offset = androidx.compose.ui.geometry.Offset(3f, 3f), blurRadius = 6f)
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MochiTheme.shapes.extraLarge)
            .background(Brush.verticalGradient(listOf(Color(0xFF51657A), Color(0xFF8C6A74), Color(0xFF2A2029)))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            S.subPreview,
            Modifier.padding(bottom = 20.dp).background(Color(st.backgroundArgb)).padding(horizontal = 6.dp, vertical = 2.dp),
            style = TextStyle(color = Color(st.foregroundArgb), fontSize = (18 * st.sizePercent / 100f).sp, fontWeight = FontWeight.Medium, shadow = shadow),
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SubtitleStyleControls(st: SubtitleStyle) {
    val colors = settingsColors()
    MochiListSliderRow(
        value = st.sizePercent.toFloat(), valueRange = 50f..200f, steps = 14, title = S.subSizeLabel, valueText = "${st.sizePercent}%", colors = colors,
        onValueChange = { v -> Settings.updateSubtitles { it.copy(sizePercent = (v / 10).roundToInt() * 10) } },
    )
    SettingsBlock {
        Text(S.subColor, style = MochiTheme.textStyles.body)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            subtitleColorNames().zip(subtitleColors).forEach { (name, c) ->
                MochiChip(
                    name, selected = (st.textColor and 0xFFFFFF) == (c and 0xFFFFFF), onClick = { Settings.updateSubtitles { it.copy(textColor = c) } },
                    leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(Color(c)).border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape)) },
                )
            }
        }
    }
    ChoiceBlock(S.subEdge, SubtitleStyle.Edge.entries.map { it to edgeName(it) }, st.edge) { e -> Settings.updateSubtitles { it.copy(edge = e) } }
    MochiListSliderRow(
        value = st.textOpacity.toFloat(), valueRange = 20f..100f, steps = 7, title = S.subTextOpacityLabel, valueText = "${st.textOpacity}%", colors = colors,
        onValueChange = { v -> Settings.updateSubtitles { it.copy(textOpacity = (v / 10).roundToInt() * 10) } },
    )
    MochiListSliderRow(
        value = st.backgroundOpacity.toFloat(), valueRange = 0f..100f, steps = 9, title = S.subBgOpacityLabel, valueText = "${st.backgroundOpacity}%", colors = colors,
        onValueChange = { v -> Settings.updateSubtitles { it.copy(backgroundOpacity = (v / 10).roundToInt() * 10) } },
    )
}

/** Playing on in the background, the history, and which lists let go of an item once it has played. */
@Composable
fun PhonePlaybackSection() {
    val on by Settings.backgroundPlay.collectAsStateWithLifecycle()
    val history by Settings.historyEnabled.collectAsStateWithLifecycle()
    val removePlayed by Settings.removePlayedFromQueue.collectAsStateWithLifecycle()
    val removeLater by Settings.removeLaterWhenDone.collectAsStateWithLifecycle()
    SettingsSection {
        SwitchRow(S.backgroundPlay, S.backgroundPlayText, on, Settings::setBackgroundPlay)
        SwitchRow(S.libraryRecent, S.historySettingText, history, Settings::setHistoryEnabled)
        ExpandRow(S.autoRemove, S.autoRemoveSummary(removePlayed, removeLater)) {
            SwitchRow(S.queueAutoRemove, S.queueAutoRemoveText, removePlayed, Settings::setRemovePlayedFromQueue)
            SwitchRow(S.laterAutoRemove, S.laterAutoRemoveText, removeLater, Settings::setRemoveLaterWhenDone)
        }
    }
}

/** The Video, Music and Live bars: title and platforms, in the user's order. */
private fun platformBars(order: List<SourceId>, s: app.pitstop.video.core.Strings): List<Pair<String, List<SourceId>>> = listOf(
    s.video to order.filter { !it.music && !it.live },
    s.music to order.filter { it.music },
    s.live to order.filter { it.live },
)

/**
 * Platform switches for one bar, in the user's order, with up / down buttons to reorder it;
 * the bar's last shown platform can't be turned off.
 */
@Composable
private fun PlatformBarToggles(ids: List<SourceId>, hidden: Set<SourceId>) {
    val shownCount = ids.count { it !in hidden }
    ids.forEachIndexed { i, id ->
        val shown = id !in hidden
        val name = S.sourceName(id)
        Row(Modifier.mochiListDivider(16.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MochiTheme.textStyles.body, color = if (shown) MochiTheme.colorScheme.onSurface else MochiTheme.colorScheme.onSurfaceVariant)
            MochiIconButton(onClick = { Settings.moveSource(id, -1) }, enabled = i > 0, style = MochiButtonStyle.Text, size = 44.dp) {
                AppIcon(R.drawable.ic_arrow_up, S.movePlatformUp(name))
            }
            MochiIconButton(onClick = { Settings.moveSource(id, 1) }, enabled = i < ids.lastIndex, style = MochiButtonStyle.Text, size = 44.dp) {
                AppIcon(R.drawable.ic_arrow_down, S.movePlatformDown(name))
            }
            Spacer(Modifier.size(8.dp))
            MochiSwitch(
                checked = shown, enabled = !shown || shownCount > 1, modifier = Modifier.semantics { contentDescription = name },
                onCheckedChange = { Settings.setSourceShown(id, it) },
            )
        }
    }
}

/** Settings → Platforms: a row per bar that names the platforms it shows; opened, the switches. */
@Composable
fun PlatformsSection() {
    val hidden by Settings.hiddenSources.collectAsStateWithLifecycle()
    val order by Settings.sourceOrder.collectAsStateWithLifecycle()
    SettingsSection(footer = S.platformsText) {
        platformBars(order, S).forEach { (title, ids) ->
            ExpandRow(title, S.listed(ids.filter { it !in hidden }.map { S.sourceName(it) })) { PlatformBarToggles(ids, hidden) }
        }
    }
}

/** The same switches in a panel, opened from the button at the end of a platform bar. */
@Composable
fun PlatformPickerDialog(onDismiss: () -> Unit) {
    val hidden by Settings.hiddenSources.collectAsStateWithLifecycle()
    val order by Settings.sourceOrder.collectAsStateWithLifecycle()
    AppSheet(S.choosePlatforms, onDismiss) {
        platformBars(order, S).forEach { (title, ids) -> SettingsSection(header = title) { PlatformBarToggles(ids, hidden) } }
        Hint(S.platformsText, Modifier.padding(horizontal = 16.dp))
    }
}

/** Label for a quality choice ("Auto", "720p", "Audio only"). */
@Composable
fun qualityLabel(q: VideoQuality): String = when (q) {
    VideoQuality.AUTO -> S.qualityAuto
    VideoQuality.AUDIO -> S.qualityAudio
    VideoQuality.P2160 -> "4K"
    else -> "${q.maxHeight}p"
}

/** Data saver: separate video quality for Wi-Fi and mobile data, down to audio only. */
@Composable
fun DataSaverSection() {
    val wifi by Settings.qualityWifi.collectAsStateWithLifecycle()
    val mobile by Settings.qualityMobile.collectAsStateWithLifecycle()
    val options = VideoQuality.entries.map { it to qualityLabel(it) }
    SettingsSection(header = S.dataSaver, footer = S.dataSaverText) {
        PickRow(S.onWifi, options, wifi) { Settings.setQuality(false, it) }
        PickRow(S.onMobileData, options, mobile) { Settings.setQuality(true, it) }
    }
}

@Composable
fun DrivingAudioSection() {
    val on by Settings.audioOnlyWhileDriving.collectAsStateWithLifecycle()
    val videoOnly by Settings.carVideoOnly.collectAsStateWithLifecycle()
    SettingsSection(header = S.drivingTitle) {
        SwitchRow(S.audioOnly, S.audioOnlyText, on, Settings::setAudioOnlyWhileDriving)
        SwitchRow(S.carVideoOnly, S.carVideoOnlyText, videoOnly, Settings::setCarVideoOnly)
    }
}

@Composable
private fun lyricsStyleName(s: LyricsStyle) = when (s) {
    LyricsStyle.OFF -> S.lyricsOff
    LyricsStyle.KTV -> S.lyricsKtv
    LyricsStyle.SCROLLING -> S.lyricsScrolling
}

/** Lyrics for songs: off, KTV or scrolling, chosen separately for the phone and the car screen. */
@Composable
fun LyricsSection() {
    val phone by Settings.phoneLyrics.collectAsStateWithLifecycle()
    val car by Settings.carLyrics.collectAsStateWithLifecycle()
    val options = LyricsStyle.entries.map { it to lyricsStyleName(it) }
    SettingsSection(header = S.lyrics, footer = S.carLyricsText) {
        PickRow(S.phoneLyrics, options, phone, Settings::setPhoneLyrics)
        PickRow(S.carLyrics, options, car, Settings::setCarLyrics)
    }
}

/** The theme's name as the settings show it. */
@Composable
internal fun themeName(m: ThemeMode) = when (m) {
    ThemeMode.LIGHT -> S.themeLight
    ThemeMode.DARK -> S.themeDark
    ThemeMode.SYSTEM -> S.themeSystem
}

/** Theme (light by default), language, the player's place on phones and an optional background picture from the user's own gallery. */
@Composable
fun AppearanceSection() {
    val mode by Settings.themeMode.collectAsStateWithLifecycle()
    val lang by I18n.language.collectAsStateWithLifecycle()
    val style by Settings.playerStyle.collectAsStateWithLifecycle()
    val picture by Settings.background.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            // Keep access to the picture across restarts; release the previous one.
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val newUri = uri.toString()
            picture?.takeIf { it != newUri }?.let { old ->
                runCatching {
                    ctx.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(old), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            Settings.setBackground(newUri)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ThemeMode.entries.forEach { m -> ThemeCard(m, selected = m == mode, Modifier.weight(1f)) { Settings.setThemeMode(m) } }
    }
    SettingsSection {
        ChoiceBlock(S.appLanguage, AppLanguage.entries.map { it to it.label }, lang, I18n::set)
    }
    SettingsSection(footer = S.playerStyleText) {
        ChoiceBlock(S.playerStyle, listOf(PlayerStyle.PAGE to S.playerStylePage, PlayerStyle.FLOATING to S.playerStyleFloating), style, Settings::setPlayerStyle)
    }
    SettingsSection(footer = S.backgroundImageText) {
        MochiListRow(
            S.backgroundImage, value = if (picture == null) S.edgeNone else S.backgroundSet, chevron = true, colors = settingsColors(),
            onClick = { pick.launch(arrayOf("image/*")) },
        )
        if (picture != null) MochiListButton(S.removePicture, destructive = true, colors = settingsColors(), onClick = {
            picture?.let { old ->
                runCatching {
                    ctx.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(old), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            Settings.setBackground(null)
        })
    }
}

/** A theme as a small picture of the app; the one in use has a pink frame. */
@Composable
private fun ThemeCard(m: ThemeMode, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    val shape = MochiTheme.shapes.large
    Column(
        modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().aspectRatio(0.82f).clip(shape)
                .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, shape),
        ) {
            if (m != ThemeMode.DARK) ThemeSample(Color(0xFFFFFBFC), Color(0xFFECE0E5), Sakura.Pink, Modifier.weight(1f))
            if (m != ThemeMode.LIGHT) ThemeSample(Sakura.Night, Color(0xFF342F35), Sakura.PinkLight, Modifier.weight(1f))
        }
        Text(
            themeName(m), Modifier.padding(bottom = 4.dp), maxLines = 1,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeSample(ground: Color, line: Color, accent: Color, modifier: Modifier) = Column(
    modifier.fillMaxHeight().background(ground).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(CircleShape).background(accent))
    repeat(3) { Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(5.dp)).background(line)) }
}

/** Seven taps on the version in Settings → Updates & about. */
@Composable
internal fun rememberVersionTaps(): () -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var taps by remember { mutableStateOf(0) }
    return {
        if (++taps >= 7) {
            taps = 0
            runCatching {
                ctx.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://ichigoproduction.com/"))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
