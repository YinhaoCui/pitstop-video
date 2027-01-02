package app.pitstop.video.ui

import app.pitstop.video.core.Settings
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme
import app.pitstop.video.core.Blocklist
import app.pitstop.video.BuildConfig
import app.pitstop.video.core.S
import app.pitstop.video.core.I18n
import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.saveable.rememberSaveable
import app.pitstop.video.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.AppGraph
import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.player.DrivingMonitor
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The categories of Settings; each opens its own page. */
private enum class SettingsPage(val icon: Int) {
    ACCOUNTS(R.drawable.ic_person),
    PLAYBACK(R.drawable.ic_play),
    SUBTITLES(R.drawable.ic_subtitles),
    PLATFORMS(R.drawable.ic_category),
    KEYWORDS(R.drawable.ic_block),
    CAR(R.drawable.ic_car),
    APPEARANCE(R.drawable.ic_palette),
    DOWNLOADS(R.drawable.ic_download),
    ABOUT(R.drawable.ic_info),
}

@Composable
private fun SettingsPage.title() = when (this) {
    SettingsPage.ACCOUNTS -> S.accounts
    SettingsPage.PLAYBACK -> S.settingsPlayback
    SettingsPage.SUBTITLES -> S.subtitlesTitle
    SettingsPage.PLATFORMS -> S.platforms
    SettingsPage.KEYWORDS -> S.keywords
    SettingsPage.CAR -> S.settingsCar
    SettingsPage.APPEARANCE -> S.settingsAppearance
    SettingsPage.DOWNLOADS -> S.downloads
    SettingsPage.ABOUT -> S.settingsAbout
}

/** Settings: what matters most on top (accounts, then quality and looks), the rest in quiet groups; each opens its own page (Back returns). */
@Composable
fun AccountScreen(graph: AppGraph) {
    var open by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val page = open
    if (page == null) {
        SettingsHome(graph) { open = it }
        return
    }
    BackHandler { open = null }
    Column(Modifier.fillMaxSize()) {
        SettingsTitle(page.title()) { open = null }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + LocalBottomRoom.current),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            when (page) {
                SettingsPage.ACCOUNTS -> {
                    YouTubeSection(graph)
                    BilibiliSection(graph)
                    NeteaseSection(graph)
                    // Whole-Drive sign-in uses the restricted drive.readonly scope: personal builds only.
                    if (BuildConfig.DRIVE_FULL_ACCESS) DriveSection(graph)
                }
                SettingsPage.PLAYBACK -> {
                    DataSaverSection()
                    LyricsSection()
                    PhonePlaybackSection()
                }
                SettingsPage.SUBTITLES -> SubtitleSettingsSection()
                SettingsPage.PLATFORMS -> {
                    PlatformsSection()
                    BlocklistSection(graph)
                }
                SettingsPage.KEYWORDS -> KeywordSection(graph)
                SettingsPage.CAR -> {
                    SafetySection(graph)
                    DrivingAudioSection()
                    SettingsSection {
                        ExpandRow(S.usingInCar, S.usingInCarSummary) {
                            SettingsBlock { Text(if (graph.isAutomotiveOs) S.aaosHelp else S.aaHelp, style = MochiTheme.textStyles.subhead) }
                        }
                    }
                }
                SettingsPage.APPEARANCE -> AppearanceSection()
                SettingsPage.DOWNLOADS -> DownloadsSection(graph)
                SettingsPage.ABOUT -> {
                    UpdateSection(graph)
                    ErrorLogSection()
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SettingsHome(graph: AppGraph, onOpen: (SettingsPage) -> Unit) {
    val youTube by graph.youTubeAccount.signedIn.collectAsStateWithLifecycle()
    val bili by graph.biliCookies.loggedIn.collectAsStateWithLifecycle()
    val netease by graph.neteaseCookies.signedIn.collectAsStateWithLifecycle()
    val quality by Settings.qualityWifi.collectAsStateWithLifecycle()
    val theme by Settings.themeMode.collectAsStateWithLifecycle()
    val language by I18n.language.collectAsStateWithLifecycle()
    val subtitles by Settings.subtitles.collectAsStateWithLifecycle()
    val hidden by Settings.hiddenSources.collectAsStateWithLifecycle()
    val order by Settings.sourceOrder.collectAsStateWithLifecycle()
    val words = Blocklist.rules.collectAsStateWithLifecycle().value.keywords.size
    val moving by graph.driving.moving.collectAsStateWithLifecycle()
    val running = graph.downloads.tasks.collectAsStateWithLifecycle().value.count { !it.finished }
    val update by graph.updater.state.collectAsStateWithLifecycle()
    val accounts = listOf(S.youtube to youTube, S.bilibili to bili, S.netease to netease)

    @Composable
    fun Entry(p: SettingsPage, value: String?, pill: String? = null) = MochiListRow(
        p.title(), onClick = { onOpen(p) }, value = value, chevron = true, colors = settingsColors(),
        leading = { AppIcon(p.icon, null, tint = MochiTheme.colorScheme.onSurfaceVariant) },
        status = pill?.let { { StatePill(it, on = true) } },
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + LocalBottomRoom.current),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsHero(onClick = { onOpen(SettingsPage.ACCOUNTS) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(S.accountsHero(accounts.count { it.second }, accounts.size), style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold))
                    Text(S.accountsHeroText, Modifier.padding(top = 4.dp), style = MochiTheme.textStyles.footnote, color = Color.White.copy(alpha = 0.72f))
                }
                Avatar(56.dp)
            }
            FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                accounts.forEach { (name, on) -> StatePill(if (on) "✓ $name" else name, on, onHero = true) }
            }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ValueTile(SettingsPage.PLAYBACK, qualityLabel(quality), S.onWifi, Modifier.weight(1f), onOpen)
            ValueTile(SettingsPage.APPEARANCE, themeName(theme), language.label, Modifier.weight(1f), onOpen)
        }
        SettingsSection {
            Entry(SettingsPage.SUBTITLES, if (subtitles.showByDefault) subtitleLanguageName(subtitles.language) else S.sleepOff)
            Entry(SettingsPage.DOWNLOADS, if (running > 0) S.downloadsRunning(running) else null)
        }
        SettingsSection {
            Entry(SettingsPage.PLATFORMS, S.platformsShown(order.count { it !in hidden }))
            Entry(SettingsPage.KEYWORDS, if (words > 0) S.wordCount(words) else null)
            Entry(SettingsPage.CAR, if (moving) S.carMoving else null)
        }
        SettingsSection {
            val waiting = update is app.pitstop.video.update.AppUpdater.State.Available
            Entry(SettingsPage.ABOUT, graph.updater.currentVersion, S.updateWaiting.takeIf { waiting })
        }
    }
}

/** One of the two settings looked at most: what is set, large, under the page's name. */
@Composable
private fun ValueTile(page: SettingsPage, value: String, note: String, modifier: Modifier, onOpen: (SettingsPage) -> Unit) = MochiSurface(
    modifier.fillMaxHeight(), onClick = { onOpen(page) }, shape = MochiTheme.shapes.extraLarge, color = MochiTheme.colorScheme.surfaceContainer,
) {
    val quiet = MochiTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(page.title(), style = MochiTheme.textStyles.footnote, color = quiet, maxLines = 2)
        ui.feice.mochi.basic.Text(value, Modifier.padding(top = 10.dp), maxLines = 1, minFontScale = 0.6f, style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.Bold))
        Text(note, style = MochiTheme.textStyles.footnote, color = quiet, maxLines = 1)
    }
}

/** One platform's account: its name, whether it is signed in, what that gives, and the way in or out. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AccountCard(name: String, signedIn: Boolean, text: String, note: String? = null, actions: @Composable RowScope.() -> Unit) = MochiSurface(
    Modifier.fillMaxWidth(), shape = MochiTheme.shapes.extraLarge, color = MochiTheme.colorScheme.surfaceContainer,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), maxLines = 1, style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold))
            StatePill(if (signedIn) S.signedIn else S.notSignedIn, on = signedIn)
        }
        Text(text, Modifier.padding(top = 6.dp), style = MochiTheme.textStyles.subhead, color = MochiTheme.colorScheme.onSurfaceVariant)
        note?.let { Hint(it, Modifier.padding(top = 6.dp)) }
        // Wraps where the names of both ways in are long (English).
        FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun SignOutButton(onClick: () -> Unit) = MochiButton(onClick, style = MochiButtonStyle.Outlined, minHeight = 40.dp) { Text(S.signOut) }

@Composable
private fun SignInButton(label: String, onClick: () -> Unit) = MochiButton(onClick, style = MochiButtonStyle.Tonal, minHeight = 44.dp) { Text(label, maxLines = 1) }

@Composable
private fun OtherWayButton(label: String, onClick: () -> Unit) = MochiButton(onClick, style = MochiButtonStyle.Text, minHeight = 44.dp) { Text(label, maxLines = 1) }

@Composable
internal fun YouTubeSection(graph: AppGraph) {
    val context = LocalContext.current
    val account = graph.youTubeAccount
    val signedIn by account.signedIn.collectAsStateWithLifecycle()
    var remembered by remember(signedIn) { mutableStateOf(account.rememberedChannels) }

    AccountCard(S.youtube, signedIn, if (signedIn) S.youtubeSignedIn else S.youtubeSignedOut, if (signedIn) null else S.youtubeLoginNote) {
        if (signedIn) SignOutButton(account::signOut)
        else SignInButton(S.signInGoogle) { context.startActivity(Intent(context, YouTubeLoginActivity::class.java)) }
    }
    if (!signedIn && remembered > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Hint(S.youtubeRemembered(remembered), Modifier.weight(1f))
        OtherWayButton(S.forgetChannels) { account.forgetChannels(); remembered = 0 }
    }
}

@Composable
internal fun BilibiliSection(graph: AppGraph) {
    val context = LocalContext.current
    val loggedIn by graph.biliCookies.loggedIn.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }

    LaunchedEffect(loggedIn) {
        name = if (loggedIn) runCatching { graph.biliApi.profile().name }.getOrNull() else null
    }

    AccountCard(S.bilibili, loggedIn, if (loggedIn) S.biliSignedIn(name) else S.biliSignedOut) {
        if (loggedIn) SignOutButton { graph.biliCookies.logout() }
        else {
            SignInButton(S.signInWeb) { context.startActivity(Intent(context, BiliLoginActivity::class.java)) }
            OtherWayButton(S.signInQr) { showQr = true }
        }
    }
    if (showQr) {
        QrLoginDialog(
            title = S.qrTitle,
            scanHint = I18n.s.qrScanHint,
            generate = { graph.biliApi.qrGenerate().let { it.key to it.url } },
            poll = { key ->
                when (graph.biliApi.qrPoll(key)) {
                    BiliApi.QrState.DONE -> QrPollResult.DONE
                    BiliApi.QrState.SCANNED -> QrPollResult.SCANNED
                    BiliApi.QrState.EXPIRED -> QrPollResult.EXPIRED
                    else -> QrPollResult.WAITING
                }
            },
            confirmAction = { url ->
                MochiButton(style = MochiButtonStyle.Tonal, modifier = Modifier.fillMaxWidth(), onClick = {
                    val deepLink = Uri.parse("bilibili://browser?url=" + Uri.encode(url))
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, deepLink)) }
                }) { Text(S.openInBili) }
            },
            onDismiss = { showQr = false },
        )
    }
}

/** NetEase Cloud Music: web page login (phone + SMS / password) or QR code from another phone. */
@Composable
internal fun NeteaseSection(graph: AppGraph) {
    val context = LocalContext.current
    val signedIn by graph.neteaseCookies.signedIn.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }
    LaunchedEffect(signedIn) {
        name = if (signedIn) runCatching { graph.neteaseApi.account()?.second }.getOrNull() else null
    }
    AccountCard(S.netease, signedIn, if (signedIn) S.neteaseSignedIn(name) else S.neteaseSignedOut) {
        if (signedIn) SignOutButton { graph.neteaseApi.logout() }
        else {
            SignInButton(S.signInPhoneWeb) { context.startActivity(Intent(context, NeteaseLoginActivity::class.java)) }
            OtherWayButton(S.signInQr) { showQr = true }
        }
    }
    if (showQr) {
        val api = graph.neteaseApi
        QrLoginDialog(
            title = S.netease,
            scanHint = I18n.s.neteaseQrHint,
            generate = { api.qrKey().let { it to api.qrContent(it) } },
            poll = { key ->
                when (api.qrPoll(key)) {
                    NeteaseApi.QrState.DONE -> QrPollResult.DONE
                    NeteaseApi.QrState.SCANNED -> QrPollResult.SCANNED
                    NeteaseApi.QrState.EXPIRED -> QrPollResult.EXPIRED
                    else -> QrPollResult.WAITING
                }
            },
            onDismiss = { showQr = false },
        )
    }
}

private enum class QrPollResult { WAITING, SCANNED, DONE, EXPIRED }

@Composable
private fun QrLoginDialog(
    title: String,
    scanHint: String,
    generate: suspend () -> Pair<String, String>,
    poll: suspend (String) -> QrPollResult,
    onDismiss: () -> Unit,
    confirmAction: (@Composable (String) -> Unit)? = null,
) {
    var content by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf(I18n.s.qrGenerating) }

    LaunchedEffect(Unit) {
        val (key, url) = runCatching { generate() }.getOrElse { status = I18n.s.failed(it.message); return@LaunchedEffect }
        content = url
        status = scanHint
        repeat(90) {
            delay(2_000)
            when (runCatching { poll(key) }.getOrNull()) {
                QrPollResult.DONE -> { onDismiss(); return@LaunchedEffect }
                QrPollResult.SCANNED -> status = I18n.s.qrScanned
                QrPollResult.EXPIRED -> { status = I18n.s.qrExpired; return@LaunchedEffect }
                else -> Unit
            }
        }
        status = I18n.s.qrExpired
    }

    AppSheet(title, onDismiss) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            content?.let { c ->
                val bmp by androidx.compose.runtime.produceState<Bitmap?>(null, c) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { qrBitmap(c) }
                }
                bmp?.let { Image(it.asImageBitmap(), S.qrCode, Modifier.size(240.dp).clip(MochiTheme.shapes.large)) }
            }
            Text(status, style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center))
            content?.let { confirmAction?.invoke(it) }
        }
    }
}

/** Google Drive (read-only) for music in Drive folders. */
@Composable
internal fun DriveSection(graph: AppGraph) {
    val account = graph.driveAccount
    val signedIn by account.signedIn.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        runCatching { account.completeSignIn(res.data) }.onFailure { message = it.message }
    }
    AccountCard(S.googleDrive, signedIn, if (signedIn) S.driveSignedIn else S.driveSignedOut) {
        if (signedIn) SignOutButton(account::signOut)
        else SignInButton(S.signInGoogle) {
            scope.launch {
                runCatching { account.beginSignIn() }
                    .onSuccess { pi -> pi?.let { launcher.launch(IntentSenderRequest.Builder(it.intentSender).build()) } }
                    .onFailure { message = I18n.s.googleFailed(it.message) }
            }
        }
    }
    message?.let { Hint(it, Modifier.padding(horizontal = 16.dp), MochiTheme.colorScheme.error) }
}

private fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) AColor.BLACK else AColor.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
private fun SafetySection(graph: AppGraph) {
    val signal by graph.driving.signal.collectAsStateWithLifecycle()
    val moving by graph.driving.moving.collectAsStateWithLifecycle()
    var hasLocation by remember { mutableStateOf(graph.driving.hasLocationPermission()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocation = graph.driving.hasLocationPermission()
    }

    SettingsHero {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.safetyTitle, style = MochiTheme.textStyles.footnote, color = Color.White.copy(alpha = 0.72f))
                Text(if (moving) S.carMoving else S.carStopped, style = MochiTheme.textStyles.headlineLarge.copy(fontWeight = FontWeight.Bold))
            }
            AppIcon(R.drawable.ic_car, null, Modifier.size(44.dp), tint = Color.White)
        }
        Row(Modifier.padding(top = 12.dp)) {
            val source = when (signal) {
                DrivingMonitor.Signal.CAR -> S.speedCar
                DrivingMonitor.Signal.PHONE_GPS -> S.speedGps
                DrivingMonitor.Signal.NONE -> S.speedNone
            }
            StatePill(S.speedFrom(source), on = signal != DrivingMonitor.Signal.NONE, onHero = true)
        }
    }
    // The one thing here that waits for the user.
    if (!hasLocation) MochiButton(modifier = Modifier.fillMaxWidth(), onClick = {
        launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }) { Text(S.allowLocation) }

    // Head units / car tablets: this screen itself is in the car, so the lock applies here too.
    var inCar by remember { mutableStateOf(graph.inCarDevice) }
    SettingsSection(footer = S.safetyText) { SwitchRow(
        title = S.inCarTitle,
        subtitle = if (graph.isAutomotiveOs) S.inCarAaos else S.inCarText,
        checked = inCar,
        enabled = !graph.isAutomotiveOs,
        onCheckedChange = { on ->
            graph.inCarDevice = on
            inCar = graph.inCarDevice
            if (on) graph.driving.startPhoneGps("device") else graph.driving.stopPhoneGps("device")
        },
    ) }
}
