package app.pitstop.video.player

import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTrackerTest {
    private val min = 60_000L
    private val longVideo = VideoItem(SourceId.YOUTUBE, "long", "Long", durationSec = 40 * 60)
    private val shortVideo = VideoItem(SourceId.YOUTUBE, "short", "Short", durationSec = 5 * 60)
    private val episode = VideoItem(SourceId.PODCASTS, "https://x/ep.mp3", "Episode", durationSec = 5 * 60)
    private val song = VideoItem(SourceId.NETEASE, "1", "Song", durationSec = 4 * 60)
    private val live = VideoItem(SourceId.TWITCH, "t", "Live")

    private fun at(item: VideoItem, positionMs: Long, durationMs: Long?) = HistoryEntry(item, 1, positionMs, durationMs)

    @Test fun anotherItemResumesWhereItWasLeft() {
        assertEquals(12 * min, HistoryPlan.startAt(longVideo, at(longVideo, 12 * min, 40 * min), sameItem = false, givenMs = 0, enabled = true))
        // Podcasts resume whatever their length.
        assertEquals(2 * min, HistoryPlan.startAt(episode, at(episode, 2 * min, 5 * min), false, 0, true))
        // Never mentioned: from the start.
        assertEquals(0L, HistoryPlan.startAt(longVideo, null, false, 0, true))
    }

    @Test fun songsLiveAndShortVideosStartFromTheBeginning() {
        assertEquals(0L, HistoryPlan.startAt(song, at(song, 2 * min, 4 * min), false, 0, true))
        assertEquals(0L, HistoryPlan.startAt(live, at(live, 2 * min, 0), false, 0, true))
        assertEquals(0L, HistoryPlan.startAt(shortVideo, at(shortVideo, 2 * min, 5 * min), false, 0, true))
    }

    @Test fun theLastFivePercentCountsAsFinished() {
        assertEquals(0L, HistoryPlan.startAt(longVideo, at(longVideo, 38 * min, 40 * min), false, 0, true))
        assertEquals(37 * min, HistoryPlan.startAt(longVideo, at(longVideo, 37 * min, 40 * min), false, 0, true))
    }

    @Test fun aGivenPlaceWins() {
        val saved = at(longVideo, 12 * min, 40 * min)
        // The queue of last time restored, a reconnect or another quality: the same item keeps the hub's place.
        assertEquals(30 * min, HistoryPlan.startAt(longVideo, saved, sameItem = true, givenMs = 30 * min, enabled = true))
        // A one-item queue on repeat starts again from 0, not from the saved place.
        assertEquals(0L, HistoryPlan.startAt(longVideo, saved, sameItem = true, givenMs = 0, enabled = true))
        assertEquals(5 * min, HistoryPlan.startAt(longVideo, saved, sameItem = false, givenMs = 5 * min, enabled = true))
    }

    @Test fun nothingResumesWhileHistoryIsOff() {
        assertEquals(0L, HistoryPlan.startAt(longVideo, at(longVideo, 12 * min, 40 * min), false, 0, enabled = false))
    }

    @Test fun whatIsSaved() {
        assertEquals(90_000L, HistoryPlan.placeToSave(holdsItem = true, ended = false, positionMs = 90_000, durationMs = 600_000))
        // Still loading / the restored queue not started: the player's position isn't this item's.
        assertNull(HistoryPlan.placeToSave(holdsItem = false, ended = false, positionMs = 90_000, durationMs = 600_000))
        // At the very start: nothing, so a saved place isn't wiped before the item seeks to it.
        assertNull(HistoryPlan.placeToSave(true, false, 0, 600_000))
        // Played to the end: saved at the end (which clears the place).
        assertEquals(600_000L, HistoryPlan.placeToSave(true, ended = true, positionMs = 0, durationMs = 600_000))
    }

    @Test fun recordedOncePerStart() {
        assertTrue(HistoryPlan.records("a", null, playing = true))
        assertFalse(HistoryPlan.records("a", "a", playing = true))
        assertTrue(HistoryPlan.records("b", "a", playing = true))
        assertFalse(HistoryPlan.records("b", "a", playing = false))
        assertFalse(HistoryPlan.records(null, "a", playing = true))
    }
}
