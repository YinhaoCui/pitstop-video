package app.pitstop.video.bilibili

import app.pitstop.video.core.Comment
import app.pitstop.video.core.CommentPage
import org.json.JSONArray
import org.json.JSONObject

/** Pure parsing of Bilibili's comment answers (no Android types; unit-tested). */
object BiliComments {
    /** Comments turned off: by the platform (or no such video), by the uploader. */
    val CLOSED = setOf(12002, 12061)

    /** Replies asked for at a time. */
    const val REPLIES = 20

    private const val ALPHABET = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
    private const val XOR = 23442827791579L
    private const val MASK = (1L shl 51) - 1

    /** The number (av) behind a BV id, which the comment API wants; computed, so it costs no request. Null for other ids. */
    fun aid(bvid: String): Long? {
        if (bvid.length != 12 || !bvid.startsWith("BV1")) return null
        val c = bvid.toCharArray()
        c[3] = c[9].also { c[9] = c[3] }
        c[4] = c[7].also { c[7] = c[4] }
        var n = 0L
        for (i in 3 until c.size) n = n * ALPHABET.length + ALPHABET.indexOf(c[i]).also { if (it < 0) return null }
        return (n and MASK) xor XOR
    }

    /**
     * One page of comments; the pinned ones come with the [first]. Visitors who aren't [signedIn] get
     * three comments and "that was all", however many [CommentPage.total] says there are.
     */
    fun page(d: JSONObject, first: Boolean, signedIn: Boolean): CommentPage {
        val cursor = d.optJSONObject("cursor")
        val pinned = if (first) comments(d.optJSONArray("top_replies"), pinned = true) else emptyList()
        val items = (pinned + comments(d.optJSONArray("replies"))).distinctBy { it.id }
        val next = cursor?.optJSONObject("pagination_reply")?.optString("next_offset")?.ifEmpty { null }
            ?.takeIf { !cursor.optBoolean("is_end") }
        val total = cursor?.optLong("all_count")?.takeIf { it > 0 }
        return CommentPage(items, next, total, signInForMore = !signedIn && next == null && (total ?: 0) > items.sumOf { 1L + it.replyCount })
    }

    /** One page (from 1) of the replies to [root]. Visitors only get the first page: the later ones come back empty. */
    fun replies(d: JSONObject, root: String, page: Int, signedIn: Boolean): CommentPage {
        val items = comments(d.optJSONArray("replies"))
        val count = d.optJSONObject("page")?.optInt("count") ?: 0
        val more = items.isNotEmpty() && page * REPLIES < count
        return CommentPage(items, if (more && signedIn) "$root|${page + 1}" else null, count.toLong(), signInForMore = more && !signedIn)
    }

    private fun comments(list: JSONArray?, pinned: Boolean = false): List<Comment> =
        (0 until (list?.length() ?: 0)).mapNotNull { list!!.optJSONObject(it) }.mapNotNull { comment(it, pinned) }

    private fun comment(o: JSONObject, pinned: Boolean): Comment? {
        val id = o.optLong("rpid").takeIf { it > 0 }?.toString() ?: return null
        val member = o.optJSONObject("member")
        val replies = o.optInt("rcount")
        return Comment(
            id = id,
            author = member?.optString("uname").orEmpty(),
            text = unescape(o.optJSONObject("content")?.optString("message").orEmpty()).trim(),
            avatarUrl = avatar(member?.optString("avatar")),
            likes = o.optLong("like"),
            timeMs = o.optLong("ctime").takeIf { it > 0 }?.times(1000),
            replyCount = replies,
            repliesCursor = if (replies > 0) "$id|1" else null,
            pinned = pinned,
        )
    }

    /** Only entities: unlike [BiliText.clean] this keeps what a viewer typed between < and >. */
    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&amp;", "&")

    /** A small square one over https (the originals can be several hundred KB). */
    private fun avatar(url: String?): String? {
        val abs = url?.ifBlank { null }?.let { if (it.startsWith("//")) "https:$it" else it.replaceFirst("http://", "https://") } ?: return null
        return if ("hdslb.com/" in abs && '@' !in abs) "$abs@96w_96h_1c.jpg" else abs
    }
}
