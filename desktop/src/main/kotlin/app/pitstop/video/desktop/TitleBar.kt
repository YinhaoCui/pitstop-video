package app.pitstop.video.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowState
import app.pitstop.video.core.S
import app.pitstop.video.core.Settings
import java.awt.Cursor
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window

/**
 * The app's own title bar (the window is undecorated): name, the search box of the open platform,
 * and minimise / maximise / close. Drag it to move the window; double-click to maximise.
 */
@Composable
fun FrameWindowScope.TitleBar(app: AppState, state: WindowState, onClose: () -> Unit) {
    val maximize = remember(window) { Maximizer(window) }
    Row(
        Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WindowDraggableArea(Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { maximize.toggle() })
        }) {
            Row(Modifier.fillMaxSize().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.appName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
            }
        }
        TitleSearch(app, Modifier.widthIn(min = 220.dp, max = 460.dp).weight(1.2f, fill = false))
        WindowDraggableArea(Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { maximize.toggle() })
        }) { Box(Modifier.fillMaxSize()) }
        WindowButton(Icons.Default.Remove, S.minimize) { state.isMinimized = true }
        WindowButton(if (maximize.maximized) Icons.Default.FilterNone else Icons.Default.CropSquare, if (maximize.maximized) S.restore else S.maximize) { maximize.toggle() }
        WindowButton(Icons.Default.Close, S.close, danger = true, onClick = onClose)
    }
}

@Composable
private fun WindowButton(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val bg = when {
        !hovered -> Color.Transparent
        danger -> Color(0xFFE81123)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    Box(
        Modifier.width(46.dp).fillMaxHeight().background(bg).hoverable(hover).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(16.dp), tint = if (hovered && danger) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}

/** One search box for the whole window: it searches the platform open in the current tab. */
@Composable
private fun TitleSearch(app: AppState, modifier: Modifier) {
    val tab = app.section.tab
    val source = tab?.let { app.sourceOf(it) }
    if (tab == null || source == null || !source.supportsSearch) {
        Spacer(modifier)
        return
    }
    var text by remember(source.id) { mutableStateOf("") }
    fun submit() {
        val q = text.trim()
        if (q.isEmpty()) return
        Settings.addSearch(q)
        app.watching = false
        app.push(tab, Page.SearchPg(source, q))
    }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(colors.surfaceContainerHighest).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(S.searchIn(desktopSourceName(source.id)), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { submit(); true } else false
                },
            )
        }
        if (text.isNotEmpty()) Icon(Icons.Default.Close, S.close, Modifier.size(16.dp).clickable { text = "" }, tint = colors.onSurfaceVariant)
    }
}

/**
 * Maximise for an undecorated window: fills the screen's work area (the taskbar stays visible,
 * which the system maximise of an undecorated window doesn't do) and restores the old bounds.
 */
private class Maximizer(private val window: Window) {
    private var restore: Rectangle? = null
    var maximized by mutableStateOf(false)
        private set

    fun toggle() {
        val old = restore
        if (old != null) {
            window.bounds = old
            restore = null
            maximized = false
        } else {
            val gc = window.graphicsConfiguration
            val screen = gc.bounds
            val insets = Toolkit.getDefaultToolkit().getScreenInsets(gc)
            restore = window.bounds
            window.bounds = Rectangle(
                screen.x + insets.left, screen.y + insets.top,
                screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom,
            )
            maximized = true
        }
    }
}

/** Invisible borders that resize the undecorated window, like the system frame does. */
@Composable
fun BoxScope.ResizeEdges(window: Window) {
    val edge = 5.dp
    val corner = 8.dp
    fun Modifier.resize(cursor: Int, left: Boolean = false, top: Boolean = false, right: Boolean = false, bottom: Boolean = false) =
        pointerHoverIcon(PointerIcon(Cursor(cursor))).pointerInput(Unit) {
            var start = Rectangle()
            var from = java.awt.Point()
            detectDragGestures(
                onDragStart = { start = window.bounds; from = MouseInfo.getPointerInfo().location },
            ) { change, _ ->
                change.consume()
                val p = MouseInfo.getPointerInfo().location
                val dx = p.x - from.x
                val dy = p.y - from.y
                val min = window.minimumSize
                var x = start.x
                var y = start.y
                var w = start.width
                var h = start.height
                if (right) w = maxOf(min.width, start.width + dx)
                if (bottom) h = maxOf(min.height, start.height + dy)
                if (left) { w = maxOf(min.width, start.width - dx); x = start.x + start.width - w }
                if (top) { h = maxOf(min.height, start.height - dy); y = start.y + start.height - h }
                window.setBounds(x, y, w, h)
            }
        }
    Box(Modifier.align(Alignment.CenterStart).width(edge).fillMaxHeight().resize(Cursor.W_RESIZE_CURSOR, left = true))
    Box(Modifier.align(Alignment.CenterEnd).width(edge).fillMaxHeight().resize(Cursor.E_RESIZE_CURSOR, right = true))
    Box(Modifier.align(Alignment.TopCenter).height(edge).fillMaxWidth().resize(Cursor.N_RESIZE_CURSOR, top = true))
    Box(Modifier.align(Alignment.BottomCenter).height(edge).fillMaxWidth().resize(Cursor.S_RESIZE_CURSOR, bottom = true))
    Box(Modifier.align(Alignment.TopStart).size(corner).resize(Cursor.NW_RESIZE_CURSOR, left = true, top = true))
    Box(Modifier.align(Alignment.TopEnd).size(corner).resize(Cursor.NE_RESIZE_CURSOR, right = true, top = true))
    Box(Modifier.align(Alignment.BottomStart).size(corner).resize(Cursor.SW_RESIZE_CURSOR, left = true, bottom = true))
    Box(Modifier.align(Alignment.BottomEnd).size(corner).resize(Cursor.SE_RESIZE_CURSOR, right = true, bottom = true))
}
