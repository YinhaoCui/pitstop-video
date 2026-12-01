package app.pitstop.video

import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.Creator
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistTest {
    private fun item(source: SourceId, author: String?, authorId: String?) = VideoItem(source, "v", "t", author = author, authorId = authorId)
    private fun target(i: VideoItem) = i.authorId?.let { Creator(i.source, it, i.author.orEmpty()) }

    private val m = BlockMatcher(listOf(Creator(SourceId.BILIBILI, "42", "瓶子君152"), Creator(SourceId.NETEASE, "", "Some Band")))

    private fun blocks(i: VideoItem) = m.blocks(i, target(i))

    @Test
    fun matchesTheCreatorIdOnBothSidesOfAPlatform() {
        assertTrue(blocks(item(SourceId.BILIBILI, "renamed", "42")))
        assertTrue(blocks(item(SourceId.BILI_MUSIC, "瓶子君152", "42")))
        assertFalse(blocks(item(SourceId.YOUTUBE, "瓶子君152", "42")))
    }

    @Test
    fun nameMatchesOnlyItemsWithoutTheirOwnId() {
        // A list that gives only the name.
        assertTrue(blocks(item(SourceId.BILIBILI, " 瓶子君152 ", null)))
        // Same name, another person's id: not blocked.
        assertFalse(blocks(item(SourceId.BILIBILI, "瓶子君152", "7")))
    }

    @Test
    fun creatorBlockedByNameAloneMatchesByName() {
        assertTrue(blocks(item(SourceId.NETEASE, "some band", "99")))
        assertFalse(blocks(item(SourceId.NETEASE, "Other", "99")))
    }

    @Test
    fun sameCreatorIsRecognised() {
        assertTrue(BlockMatcher.same(Creator(SourceId.YT_MUSIC, "c", "A"), Creator(SourceId.YOUTUBE, "c", "B")))
        assertFalse(BlockMatcher.same(Creator(SourceId.YOUTUBE, "c", "A"), Creator(SourceId.YOUTUBE, "d", "A")))
        assertTrue(BlockMatcher.same(Creator(SourceId.NETEASE, "", "A"), Creator(SourceId.NETEASE, "", " a")))
    }
}
