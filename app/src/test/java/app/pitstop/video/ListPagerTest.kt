package app.pitstop.video

import app.pitstop.video.core.CREATOR_FEED_PREFIX
import app.pitstop.video.core.FOLLOWED_WORKS_FEED
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.ListPager
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.playsInOrder
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListPagerTest {
    private fun v(id: String) = VideoItem(SourceId.BILIBILI, id, id)

    @Test fun continuesInOrderWithoutRepeats() = runBlocking {
        val pages = mapOf("2" to FeedPage(listOf(v("b"), v("c"), v("d")), "3"), "3" to FeedPage(listOf(v("e"))))
        val pager = ListPager("2") { pages.getValue(it) }
        assertEquals(listOf("c", "d"), pager.more(listOf(v("a"), v("b"))).map { it.id })
        assertEquals(listOf("e"), pager.more(listOf(v("a"))).map { it.id })
        assertNull(pager.next)
        assertEquals(emptyList<VideoItem>(), pager.more(emptyList()))
    }

    @Test fun skipsPagesWithNothingToPlay() = runBlocking {
        val pages = mapOf("2" to FeedPage(listOf(v("blocked")), "3"), "3" to FeedPage(listOf(v("ok")), "4"))
        val pager = ListPager("2") { pages.getValue(it) }
        assertEquals(listOf("ok"), pager.more(emptyList()) { l -> l.filter { it.id != "blocked" } }.map { it.id })
        assertEquals("4", pager.next)
    }

    @Test fun failedPageIsAskedAgain() = runBlocking {
        var fail = true
        val pager = ListPager("2") { if (fail) throw IOException() else FeedPage(listOf(v("a"))) }
        assertTrue(runCatching { pager.more(emptyList()) }.isFailure)
        fail = false
        assertEquals(listOf("a"), pager.more(emptyList()).map { it.id })
    }

    @Test fun followingAndCreatorFeedsPlayInOrder() {
        val source = object : VideoSource {
            override val id = SourceId.BILIBILI
            override val displayName = "test"
            override fun feeds() = emptyList<Feed>()
            override suspend fun load(feed: Feed) = emptyList<VideoItem>()
            override suspend fun search(query: String) = emptyList<VideoItem>()
            override suspend fun resolve(item: VideoItem) = PlayableStream(item.id)
            override fun isFollowingFeed(feed: Feed) = feed.key == "following"
        }
        for (key in listOf("following", FOLLOWED_WORKS_FEED, CREATOR_FEED_PREFIX + "42")) assertTrue(source.playsInOrder(Feed(key, "")))
        assertFalse(source.playsInOrder(Feed("popular", "")))
    }
}
