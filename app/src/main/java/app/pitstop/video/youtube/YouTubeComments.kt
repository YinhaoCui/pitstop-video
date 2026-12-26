package app.pitstop.video.youtube

import app.pitstop.video.core.Comment
import java.util.UUID
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.Description

/** NewPipe's comments as the app's own (unit-tested). */
object YouTubeComments {
    /** [keep] stores the handle to the replies and returns its cursor. */
    fun comment(i: CommentsInfoItem, keep: (Page) -> String) = Comment(
        id = i.commentId.orEmpty().ifEmpty { UUID.randomUUID().toString() },
        author = i.uploaderName.orEmpty().removePrefix("@"),
        text = i.commentText?.let { if (it.type() == Description.Type.HTML) plain(it.content()) else it.content() }.orEmpty().trim(),
        avatarUrl = i.uploaderAvatars.orEmpty().sortedBy { it.width }.let { a -> a.firstOrNull { it.width >= 80 } ?: a.lastOrNull() }?.url,
        likes = i.likeCount.takeIf { it >= 0 }?.toLong(),
        timeMs = i.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli(),
        timeText = i.textualUploadDate?.ifEmpty { null },
        replyCount = i.replyCount.coerceAtLeast(0),
        repliesCursor = i.replies?.let(keep),
        pinned = i.isPinned,
    )

    private val BREAK = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""</?[a-zA-Z][^>]*>""")
    private val ENTITY = Regex("""&(?:#(\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));""")
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    /** Comment HTML (links, bold, line breaks) as plain text. Tags go first, so an escaped "<b>" someone typed stays. */
    fun plain(html: String): String = html.replace(BREAK, "\n").replace(TAG, "").replace(ENTITY) { m ->
        val (dec, hex, name) = m.destructured
        val code = dec.toIntOrNull() ?: hex.toIntOrNull(16)
        when {
            code == null -> NAMED.getValue(name)
            Character.isValidCodePoint(code) -> String(Character.toChars(code))
            else -> m.value
        }
    }
}
