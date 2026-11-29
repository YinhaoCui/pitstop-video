package app.pitstop.video.desktop

import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import app.pitstop.video.core.S
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import kotlin.concurrent.thread

/**
 * One copy of the app at a time. The first one holds a lock file and listens on a local port; a
 * second start finds the lock, tells the first one (through that port) to show its window, and quits.
 */
object SingleInstance {
    private var lock: FileLock? = null

    /** True when this process is the only copy; [onShow] then runs whenever another start asks for the window. */
    fun claim(onShow: () -> Unit): Boolean {
        val lockFile = File(DataDirs.root, "instance.lock")
        val portFile = File(DataDirs.root, "instance.port")
        val channel = RandomAccessFile(lockFile, "rw").channel
        val held = runCatching { channel.tryLock() }.getOrNull()
        if (held == null) {
            // Another copy is running: ask it to come forward.
            runCatching {
                val port = portFile.readText().trim().toInt()
                Socket(InetAddress.getLoopbackAddress(), port).use { it.getOutputStream().write("show\n".toByteArray()) }
            }
            channel.close()
            return false
        }
        lock = held
        runCatching {
            val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            portFile.writeText(server.localPort.toString())
            thread(isDaemon = true, name = "single-instance") {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    val line = runCatching { s.getInputStream().bufferedReader().readLine() }.getOrNull()
                    runCatching { s.close() }
                    if (line == "show") onShow()
                }
            }
        }
        return true
    }
}

/** What the window's close button does: ask each time, hide to the tray, or quit. */
enum class CloseAction { ASK, TRAY, QUIT }

object DesktopSettings {
    private val prefs = DesktopContext.getSharedPreferences("desktop", 0)
    private val _closeAction = MutableStateFlow(
        runCatching { CloseAction.valueOf(prefs.getString("close_action", null) ?: "") }.getOrDefault(CloseAction.ASK)
    )
    val closeAction: StateFlow<CloseAction> = _closeAction

    fun setCloseAction(a: CloseAction) {
        prefs.edit().putString("close_action", a.name).apply()
        _closeAction.value = a
    }

    /** The tray tells once that the app is still running there. */
    fun takeTrayHint(): Boolean {
        if (prefs.getBoolean("tray_hint_shown", false)) return false
        prefs.edit().putBoolean("tray_hint_shown", true).apply()
        return true
    }
}

/** The app icon (window and tray): a rounded pink square with a white play triangle. */
object AppIcon : Painter() {
    override val intrinsicSize = Size(64f, 64f)
    override fun DrawScope.onDraw() {
        val w = size.width
        val h = size.height
        drawRoundRect(Color(0xFFE5487A), Offset(w * 0.04f, h * 0.04f), Size(w * 0.92f, h * 0.92f), CornerRadius(w * 0.22f))
        val play = Path().apply {
            moveTo(w * 0.38f, h * 0.28f)
            lineTo(w * 0.74f, h * 0.5f)
            lineTo(w * 0.38f, h * 0.72f)
            close()
        }
        drawPath(play, Color.White)
    }
}

/** Asked on close while the choice is ASK: tray or quit, optionally remembered (Settings can change it later). */
@Composable
fun CloseDialog(onDismiss: () -> Unit, onChoice: (CloseAction) -> Unit) {
    var remember by remember { mutableStateOf(false) }
    fun pick(a: CloseAction) {
        if (remember) DesktopSettings.setCloseAction(a)
        onChoice(a)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.closeTitle) },
        text = {
            Column {
                Text(S.closeText)
                Row(Modifier.clickable { remember = !remember }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(remember, onCheckedChange = { remember = it })
                    Text(S.closeRemember)
                }
            }
        },
        confirmButton = { TextButton(onClick = { pick(CloseAction.TRAY) }) { Text(S.closeToTray) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(S.cancel) }
                TextButton(onClick = { pick(CloseAction.QUIT) }) { Text(S.closeQuit) }
            }
        },
    )
}
