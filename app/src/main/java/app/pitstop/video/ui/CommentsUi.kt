package app.pitstop.video.ui

import ui.feice.mochi.theme.MochiTheme
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pitstop.video.AppGraph
import app.pitstop.video.core.Comment
import app.pitstop.video.core.CommentPage
import app.pitstop.video.core.S
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A list that grows page by page: the video's comments, or the replies to one of them ([first] = where it starts). */
private class CommentList(private val first: String?, private val load: suspend (String?) -> CommentPage) {
    var items by mutableStateOf(emptyList<Comment>())
        private set
    /** The page loaded last; null before the first one. */
    var last by mutableStateOf<CommentPage?>(null)
        private set
    var total by mutableStateOf<Long?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var loading = false
    val hasMore get() = last.let { it == null || it.next != null }

    suspend fun more() {
        if (loading || !hasMore) return
        loading = true
        error = null
        try {
            runCatchingCancellable { load(last.let { if (it == null) first else it.next }) }.fold(
                { page ->
                    // Hot lists shift while being read: a comment can come twice, and a page with nothing new is the end.
                    val all = (items + page.items).distinctBy { it.id }
                    last = if (all.size == items.size) page.copy(next = null) else page
                    items = all
                    total = total ?: page.total
                },
                { e -> error = e.message ?: e.javaClass.simpleName },
            )
        } finally {
            loading = false
        }
    }
}

/** [item]'s comments, read-only, over the lower part of the screen so the video stays in view above. */
@Composable
internal fun CommentsSheet(graph: AppGraph, item: VideoItem, onDismiss: () -> Unit) {
    val source = remember(item.source) { graph.sources.firstOrNull { it.id == item.source } } ?: return
    val list = remember(item.source, item.id) { CommentList(null) { source.comments(item, it) } }
    // Opened replies, by comment id.
    val threads = remember(item.source, item.id) { mutableStateMapOf<String, CommentList>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(list) { list.more() }
    AppFixedSheet(S.comments + (list.total?.let { " ${S.shortCount(it)}" } ?: ""), onDismiss, half = true) {
        Column(Modifier.fillMaxSize()) {
            val page = list.last
            if (list.items.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                val error = list.error
                when {
                    error != null -> LoadFailed(error) { scope.launch { list.more() } }
                    page == null -> Spinner()
                    else -> Text(
                        if (page.closed) S.commentsClosed else if (page.signInForMore) S.commentsSignIn else S.commentsNone,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else LazyColumn(Modifier.fillMaxSize()) {
                list.items.forEach { c ->
                    item(key = c.id) {
                        CommentRow(graph, item, c, onReplies = c.repliesCursor?.let { cursor ->
                            {
                                if (threads.remove(c.id) == null) {
                                    val replies = CommentList(cursor) { source.commentReplies(item, it ?: cursor) }
                                    threads[c.id] = replies
                                    scope.launch { replies.more() }
                                }
                            }
                        })
                    }
                    threads[c.id]?.let { replies(graph, item, c.id, it, scope) }
                }
                if (list.hasMore) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        val error = list.error
                        if (error != null) LoadFailed(error) { scope.launch { list.more() } }
                        else {
                            Spinner(size = 28.dp)
                            LaunchedEffect(list.items.size) { list.more() }
                        }
                    }
                } else if (page?.signInForMore == true) item(key = "signIn") { SignInNote(Modifier.padding(20.dp)) }
            }
        }
    }
}

/** The replies under comment [id], indented; the next ones load on a tap, so the comments below stay in reach. */
private fun LazyListScope.replies(graph: AppGraph, item: VideoItem, id: String, thread: CommentList, scope: CoroutineScope) {
    items(thread.items, key = { "$id/${it.id}" }) { CommentRow(graph, item, it, reply = true) }
    val error = thread.error
    val indent = Modifier.padding(start = 60.dp, end = 20.dp)
    when {
        error != null -> item(key = "$id/error") { Box(indent) { LoadFailed(error) { scope.launch { thread.more() } } } }
        thread.last == null -> item(key = "$id/loading") { Spinner(indent.padding(vertical = 8.dp), 24.dp) }
        thread.hasMore -> item(key = "$id/more") {
            TextButton(onClick = { scope.launch { thread.more() } }, modifier = Modifier.padding(start = 48.dp)) { Text(S.commentMoreReplies) }
        }
        thread.last?.signInForMore == true -> item(key = "$id/signIn") { SignInNote(indent.padding(vertical = 8.dp)) }
    }
}

@Composable
private fun SignInNote(modifier: Modifier) =
    Text(S.commentsSignIn, modifier, style = MochiTheme.textStyles.bodySmall, color = MochiTheme.colorScheme.onSurfaceVariant)

@Composable
private fun LoadFailed(message: String, onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MochiTheme.colorScheme.error, style = MochiTheme.textStyles.bodySmall)
        TextButton(onClick = onRetry) { Text(S.retry) }
    }
}

/** One comment, or a [reply] to one: smaller and indented. [onReplies] shows / hides its replies. */
@Composable
private fun CommentRow(graph: AppGraph, item: VideoItem, c: Comment, reply: Boolean = false, onReplies: (() -> Unit)? = null) {
    val quiet = MochiTheme.colorScheme.onSurfaceVariant
    val small = MochiTheme.textStyles.bodySmall
    Row(Modifier.fillMaxWidth().padding(start = if (reply) 60.dp else 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp)) {
        val picture by produceState<Bitmap?>(null, c.avatarUrl) {
            value = c.avatarUrl?.let { graph.thumbnails.load(VideoItem(item.source, "avatar:$it", c.author, thumbnailUrl = it), 96) }
        }
        Box(Modifier.size(if (reply) 24.dp else 32.dp).clip(CircleShape).background(MochiTheme.colorScheme.surfaceContainerHighest)) {
            picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(c.author, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = small, color = quiet)
                (c.timeMs?.let { S.ago(it) } ?: c.timeText)?.let { Text(" · $it", maxLines = 1, style = small, color = quiet) }
                if (c.pinned) Text(S.commentPinned, Modifier.padding(start = 8.dp), maxLines = 1, style = small, color = MochiTheme.colorScheme.primary)
            }
            var open by rememberSaveable { mutableStateOf(false) }
            var long by rememberSaveable { mutableStateOf(false) }
            val toggle = Modifier.clickable { open = !open }
            Text(
                c.text.ifEmpty { S.commentPicture }, (if (long) toggle else Modifier).padding(top = 2.dp),
                style = MochiTheme.textStyles.bodyMedium, maxLines = if (open) Int.MAX_VALUE else SHORT_LINES, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow) long = true },
            )
            if (long) Text(
                if (open) S.commentShowLess else S.commentShowMore, toggle.padding(vertical = 4.dp),
                style = MochiTheme.textStyles.labelMedium, color = quiet,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                c.likes?.takeIf { it > 0 }?.let { Text(S.commentLikes(it), Modifier.padding(top = 4.dp, bottom = 4.dp, end = 12.dp), style = small, color = quiet) }
                if (onReplies != null) Text(
                    S.commentReplies(c.replyCount),
                    Modifier.clip(MochiTheme.shapes.small).clickable(onClick = onReplies).padding(vertical = 10.dp, horizontal = 4.dp),
                    style = MochiTheme.textStyles.labelLarge, color = MochiTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Longer comments are cut here until tapped. */
private const val SHORT_LINES = 6
