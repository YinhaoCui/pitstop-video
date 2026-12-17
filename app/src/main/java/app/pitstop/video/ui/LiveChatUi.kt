package app.pitstop.video.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pitstop.video.R
import app.pitstop.video.core.ChatFilter
import app.pitstop.video.core.Settings
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.core.ChatMessage
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.live.ChatEvent
import kotlinx.coroutines.launch

/**
 * A live room's chat (弹幕), newest at the bottom. Follows new messages while at the bottom; after
 * scrolling up it stays put and a "New messages" button jumps back down. Connects only while shown.
 */
@Composable
fun LiveChatPanel(graph: AppGraph, item: VideoItem, modifier: Modifier = Modifier, settingsButton: Boolean = false) {
    // A frame, so it's clear where the chat area starts and ends.
    val framed = modifier
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
        .clip(MaterialTheme.shapes.large)
    if (!graph.liveChat.supports(item)) {
        Box(framed.padding(16.dp)) { Text(S.liveChatNone, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }
    val scale by Settings.chatTextScale.collectAsStateWithLifecycle()
    val messages = remember(item.source, item.id) { mutableStateListOf<ChatMessage>() }
    var status by remember(item.source, item.id) { mutableStateOf<ChatEvent>(ChatEvent.Connecting) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val atBottom by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= list.layoutInfo.totalItemsCount - 2
        }
    }
    var unseen by remember(item.source, item.id) { mutableStateOf(false) }
    val blockedWords by Settings.chatBlockedWords.collectAsStateWithLifecycle()
    val blocked = remember(blockedWords) { ChatFilter.prepare(blockedWords) }
    val currentBlocked by rememberUpdatedState(blocked)
    var hidden by remember(item.source, item.id) { mutableStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var blockFrom by remember { mutableStateOf<String?>(null) }
    // A new word also clears what is already shown.
    LaunchedEffect(blocked) {
        val before = messages.size
        messages.removeAll { ChatFilter.blocked(it, blocked) }
        hidden += before - messages.size
    }
    LaunchedEffect(item.source, item.id) {
        graph.liveChat.events(item).collect { e ->
            if (e is ChatEvent.Message) {
                if (ChatFilter.blocked(e.message, currentBlocked)) { hidden++; return@collect }
                val follow = atBottom
                messages += e.message
                // Busy rooms send hundreds a minute: keep the latest ones.
                if (messages.size > MAX_MESSAGES) messages.removeRange(0, messages.size - MAX_MESSAGES)
                if (follow) list.scrollToItem(messages.size) else unseen = true
            } else status = e
        }
    }
    LaunchedEffect(atBottom) { if (atBottom) unseen = false }
    if (editing) ChatSettingsDialog(onDismiss = { editing = false })
    blockFrom?.let { text -> AddBlockedWordDialog(text, onDismiss = { blockFrom = null }) }

    Column(framed) {
    // Signed out, Bilibili hides other viewers' names.
    val note = when {
        item.source == app.pitstop.video.core.SourceId.BILI_LIVE && graph.biliCookies.get("SESSDATA") == null -> S.liveChatNamesHidden
        hidden > 0 -> S.chatHiddenCount(hidden)
        else -> ""
    }
    if (note.isNotEmpty() || settingsButton) Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(note, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (settingsButton) IconButton(onClick = { editing = true }) { Icon(painterResource(R.drawable.ic_settings), S.chatSettings) }
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(key = "status") {
                val text = when (status) {
                    ChatEvent.Connecting -> S.liveChatConnecting
                    ChatEvent.Retrying -> S.liveChatRetrying
                    else -> if (messages.isEmpty()) S.liveChatQuiet else null
                }
                if (text != null) Text(
                    text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(messages) { m ->
                // Long-press: block (part of) this message's text.
                Box(Modifier.combinedClickable(onClick = {}, onLongClick = { blockFrom = m.text })) { ChatRow(m, scale) }
            }
        }
        ChatScrollbar(list, Modifier.align(Alignment.CenterEnd))
        if (unseen && !atBottom) SmallFloatingActionButton(
            onClick = { unseen = false; scope.launch { list.animateScrollToItem(messages.size) } },
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
        ) { Text(S.liveChatNew, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge) }
    }
    }
}

@Composable
private fun ChatRow(m: ChatMessage, scale: Float) {
    fun TextStyle.scaled() = copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    val body = MaterialTheme.typography.bodyMedium.scaled()
    val label = MaterialTheme.typography.labelLarge.scaled()
    val nameColor = m.color?.let { Color(0xFF000000 or it.toLong()) }?.takeIf { readable(it) } ?: MaterialTheme.colorScheme.primary
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(m.user.ifEmpty { "?" }) }
        append("  ")
        append(m.text)
    }
    if (m.kind == ChatMessage.Kind.SUPER_CHAT) {
        Column(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 22.dp, top = 4.dp, bottom = 4.dp)
                .background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.medium)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row {
                Text(m.user, style = label, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.weight(1f))
                m.price?.let { Text(it, style = label, color = MaterialTheme.colorScheme.onTertiaryContainer) }
            }
            Text(m.text, style = body, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    } else {
        // Room on the right for the scrollbar.
        Text(text, Modifier.fillMaxWidth().padding(start = 12.dp, end = 22.dp, top = 2.dp, bottom = 2.dp), style = body)
    }
}

/** Chat settings (all live rooms): text size, and the blocked words (remove words, add new ones). */
@Composable
internal fun ChatSettingsDialog(onDismiss: () -> Unit) {
    val words by Settings.chatBlockedWords.collectAsStateWithLifecycle()
    val scale by Settings.chatTextScale.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    fun add() {
        if (input.isNotBlank()) Settings.setChatBlockedWords(words + input.trim())
        input = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.chatSettings) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(S.chatTextSize, style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("A", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = scale, onValueChange = Settings::setChatTextScale,
                        valueRange = Settings.CHAT_SCALE_MIN..Settings.CHAT_SCALE_MAX, steps = 9,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Text("A", style = MaterialTheme.typography.titleLarge)
                }
                ChatRow(ChatMessage(S.liveChat, S.chatTextPreview), scale)
                Text(S.chatBlockedWords, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall)
                Text(S.chatBlockedText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        input, { input = it }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(S.chatBlockedAdd) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                    )
                    TextButton(onClick = ::add, enabled = input.isNotBlank()) { Text(S.add) }
                }
                if (words.isEmpty()) Text(S.chatBlockedNone, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(top = 8.dp)) {
                    items(words) { w ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(w, Modifier.weight(1f))
                            IconButton(onClick = { Settings.setChatBlockedWords(words - w) }) {
                                Icon(painterResource(R.drawable.ic_close), S.remove)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(S.done) } },
    )
}

/** From a long-pressed message: its text, trimmed down to the part to block. */
@Composable
private fun AddBlockedWordDialog(text: String, onDismiss: () -> Unit) {
    var word by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(0, text.length))) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.chatBlockedAdd) },
        text = {
            Column {
                Text(S.chatBlockedText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { Settings.setChatBlockedWords(Settings.chatBlockedWords.value + word.text.trim()); onDismiss() },
                enabled = word.text.isNotBlank(),
            ) { Text(S.chatBlockedWords) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

/**
 * A scrollbar on the right edge of the chat: shows where in the kept messages you are, and can be
 * dragged (or tapped) to jump there. Hidden while everything fits.
 */
@Composable
private fun ChatScrollbar(list: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val info = list.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total == 0 || visible.isEmpty() || (visible.size >= total && list.firstVisibleItemScrollOffset == 0 && !list.canScrollForward)) return
    // Item-based estimate: how much of the list shows, and how far down it starts.
    val shown = visible.size.toFloat() / total
    val first = list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset.toFloat() / (visible.first().size.coerceAtLeast(1))
    val start = (first / total).coerceIn(0f, 1f - shown.coerceAtMost(1f))
    val thumb = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val track = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)
    fun jump(y: Float, height: Int) {
        val f = (y / height.coerceAtLeast(1)).coerceIn(0f, 1f)
        scope.launch { list.scrollToItem(((total - 1) * f).toInt()) }
    }
    Box(
        modifier.fillMaxHeight().width(20.dp)
            .pointerInput(total) { detectTapGestures { jump(it.y, size.height) } }
            .pointerInput(total) { detectVerticalDragGestures { change, _ -> change.consume(); jump(change.position.y, size.height) } }
            .drawBehind {
                val w = 4.dp.toPx()
                val x = size.width - w - 3.dp.toPx()
                val pad = 4.dp.toPx()
                val h = size.height - 2 * pad
                drawRoundRect(track, androidx.compose.ui.geometry.Offset(x, pad), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
                val th = (h * shown).coerceIn(24.dp.toPx(), h)
                val ty = pad + (h - th) * (start / (1f - shown).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
                drawRoundRect(thumb, androidx.compose.ui.geometry.Offset(x, ty), androidx.compose.ui.geometry.Size(w, th), androidx.compose.ui.geometry.CornerRadius(w / 2))
            },
    )
}

/** Names in very light or very dark colours would vanish on one of the themes: use the accent instead. */
private fun readable(c: Color): Boolean {
    val l = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
    return l in 0.25f..0.8f
}

/** The most recent messages kept; older ones drop off the top. */
private const val MAX_MESSAGES = 200
