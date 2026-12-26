package app.pitstop.video

import app.pitstop.video.bilibili.BiliComments
import app.pitstop.video.core.AppLanguage
import app.pitstop.video.core.Strings
import app.pitstop.video.youtube.YouTubeComments
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.Description

class CommentsTest {
    // `data` of x/v2/reply/wbi/main for BV1QiSLzqEJK, signed out (Dec 2026), trimmed; user names and texts replaced.
    private val visitorPage = """{
        "cursor":{"is_begin":true,"prev":0,"next":0,"is_end":true,"pagination_reply":{},"mode":3,"all_count":5840,"name":"热门评论"},
        "replies":[
            {"rpid":328181302384,"oid":117851721634135,"root":0,"parent":0,"count":130,"rcount":128,"ctime":1798300000,"like":2310,
             "member":{"uname":"甲","avatar":"https://i2.hdslb.com/bfs/face/4aaf.jpg"},"content":{"message":"1 &lt; 2 &amp;&amp; <3>"}},
            {"rpid":324295020577,"rcount":256,"ctime":1798270000,"like":9,"member":{"uname":"UP"},"content":{"message":"pinned again"}},
            {"rpid":328222709040,"rcount":0,"ctime":1798310000,"like":0,
             "member":{"uname":"乙","avatar":"http://i0.hdslb.com/bfs/face/b.jpg"},"content":{"message":"","pictures":[{"img_src":"http://i0.hdslb.com/x.jpg"}]}}
        ],
        "top":{"admin":null,"upper":{"rpid":324295020577},"vote":null},
        "top_replies":[
            {"rpid":324295020577,"rcount":256,"ctime":1798270000,"like":9,"member":{"uname":"UP"},"content":{"message":"pinned"},"reply_control":{"is_up_top":true}}
        ]}"""

    @Test fun biliFirstPageForVisitors() {
        val p = BiliComments.page(JSONObject(visitorPage), first = true, signedIn = false)
        assertEquals(listOf("324295020577", "328181302384", "328222709040"), p.items.map { it.id })
        assertEquals(listOf(true, false, false), p.items.map { it.pinned })
        val c = p.items[1]
        assertEquals("1 < 2 && <3>", c.text)
        assertEquals("https://i2.hdslb.com/bfs/face/4aaf.jpg@96w_96h_1c.jpg", c.avatarUrl)
        assertEquals(1_798_300_000_000, c.timeMs)
        assertEquals(2310L, c.likes)
        assertEquals("328181302384|1", c.repliesCursor)
        assertEquals("https://i0.hdslb.com/bfs/face/b.jpg@96w_96h_1c.jpg", p.items[2].avatarUrl)
        assertNull(p.items[2].repliesCursor)
        assertEquals(5840L, p.total)
        assertNull(p.next)
        assertTrue(p.signInForMore)
    }

    @Test fun biliNextPageAndEmptyVideo() {
        val more = """{"cursor":{"is_end":false,"all_count":50,"pagination_reply":{"next_offset":"CAESEDE4"}},"replies":null,
            "top_replies":[{"rpid":1,"member":{},"content":{}}]}"""
        val p = BiliComments.page(JSONObject(more), first = false, signedIn = true)
        assertEquals("CAESEDE4", p.next)
        assertTrue("pinned comments only come with the first page", p.items.isEmpty())
        assertFalse(p.signInForMore)
        val none = BiliComments.page(JSONObject("""{"cursor":{"is_end":true,"all_count":0},"replies":[]}"""), first = true, signedIn = false)
        assertTrue(none.items.isEmpty() && none.next == null && none.total == null && !none.signInForMore)
    }

    @Test fun biliReplies() {
        fun d(count: Int) = JSONObject("""{"page":{"num":1,"size":20,"count":$count},"replies":[{"rpid":7,"root":5,"rcount":0,"member":{"uname":"a"},"content":{"message":"hi"}}]}""")
        assertEquals("5|2", BiliComments.replies(d(128), "5", 1, signedIn = true).next)
        assertNull(BiliComments.replies(d(128), "5", 7, signedIn = true).next)
        // Page 2 comes back empty for visitors.
        BiliComments.replies(d(128), "5", 1, signedIn = false).let { assertNull(it.next); assertTrue(it.signInForMore) }
        assertFalse(BiliComments.replies(d(7), "5", 1, signedIn = false).signInForMore)
    }

    /** Pairs from x/web-interface/view. */
    @Test fun bvToAid() {
        assertEquals(117851755252374, BiliComments.aid("BV1DESEz2E9f"))
        assertEquals(117851721634135, BiliComments.aid("BV1QiSLzqEJK"))
        assertEquals(117839121875959, BiliComments.aid("BV1ZfSszkEgj"))
        assertNull(BiliComments.aid("fav:123"))
        assertNull(BiliComments.aid("BV1DESEz2E9l")) // "l" isn't in the alphabet
    }

    @Test fun youTubeHtmlToPlainText() {
        assertEquals(
            "0:43 best\nI'm <b> & \"ok\" 😀",
            YouTubeComments.plain("""<a href="https://www.youtube.com/watch?v=x&t=43">0:43</a> <b>best</b><br>I&#39;m &lt;b&gt; &amp; &quot;ok&quot; &#x1F600;"""),
        )
        assertEquals("a &lt; b, 1 < 2 <3", YouTubeComments.plain("a &amp;lt; b, 1 < 2 <3"))
    }

    @Test fun youTubeComment() {
        val i = CommentsInfoItem(0, "https://www.youtube.com/watch?v=x", "@someone").apply {
            commentId = "Ugx"; uploaderName = "@someone"; commentText = Description("a<br>b", Description.Type.HTML)
            likeCount = CommentsInfoItem.NO_LIKE_COUNT; textualUploadDate = "2 years ago"
            replyCount = CommentsInfoItem.UNKNOWN_REPLY_COUNT; replies = Page("https://next"); isPinned = true
        }
        val c = YouTubeComments.comment(i) { "cursor of ${it.url}" }
        assertEquals("a\nb", c.text)
        assertEquals("someone", c.author)
        assertNull(c.likes)
        assertNull(c.timeMs)
        assertEquals("2 years ago", c.timeText)
        assertEquals(0, c.replyCount)
        assertEquals("cursor of https://next", c.repliesCursor)
        assertTrue(c.pinned)
    }

    @Test fun countsAndAges() {
        val en = Strings(AppLanguage.EN)
        val zh = Strings(AppLanguage.ZH)
        assertEquals(listOf("999", "1K", "1.2K", "56K", "3.4M"), listOf(999L, 1000L, 1290L, 56_789L, 3_400_000L).map(en::shortCount))
        assertEquals(listOf("9999", "1.2万", "56万", "1亿"), listOf(9999L, 12_345L, 567_890L, 100_000_000L).map(zh::shortCount))
        val day = 86_400_000L
        val now = 2000 * day
        assertEquals(
            listOf("just now", "1 minute ago", "5 hours ago", "29 days ago", "1 month ago", "11 months ago", "2 years ago"),
            listOf(0L, 60_000L, 5 * 3_600_000L, 29 * day, 30 * day, 364 * day, 730 * day).map { en.ago(now - it, now) },
        )
        assertEquals("3 天前", zh.ago(now - 3 * day, now))
    }
}
