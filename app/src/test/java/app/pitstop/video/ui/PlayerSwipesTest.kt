package app.pitstop.video.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSwipesTest {
    private fun page(dragged: Float, velocity: Float = 0f) = pageSwipe(dragged, velocity, near = 60f, far = 180f, fling = 2000f)

    @Test fun downClosesAndUpGoesToFullScreen() {
        assertEquals(PageSwipe.CLOSE, page(200f)); assertEquals(PageSwipe.FULL_SCREEN, page(-200f))
        assertEquals(PageSwipe.CLOSE, page(80f, 3000f)); assertEquals(PageSwipe.FULL_SCREEN, page(-80f, -3000f))
    }

    @Test fun aShortSlowOrTakenBackSwipeStays() {
        assertEquals(PageSwipe.STAY, page(100f)); assertEquals(PageSwipe.STAY, page(-100f))
        assertEquals(PageSwipe.STAY, page(40f, 3000f))
        assertEquals(PageSwipe.STAY, page(400f, -3000f)); assertEquals(PageSwipe.STAY, page(-400f, 3000f))
    }

    @Test fun aSeekIsGivenUpAtTheTopOnlyAfterMovingUp() {
        assertTrue(givesUpSeek(startY = 500f, y = 100f, height = 1000))
        assertTrue(givesUpSeek(startY = 250f, y = -20f, height = 1000))
        assertFalse(givesUpSeek(startY = 500f, y = 300f, height = 1000))
        // Started up there.
        assertFalse(givesUpSeek(startY = 180f, y = 100f, height = 1000))
    }
}
