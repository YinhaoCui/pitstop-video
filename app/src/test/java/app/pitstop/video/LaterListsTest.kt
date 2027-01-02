package app.pitstop.video

import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.Reorder
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaterListsTest {
    private val video = VideoItem(SourceId.YOUTUBE, "v1", "Video")
    private val song = VideoItem(SourceId.NETEASE, "s1", "Song")
    private val live = VideoItem(SourceId.TWITCH, "room", "Live")

    @Test fun videosAndSongsGoToTheirOwnList() {
        assertEquals(LaterLists.WATCH, LaterLists.idFor(video))
        assertEquals(LaterLists.LISTEN, LaterLists.idFor(song))
        val both = LaterItems().with(LaterLists.WATCH, listOf(video)).with(LaterLists.LISTEN, listOf(song))
        assertEquals(listOf(video), both.of(LaterLists.WATCH))
        assertEquals(listOf(song), both.of(LaterLists.LISTEN))
    }

    @Test fun finishedAtNinetyPercentOfAKnownLength() {
        assertFalse(LaterLists.finished(89_000, 100_000))
        assertTrue(LaterLists.finished(90_000, 100_000))
        assertTrue(LaterLists.finished(100_000, 100_000))
        // Unknown length (live, still loading): never finished.
        assertFalse(LaterLists.finished(5_000, 0))
        assertFalse(LaterLists.finished(5_000, -9_223_372_036_854_775_807L))
    }

    @Test fun aMultiPartVideoCompletesAfterItsLastPart() {
        val p1 = VideoItem(SourceId.BILIBILI, "BV1", "Talk", part = 1)
        val p2 = p1.copy(part = 2)
        val other = VideoItem(SourceId.BILIBILI, "BV2", "Other")
        val queue = listOf(p1, p2, other)
        assertNull(LaterLists.completes(queue, 0))
        assertEquals(p2, LaterLists.completes(queue, 1))
        assertEquals(other, LaterLists.completes(queue, 2))
        assertNull(LaterLists.completes(queue, 3))
        assertNull(LaterLists.completes(listOf(live), 0))
    }

    @Test fun addSkipsRepeatsAndRemoveTakesEveryPart() {
        val whole = VideoItem(SourceId.BILIBILI, "BV1", "Talk")
        val list = LaterLists.add(emptyList(), listOf(whole, video, whole.copy(title = "again")))
        assertEquals(listOf(whole, video), list)
        assertTrue(LaterLists.contains(list, whole.copy(part = 2)))
        assertEquals(listOf(video), LaterLists.remove(list, listOf(whole.copy(part = 3))))
    }

    @Test fun putBackReturnsToItsPlaceOnce() {
        val (a, b, c) = listOf("a", "b", "c").map { VideoItem(SourceId.YOUTUBE, it, it) }
        assertEquals(listOf(a, b, c), LaterLists.putBack(listOf(a, c), 1, b))
        assertEquals(listOf(a, b), LaterLists.putBack(listOf(a), 5, b))
        assertEquals(listOf(a, b), LaterLists.putBack(listOf(a, b), 0, b))
    }

    @Test fun moveShiftsTheRestAndFollowsThePlayingItem() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), Reorder.move(l, 0, 2))
        assertEquals(listOf("a", "d", "b", "c"), Reorder.move(l, 3, 1))
        assertEquals(l, Reorder.move(l, 0, 4))
        // Playing "b" (index 1):
        assertEquals(Reorder.move(l, 0, 2).indexOf("b"), Reorder.follow(1, 0, 2))
        assertEquals(Reorder.move(l, 3, 1).indexOf("b"), Reorder.follow(1, 3, 1))
        assertEquals(Reorder.move(l, 1, 3).indexOf("b"), Reorder.follow(1, 1, 3))
        assertEquals(Reorder.move(l, 2, 3).indexOf("b"), Reorder.follow(1, 2, 3))
    }
}
