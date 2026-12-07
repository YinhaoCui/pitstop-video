package app.pitstop.video

import app.pitstop.video.core.LyricLine
import app.pitstop.video.core.LyricsStyle
import app.pitstop.video.core.ScrollingLyrics
import app.pitstop.video.core.Settings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollingLyricsTest {
    private val lines = listOf(LyricLine(1_000, "one"), LyricLine(3_000, "two"), LyricLine(6_000, "three"))
    // Three lines 40 px tall with 20 px between them.
    private val tops = floatArrayOf(0f, 60f, 120f)
    private val heights = floatArrayOf(40f, 40f, 40f)

    @Test fun currentLineFollowsThePosition() {
        assertEquals(-1, ScrollingLyrics.current(lines, 0))
        assertEquals(0, ScrollingLyrics.current(lines, 1_000))
        assertEquals(0, ScrollingLyrics.current(lines, 2_999))
        assertEquals(1, ScrollingLyrics.current(lines, 3_000))
        assertEquals(2, ScrollingLyrics.current(lines, 600_000))
        assertEquals(-1, ScrollingLyrics.current(emptyList(), 5_000))
        // A seek backwards just asks again.
        assertEquals(0, ScrollingLyrics.current(lines, 1_500))
    }

    @Test fun untimedLyricsAreAStillList() {
        val still = listOf(LyricLine(0, "a"), LyricLine(0, "b"), LyricLine(0, "c"))
        assertFalse(ScrollingLyrics.timed(still))
        assertTrue(ScrollingLyrics.timed(lines))
        assertEquals(-1, ScrollingLyrics.current(still, 10_000))
        assertEquals(-10f, ScrollingLyrics.target(tops, heights, -1, 100f, timed = false, margin = 10f))
        val r = ScrollingLyrics.range(tops, heights, 100f, timed = false, margin = 10f)
        assertEquals(-10f, r.start)
        assertEquals(70f, r.endInclusive) // last line's bottom (160) + margin - viewport
    }

    @Test fun theSungLineLightsUpAndThePreviousOneDims() {
        val c = ScrollingLyrics.current(lines, 3_000)
        assertEquals(0f, ScrollingLyrics.emphasis(lines, c, 1, 3_000))
        assertEquals(1f, ScrollingLyrics.emphasis(lines, c, 0, 3_000))
        val half = 3_000 + ScrollingLyrics.FADE_MS / 2
        assertEquals(0.5f, ScrollingLyrics.emphasis(lines, c, 1, half), 0.01f)
        assertEquals(0.5f, ScrollingLyrics.emphasis(lines, c, 0, half), 0.01f)
        val later = 3_000 + ScrollingLyrics.FADE_MS
        assertEquals(1f, ScrollingLyrics.emphasis(lines, c, 1, later))
        assertEquals(0f, ScrollingLyrics.emphasis(lines, c, 0, later))
        assertEquals(0f, ScrollingLyrics.emphasis(lines, c, 2, later))
        // Before the first line nothing is lit.
        assertEquals(0f, ScrollingLyrics.emphasis(lines, -1, 0, 0))
    }

    @Test fun theSungLineSitsInTheMiddle() {
        // Line 1's middle (80) at the middle of a 200 px view.
        assertEquals(-20f, ScrollingLyrics.target(tops, heights, 1, 200f, timed = true, margin = 0f))
        // Before the first line: the first line in the middle.
        assertEquals(-80f, ScrollingLyrics.target(tops, heights, -1, 200f, timed = true, margin = 0f))
        val r = ScrollingLyrics.range(tops, heights, 200f, timed = true, margin = 0f)
        assertEquals(-80f, r.start)
        assertEquals(40f, r.endInclusive)
    }

    @Test fun theScrollGlidesAndLands() {
        val a = ScrollingLyrics.step(0f, 100f, 90, far = 1_000f)
        assertEquals(50f, a, 0.01f) // half the way in one half-life
        assertTrue(ScrollingLyrics.step(a, 100f, 16, 1_000f) in a..100f)
        assertEquals(100f, ScrollingLyrics.step(99.8f, 100f, 16, 1_000f))
        // A far seek starts close by instead of crossing the whole song.
        val near = ScrollingLyrics.step(0f, 10_000f, 0, far = 300f)
        assertEquals(9_700f, near, 0.01f)
        var y = 0f
        repeat(200) { y = ScrollingLyrics.step(y, 500f, 16, 1_000f) }
        assertEquals(500f, y)
    }

    @Test fun tapsFindTheirLine() {
        assertEquals(0, ScrollingLyrics.lineAt(tops, heights, 10f, gap = 20f))
        assertEquals(1, ScrollingLyrics.lineAt(tops, heights, 52f, gap = 20f))
        assertEquals(2, ScrollingLyrics.lineAt(tops, heights, 169f, gap = 20f))
        assertEquals(-1, ScrollingLyrics.lineAt(tops, heights, 171f, gap = 20f))
        assertEquals(-1, ScrollingLyrics.lineAt(tops, heights, -11f, gap = 20f))
    }

    @Test fun linesFadeAtTheEdges() {
        assertEquals(1f, ScrollingLyrics.edgeFade(100f, 200f, 20f))
        assertEquals(0.5f, ScrollingLyrics.edgeFade(10f, 200f, 20f))
        assertEquals(0f, ScrollingLyrics.edgeFade(-5f, 200f, 20f))
        assertEquals(0.25f, ScrollingLyrics.edgeFade(195f, 200f, 20f))
    }

    @Test fun theOldCarSwitchBecomesAStyle() {
        assertEquals(LyricsStyle.KTV, LyricsStyle.saved(null, true, LyricsStyle.KTV))
        assertEquals(LyricsStyle.OFF, LyricsStyle.saved(null, false, LyricsStyle.KTV))
        assertEquals(LyricsStyle.KTV, LyricsStyle.saved(null, null, LyricsStyle.KTV))
        assertEquals(LyricsStyle.SCROLLING, LyricsStyle.saved("SCROLLING", false, LyricsStyle.KTV))
        assertEquals(LyricsStyle.OFF, LyricsStyle.saved("PURPLE", false, LyricsStyle.KTV))
    }

    @Test fun backupsCarryBothStylesAndOldFilesStillWork() {
        val before = Settings.exportJson()
        try {
            Settings.setPhoneLyrics(LyricsStyle.SCROLLING)
            Settings.setCarLyrics(LyricsStyle.OFF)
            val o = Settings.exportJson()
            assertEquals("SCROLLING", o.getString("phoneLyricsStyle"))
            assertEquals("OFF", o.getString("carLyricsStyle"))
            assertFalse(o.getBoolean("carLyrics"))

            Settings.setPhoneLyrics(LyricsStyle.KTV)
            Settings.setCarLyrics(LyricsStyle.SCROLLING)
            Settings.importJson(o)
            assertEquals(LyricsStyle.SCROLLING, Settings.phoneLyrics.value)
            assertEquals(LyricsStyle.OFF, Settings.carLyrics.value)

            // A file from before the styles: the car switch only; the phone keeps its choice.
            Settings.importJson(JSONObject("""{"carLyrics":true}"""))
            assertEquals(LyricsStyle.KTV, Settings.carLyrics.value)
            assertEquals(LyricsStyle.SCROLLING, Settings.phoneLyrics.value)
            Settings.importJson(JSONObject("""{"carLyrics":false}"""))
            assertEquals(LyricsStyle.OFF, Settings.carLyrics.value)

            // A newer file has both: the style wins over the switch.
            Settings.importJson(JSONObject("""{"carLyrics":true,"carLyricsStyle":"SCROLLING","phoneLyricsStyle":"NOPE"}"""))
            assertEquals(LyricsStyle.SCROLLING, Settings.carLyrics.value)
            assertEquals(LyricsStyle.SCROLLING, Settings.phoneLyrics.value)
        } finally {
            Settings.importJson(before)
        }
    }
}
