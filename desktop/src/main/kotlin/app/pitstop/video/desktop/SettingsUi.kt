package app.pitstop.video.desktop

import app.pitstop.video.core.Blocklist
import androidx.compose.material3.Switch
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.core.AppLanguage
import app.pitstop.video.core.I18n
import app.pitstop.video.core.S
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.ThemeMode
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.sameBar
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import java.awt.image.BufferedImage

@Composable
fun SettingsScreen(app: AppState) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 760.dp)) {
        Text(S.account, style = MaterialTheme.typography.headlineSmall)
        Section(S.settingsAppearance) {
            val lang by I18n.language.collectAsState()
            Label(S.appLanguage)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { l -> FilterChip(l == lang, onClick = { I18n.set(l) }, label = { Text(l.label) }) }
            }
            val theme by Settings.themeMode.collectAsState()
            Label(S.appearance)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.LIGHT to S.themeLight, ThemeMode.DARK to S.themeDark, ThemeMode.SYSTEM to S.themeSystem).forEach { (m, name) ->
                    FilterChip(m == theme, onClick = { Settings.setThemeMode(m) }, label = { Text(name) })
                }
            }
        }
        Section(S.settingsPlayback) {
            val q by Settings.qualityWifi.collectAsState()
            Label(S.desktopQuality)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoQuality.entries.forEach { v ->
                    FilterChip(v == q, onClick = { if (v != q) app.player.changeQuality(v) }, label = { Text(qualityName(v)) })
                }
            }
            val removeLater by Settings.removeLaterWhenDone.collectAsState()
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S.laterAutoRemove, style = MaterialTheme.typography.bodyLarge)
                    Text(S.laterAutoRemoveText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = removeLater, onCheckedChange = Settings::setRemoveLaterWhenDone)
            }
            val closeAction by DesktopSettings.closeAction.collectAsState()
            Label(S.closeButtonSetting)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(CloseAction.ASK to S.closeAsk, CloseAction.TRAY to S.closeToTray, CloseAction.QUIT to S.closeQuit).forEach { (a, name) ->
                    FilterChip(a == closeAction, onClick = { DesktopSettings.setCloseAction(a) }, label = { Text(name) })
                }
            }
            if (!app.player.available) {
                Spacer(Modifier.height(12.dp))
                Text(S.vlcMissing, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                Text(S.vlcMissingText, style = MaterialTheme.typography.bodySmall)
            }
        }
        Section(S.accounts) { Accounts(app) }
        Section(S.platforms) { Platforms() }
        Section(S.blockedCreators) { BlockedCreators(app) }
    }
}

/** Everyone blocked, with the platform; Unblock brings them back. */
@Composable
private fun BlockedCreators(app: AppState) {
    val blocked by Blocklist.creators.collectAsState()
    if (blocked.isEmpty()) Text(S.noBlockedCreators, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    blocked.forEach { c ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.bodyLarge)
                Text(S.sourceName(c.source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { app.unblock(c) }) { Text(S.unblock) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(24.dp))
    Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    content()
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Accounts(app: AppState) {
    val g = app.graph
    Text(S.signInDesktopHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var qr by remember { mutableStateOf<SourceId?>(null) }

    val bili by g.biliCookies.loggedIn.collectAsState()
    val biliName by produceState<String?>(null, bili) { value = if (bili) runCatching { g.biliApi.profile().name }.getOrNull() else null }
    Label(S.bilibili)
    Text(if (bili) S.biliSignedIn(biliName) else S.biliSignedOut, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.padding(top = 6.dp)) {
        if (bili) OutlinedButton(onClick = { g.biliCookies.logout() }) { Text(S.signOutBili) }
        else Button(onClick = { qr = SourceId.BILIBILI }) { Text(S.signInQr) }
    }

    val netease by g.neteaseCookies.signedIn.collectAsState()
    Label(S.netease)
    Text(if (netease) S.neteaseSignedIn(null) else S.neteaseSignedOut, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.padding(top = 6.dp)) {
        if (netease) OutlinedButton(onClick = { g.neteaseApi.logout() }) { Text(S.signOutNetease) }
        else Button(onClick = { qr = SourceId.NETEASE }) { Text(S.signInQr) }
    }

    qr?.let { which -> QrLoginDialog(app, which) { qr = null } }
}

/** Bilibili / NetEase QR sign-in: the code is scanned with the platform's phone app. */
@Composable
private fun QrLoginDialog(app: AppState, which: SourceId, onDone: () -> Unit) {
    val g = app.graph
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var status by remember { mutableStateOf(I18n.s.qrGenerating) }
    LaunchedEffect(which) {
        try {
            if (which == SourceId.BILIBILI) {
                val code = g.biliApi.qrGenerate()
                image = qrImage(code.url)
                status = I18n.s.qrScanHint
                while (true) {
                    delay(2000)
                    when (g.biliApi.qrPoll(code.key)) {
                        BiliApi.QrState.DONE -> { onDone(); return@LaunchedEffect }
                        BiliApi.QrState.SCANNED -> status = I18n.s.qrScanned
                        BiliApi.QrState.EXPIRED -> { status = I18n.s.qrExpired; return@LaunchedEffect }
                        BiliApi.QrState.WAITING -> {}
                    }
                }
            } else {
                val key = g.neteaseApi.qrKey()
                image = qrImage(g.neteaseApi.qrContent(key))
                status = I18n.s.neteaseQrHint
                while (true) {
                    delay(2000)
                    when (g.neteaseApi.qrPoll(key)) {
                        NeteaseApi.QrState.DONE -> { onDone(); return@LaunchedEffect }
                        NeteaseApi.QrState.SCANNED -> status = I18n.s.qrScanned
                        NeteaseApi.QrState.EXPIRED -> { status = I18n.s.qrExpired; return@LaunchedEffect }
                        else -> {}
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            status = e.message ?: e.toString()
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (which == SourceId.BILIBILI) S.qrTitle else S.neteaseQrTitle) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val img = image
                if (img != null) Image(img, S.qrCode, Modifier.size(240.dp)) else CircularProgressIndicator(Modifier.padding(40.dp))
                Spacer(Modifier.height(12.dp))
                Text(status, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(S.close) } },
    )
}

private fun qrImage(content: String): ImageBitmap {
    val m = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 480, 480)
    val img = BufferedImage(m.width, m.height, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until m.width) for (y in 0 until m.height) img.setRGB(x, y, if (m[x, y]) 0x000000 else 0xFFFFFF)
    return img.toComposeImageBitmap()
}

/** Which platforms each tab shows, and their order: the same setting the phone has. */
@Composable
private fun Platforms() {
    val hidden by Settings.hiddenSources.collectAsState()
    val order by Settings.sourceOrder.collectAsState()
    val desktop = DESKTOP_SOURCES
    Tab.entries.forEach { tab ->
        Label(when (tab) { Tab.VIDEO -> S.video; Tab.MUSIC -> S.music; Tab.LIVE -> S.live })
        val bar = order.filter { tab.has(it) && it in desktop }
        bar.forEachIndexed { i, id ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(id !in hidden, onCheckedChange = { Settings.setSourceShown(id, it) })
                Text(desktopSourceName(id), Modifier.weight(1f))
                IconButton(onClick = { moveWithin(id, -1, desktop) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, S.moveUp) }
                IconButton(onClick = { moveWithin(id, 1, desktop) }, enabled = i < bar.size - 1) { Icon(Icons.Default.KeyboardArrowDown, S.moveDown) }
            }
        }
    }
}

/** Platforms the desktop app has (no device videos). */
val DESKTOP_SOURCES = SourceId.entries.toSet() - setOf(SourceId.LOCAL)

/** Moves past phone-only platforms too, so one press always moves a visible row. */
private fun moveWithin(id: SourceId, delta: Int, shown: Set<SourceId>) {
    val bar = Settings.sourceOrder.value.filter { it.sameBar(id) }
    var i = bar.indexOf(id) + delta
    Settings.moveSource(id, delta)
    while (i in bar.indices && bar[i] !in shown) {
        Settings.moveSource(id, delta)
        i += delta
    }
}
