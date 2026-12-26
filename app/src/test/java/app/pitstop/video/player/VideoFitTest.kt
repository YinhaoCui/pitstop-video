package app.pitstop.video.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFitTest {
    @Test fun resolutionsHaveTheirUsualNames() {
        assertEquals(1080, VideoFit.resolution(1920, 1080))
        assertEquals(1080, VideoFit.resolution(1920, 800))
        assertEquals(1080, VideoFit.resolution(1080, 1920))
        assertEquals(1080, VideoFit.resolution(1440, 1080))
        assertEquals(480, VideoFit.resolution(852, 476))
        assertEquals(2160, VideoFit.resolution(3840, 1608))
    }

    @Test fun aspectAppliesPixelRatio() {
        assertEquals(16f / 9f, VideoFit.aspect(1920, 1080)!!, 0.001f)
        // Anamorphic 1440x1080 with 4:3 pixels shows as 16:9.
        assertEquals(16f / 9f, VideoFit.aspect(1440, 1080, 4f / 3f)!!, 0.001f)
        assertNull(VideoFit.aspect(0, 0))
    }

    @Test fun inlineBoxIsClamped() {
        assertEquals(16f / 9f, VideoFit.inline(null), 0.001f)
        assertEquals(1f, VideoFit.inline(9f / 16f), 0.001f)
        assertEquals(21f / 9f, VideoFit.inline(2.76f), 0.001f)
        assertEquals(4f / 3f, VideoFit.inline(4f / 3f), 0.001f)
    }

    @Test fun portraitOnlyWhenClearlyTall() {
        assertTrue(VideoFit.isPortrait(9f / 16f))
        assertFalse(VideoFit.isPortrait(1f))
        assertFalse(VideoFit.isPortrait(null))
        assertFalse(VideoFit.isPortrait(16f / 9f))
    }

    @Test fun pipStaysInsideAndroidLimits() {
        val (n, d) = VideoFit.pip(9f / 32f)
        assertTrue(n.toFloat() / d > 1f / 2.39f)
        val (w, h) = VideoFit.pip(3f)
        assertTrue(w.toFloat() / h < 2.39f)
        assertEquals(1777 to 1000, VideoFit.pip(16f / 9f))
    }

    @Test fun pinchTogglesOnlyPastTheStep() {
        assertEquals(true, VideoFit.afterPinch(zoomed = false, scale = 1.3f))
        assertNull(VideoFit.afterPinch(zoomed = false, scale = 1.02f))
        assertNull(VideoFit.afterPinch(zoomed = true, scale = 1.3f))
        assertEquals(false, VideoFit.afterPinch(zoomed = true, scale = 0.7f))
    }
}
