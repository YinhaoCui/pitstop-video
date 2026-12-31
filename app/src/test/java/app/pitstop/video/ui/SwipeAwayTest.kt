package app.pitstop.video.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeAwayTest {
    private fun away(dragged: Float, velocity: Float = 0f) = swipedAway(dragged, velocity, width = 1000, flingPx = 2000f, minPx = 180f)

    @Test fun farEnoughOrFlungTheSameWay() {
        assertTrue(away(450f)); assertTrue(away(-450f))
        assertTrue(away(200f, 3000f)); assertTrue(away(-200f, -3000f))
        // Too short, too slow, or flung back.
        assertFalse(away(100f, 3000f)); assertFalse(away(300f, 500f)); assertFalse(away(300f, -3000f))
    }
}
