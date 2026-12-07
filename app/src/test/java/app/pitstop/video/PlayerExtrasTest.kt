package app.pitstop.video

import app.pitstop.video.core.Chapter
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.player.ChapterMarks
import app.pitstop.video.player.PlaybackSpeed
import app.pitstop.video.player.SleepChoice
import app.pitstop.video.player.SleepTimer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playback speed, the sleep timer and chapter marks (the player's pure parts). */
class PlayerExtrasTest {
    @Test fun speedsGoFromHalfToDoubleInQuarters() {
        assertEquals(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), PlaybackSpeed.steps)
        assertEquals(1.25f, PlaybackSpeed.snap(1.3f))
        assertEquals(0.5f, PlaybackSpeed.snap(0.1f))
        assertEquals(2f, PlaybackSpeed.snap(3f))
    }

    @Test fun steppingStopsAtTheEndsAndTheCarCycleWrapsAround() {
        assertEquals(1.25f, PlaybackSpeed.step(1f, 1))
        assertEquals(0.75f, PlaybackSpeed.step(1f, -1))
        assertEquals(2f, PlaybackSpeed.step(2f, 1))
        assertEquals(0.5f, PlaybackSpeed.step(0.5f, -1))
        assertEquals(1.25f, PlaybackSpeed.cycle(1f))
        assertEquals(0.5f, PlaybackSpeed.cycle(2f))
    }

    @Test fun videosAndPodcastsGetTheSpeedSongsAndLiveDoNot() {
        assertTrue(PlaybackSpeed.applies(SourceId.YOUTUBE, noPicture = false, live = false))
        assertTrue(PlaybackSpeed.applies(SourceId.PODCASTS, noPicture = false, live = false))
        assertTrue(PlaybackSpeed.applies(SourceId.PODCASTS, noPicture = true, live = false))
        assertFalse(PlaybackSpeed.applies(SourceId.NETEASE, noPicture = false, live = false))
        assertFalse(PlaybackSpeed.applies(SourceId.RADIO, noPicture = false, live = false))
        // A video fetched as sound only plays like a song.
        assertFalse(PlaybackSpeed.applies(SourceId.YOUTUBE, noPicture = true, live = false))
        assertFalse(PlaybackSpeed.applies(SourceId.TWITCH, noPicture = false, live = false))
        // A live stream on a video platform.
        assertFalse(PlaybackSpeed.applies(SourceId.YOUTUBE, noPicture = false, live = true))
        assertFalse(PlaybackSpeed.applies(null, noPicture = false, live = false))
        assertEquals(1.5f, PlaybackSpeed.effective(1.5f, applies = true))
        assertEquals(1f, PlaybackSpeed.effective(1.5f, applies = false))
    }

    @Test fun speedLabels() {
        assertEquals("1×", PlaybackSpeed.label(1f))
        assertEquals("2×", PlaybackSpeed.label(2f))
        assertEquals("0.5×", PlaybackSpeed.label(0.5f))
        assertEquals("1.25×", PlaybackSpeed.label(1.25f))
        assertEquals("0.75×", PlaybackSpeed.label(0.75f))
    }

    @Test fun timedSleepCountsDownAndExpires() {
        val t = SleepTimer.start(SleepChoice.MIN_15, now = 1_000)
        assertTrue(t.on)
        assertFalse(t.atEnd)
        assertEquals(15 * 60_000L, t.remainingMs(1_000))
        assertEquals("15:00", t.clock(1_000))
        assertEquals("14:59", t.clock(2_000))
        assertEquals("0:01", t.clock(1_000 + 15 * 60_000L - 1))
        assertEquals(15, t.minutesLeft(1_000))
        assertEquals(1, t.minutesLeft(1_000 + 14 * 60_000L + 1))
        assertFalse(t.expired(1_000 + 15 * 60_000L - 1))
        assertTrue(t.expired(1_000 + 15 * 60_000L))
        assertEquals(0L, t.remainingMs(1_000 + 20 * 60_000L))
        assertEquals("1:00:00", SleepTimer.start(SleepChoice.MIN_60, 0).clock(0))
    }

    @Test fun endOfItemAndOffDoNotCountDown() {
        val end = SleepTimer.start(SleepChoice.END_OF_ITEM, now = 5)
        assertTrue(end.on)
        assertTrue(end.atEnd)
        assertNull(end.remainingMs(10))
        assertFalse(end.expired(Long.MAX_VALUE))
        val off = SleepTimer.start(SleepChoice.OFF, now = 5)
        assertFalse(off.on)
        assertFalse(off.expired(Long.MAX_VALUE))
        assertEquals(SleepTimer(), off)
    }

    @Test fun carCyclesThroughTheSleepChoices() {
        val seen = generateSequence(SleepChoice.OFF) { it.next() }.take(6).toList()
        assertEquals(
            listOf(SleepChoice.OFF, SleepChoice.MIN_15, SleepChoice.MIN_30, SleepChoice.MIN_60, SleepChoice.END_OF_ITEM, SleepChoice.OFF),
            seen,
        )
    }

    @Test fun chapterMarksLeaveOutTheStartAndAnythingPastTheEnd() {
        val chapters = listOf(Chapter(0, "Intro"), Chapter(30_000, "One"), Chapter(90_000, "Two"), Chapter(200_000, "Late"))
        assertArrayEquals(longArrayOf(30_000, 90_000, 200_000), ChapterMarks.times(chapters))
        assertArrayEquals(floatArrayOf(0.25f, 0.75f), ChapterMarks.fractions(chapters, 120_000), 1e-6f)
        assertEquals(0, ChapterMarks.fractions(chapters, 0).size)
        assertEquals(0, ChapterMarks.times(emptyList()).size)
    }

    @Test fun chaptersAreLookedUpForVideosNotSongsOrLive() {
        assertTrue(ChapterMarks.wanted(VideoItem(SourceId.YOUTUBE, "a", "a")))
        assertTrue(ChapterMarks.wanted(VideoItem(SourceId.BILIBILI, "a", "a")))
        assertTrue(ChapterMarks.wanted(VideoItem(SourceId.PODCASTS, "a", "a")))
        assertFalse(ChapterMarks.wanted(VideoItem(SourceId.YT_MUSIC, "a", "a")))
        assertFalse(ChapterMarks.wanted(VideoItem(SourceId.RADIO, "a", "a")))
        assertFalse(ChapterMarks.wanted(VideoItem(SourceId.BILI_LIVE, "a", "a")))
    }
}
