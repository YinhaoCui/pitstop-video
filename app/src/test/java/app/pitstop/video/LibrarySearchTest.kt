package app.pitstop.video

import app.pitstop.video.core.LibraryHit
import app.pitstop.video.core.LibrarySearch
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    private val song = VideoItem(SourceId.NETEASE, "s1", "晴天", author = "周杰伦")
    private val video = VideoItem(SourceId.YOUTUBE, "v1", "Shape of You (Official Video)", author = "Ed Sheeran")
    private val live = VideoItem(SourceId.DOUYU, "room", "ＬＯＬ 排位赛", author = "主播")

    @Test fun everyWordMustMatchTitleOrAuthor() {
        val lists = listOf("Mix" to listOf(song, video, live))
        assertEquals(listOf(song), LibrarySearch.search(lists, "周杰伦 晴天").map { it.item })
        assertEquals(listOf(video), LibrarySearch.search(lists, "sheeran shape").map { it.item })
        assertTrue(LibrarySearch.search(lists, "晴天 sheeran").isEmpty())
    }

    @Test fun ignoresCaseWidthAndSpaces() {
        val lists = listOf("Live" to listOf(live))
        assertEquals(listOf(live), LibrarySearch.search(lists, "lol").map { it.item })
        assertEquals(listOf(live), LibrarySearch.search(lists, "排位 赛").map { it.item })
    }

    @Test fun oneHitPerItemWithEveryListHoldingIt() {
        val lists = listOf("A" to listOf(song), "B" to listOf(video, song), "A" to listOf(song))
        assertEquals(listOf(LibraryHit(song, listOf("A", "B"))), LibrarySearch.search(lists, "晴天"))
    }

    @Test fun blankQueryFindsNothing() {
        assertTrue(LibrarySearch.search(listOf("A" to listOf(song)), "   ").isEmpty())
    }
}
