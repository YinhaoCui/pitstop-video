package app.pitstop.video

import app.pitstop.video.core.HistoryCodec
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val min = 60_000L
    private fun video(id: String, minutes: Long = 20, part: Int? = null) =
        VideoItem(SourceId.YOUTUBE, id, "Video $id", "Someone", durationSec = minutes * 60, part = part)

    @Test fun keepsAtMost500NewestFirst() {
        var list = emptyList<HistoryEntry>()
        for (i in 1..520) list = HistoryRules.record(list, video("v$i"), i.toLong(), enabled = true)
        assertEquals(500, list.size)
        assertEquals("v520", list.first().item.id)
        assertEquals("v21", list.last().item.id)
    }

    @Test fun playingAgainKeepsOnlyTheNewestEntryAndItsPosition() {
        var list = HistoryRules.record(emptyList(), video("a"), 1, true)
        list = HistoryRules.record(list, video("b"), 2, true)
        list = HistoryRules.savePosition(list, video("a"), 5 * min, 20 * min, 3, true)
        list = HistoryRules.record(list, video("a"), 4, true)
        assertEquals(listOf("a", "b"), list.map { it.item.id })
        assertEquals(4L, list.first().playedAtMs)
        assertEquals(5 * min, list.first().positionMs)
        // Another part of the same video is another item.
        list = HistoryRules.record(list, video("a", part = 2), 5, true)
        assertEquals(3, list.size)
    }

    @Test fun aRemovedEntryGoesBackToItsTimeUnlessPlayedAgain() {
        val list = listOf("c" to 3L, "b" to 2L, "a" to 1L).map { (id, at) -> HistoryEntry(video(id), at, positionMs = at * min) }
        val without = HistoryRules.remove(list, video("b"))
        assertEquals(list, HistoryRules.putBack(without, list[1]))
        val again = HistoryRules.record(without, video("b"), 9, true)
        assertEquals(again, HistoryRules.putBack(again, list[1]))
    }

    @Test fun groupsByTheDayItWasPlayedInThePhonesTimeZone() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        fun at(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val list = listOf(
            HistoryEntry(video("c"), at("2026-12-31T00:05")), HistoryEntry(video("b"), at("2026-12-30T23:55")), HistoryEntry(video("a"), at("2026-12-30T08:00")),
        )
        val days = HistoryRules.byDay(list, zone)
        assertEquals(listOf("2026-12-31", "2026-12-30"), days.keys.map { "$it" })
        assertEquals(listOf(listOf("c"), listOf("b", "a")), days.values.map { d -> d.map { it.item.id } })
    }

    @Test fun whichItemsKeepAPosition() {
        assertTrue(HistoryRules.keepsPosition(video("long", 11), 0))
        assertFalse(HistoryRules.keepsPosition(video("short", 9), 0))
        // The player's length counts over the listed one.
        assertTrue(HistoryRules.keepsPosition(video("x", 1), 11 * min))
        assertFalse(HistoryRules.keepsPosition(VideoItem(SourceId.YOUTUBE, "nolength", "t"), 0))
        assertFalse(HistoryRules.keepsPosition(VideoItem(SourceId.NETEASE, "1", "Song", durationSec = 3600), 3600_000))
        assertFalse(HistoryRules.keepsPosition(VideoItem(SourceId.YT_MUSIC, "1", "Long mix", durationSec = 3600), 3600_000))
        assertFalse(HistoryRules.keepsPosition(VideoItem(SourceId.TWITCH, "t", "Live", durationSec = 7200), 7200_000))

        val song = VideoItem(SourceId.NETEASE, "1", "Song", durationSec = 3600)
        val list = HistoryRules.record(emptyList(), song, 1, true)
        assertSame(list, HistoryRules.savePosition(list, song, 30 * min, 60 * min, 2, true))
        assertNull(HistoryRules.resumePosition(list, song))
    }

    @Test fun lastFivePercentCountsAsFinished() {
        val v = video("a", 100)
        var list = HistoryRules.savePosition(emptyList(), v, 50 * min, 100 * min, 1, true)
        assertEquals(50 * min, HistoryRules.resumePosition(list, v))
        list = HistoryRules.savePosition(list, v, 94 * min, 100 * min, 2, true)
        assertEquals(94 * min, HistoryRules.resumePosition(list, v))
        list = HistoryRules.savePosition(list, v, 95 * min, 100 * min, 3, true)
        assertNull(HistoryRules.resumePosition(list, v))
        assertEquals(1, list.size)
        assertTrue(HistoryRules.finished(95, 100))
        assertFalse(HistoryRules.finished(94, 100))
        assertFalse(HistoryRules.finished(10, 0))
    }

    @Test fun nothingIsRecordedWhenDisabled() {
        val list = HistoryRules.record(emptyList(), video("a"), 1, true)
        assertSame(list, HistoryRules.record(list, video("b"), 2, enabled = false))
        assertSame(list, HistoryRules.savePosition(list, video("a"), 5 * min, 20 * min, 3, enabled = false))
        assertEquals(emptyList<HistoryEntry>(), HistoryRules.remove(list, video("a")))
    }

    @Test fun jsonRoundTrip() {
        val list = listOf(
            HistoryEntry(video("a", part = 3).copy(thumbnailUrl = "https://t/x.jpg", authorId = "UC1"), 1_700_000_000_000, 123_456, 1_200_000),
            HistoryEntry(VideoItem(SourceId.NETEASE, "9", "Song"), 1_600_000_000_000),
        )
        assertEquals(list, HistoryCodec.decode(HistoryCodec.encode(list)))
        // Unknown sources and broken entries are skipped.
        val text = """[{"item":{"source":"MARS","id":"1","title":"x"},"playedAt":1},{"nope":1},""" +
            HistoryCodec.encode(list.take(1)).removePrefix("[")
        assertEquals(list.take(1), HistoryCodec.decode(text))
    }

    @Test fun mergeKeepsTheNewestEntryPerItem() {
        val a = listOf(HistoryEntry(video("x"), 10, 5 * min), HistoryEntry(video("y"), 5))
        val b = listOf(HistoryEntry(video("x"), 20), HistoryEntry(video("z"), 15))
        val merged = HistoryRules.merge(a, b)
        assertEquals(listOf("x", "z", "y"), merged.map { it.item.id })
        assertEquals(20L, merged.first().playedAtMs)
        assertNull(merged.first().positionMs)
        val many = (1..600).map { HistoryEntry(video("m$it"), it.toLong()) }
        assertEquals(500, HistoryRules.merge(many, a).size)
    }
}
