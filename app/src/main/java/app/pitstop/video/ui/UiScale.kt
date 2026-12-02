package app.pitstop.video.ui

/**
 * Buttons, cards and pages scale with the screen: the layout is designed on a 411 dp wide phone, so a
 * narrower one (many Samsungs at their default display size) shrinks everything a little instead of
 * squeezing it, and a tablet or a large head unit grows it, within limits so it never looks toy-sized
 * or giant. Pure math; MainActivity applies it to Compose's density.
 */
object UiScale {
    const val DESIGN_WIDTH_DP = 411f
    const val MIN = 0.85f
    const val MAX = 1.3f

    /** From the screen's shorter side in dp (the same in portrait and landscape, so rotating doesn't rescale). */
    fun factor(smallestWidthDp: Int): Float =
        if (smallestWidthDp <= 0) 1f else (smallestWidthDp / DESIGN_WIDTH_DP).coerceIn(MIN, MAX)
}
