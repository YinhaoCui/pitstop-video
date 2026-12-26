package app.pitstop.video.player

/**
 * Fitting the picture to the screen: the video's shape decides the phone player's box, full screen's
 * orientation and the picture-in-picture window. Pure math (no Android types) so it is unit-tested.
 */
object VideoFit {
    private val STEPS = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)

    /** The usual name of a resolution (1080 for "1080p"): a wide film of 1920x800 and an upright 1080x1920 clip are 1080p too. */
    fun resolution(width: Int, height: Int): Int {
        val lines = maxOf(minOf(width, height), maxOf(width, height) * 9 / 16)
        return STEPS.minBy { kotlin.math.abs(it - lines) }
    }

    /** The inline player never gets taller than a square (the page below stays visible) nor flatter than 21:9. */
    const val INLINE_MIN = 1f
    const val INLINE_MAX = 21f / 9f
    /** Android refuses picture-in-picture ratios outside 1:2.39 .. 2.39:1. */
    private const val PIP_LIMIT = 2.39f

    /** Width / height as shown (pixel aspect applied); null until the size is known. */
    fun aspect(width: Int, height: Int, pixelRatio: Float = 1f): Float? =
        if (width <= 0 || height <= 0) null else width * (if (pixelRatio > 0f) pixelRatio else 1f) / height

    /** The inline box: the video's own shape within [INLINE_MIN, INLINE_MAX]; 16:9 before it is known. */
    fun inline(aspect: Float?): Float = (aspect ?: (16f / 9f)).coerceIn(INLINE_MIN, INLINE_MAX)

    /** Clearly taller than wide (a phone-shot clip, Shorts): full screen stays upright. Squares turn sideways. */
    fun isPortrait(aspect: Float?): Boolean = aspect != null && aspect < 0.95f

    /** Picture-in-picture ratio as numerator / denominator (×1000), inside Android's limits. */
    fun pip(aspect: Float?): Pair<Int, Int> {
        val a = (aspect ?: (16f / 9f)).coerceIn(1f / PIP_LIMIT + 0.001f, PIP_LIMIT - 0.001f)
        return (a * 1000).toInt() to 1000
    }

    /**
     * A pinch in full screen: spreading the fingers past this scale fills the screen (cropping the edges),
     * pinching in past its inverse fits the whole picture again. In between nothing changes.
     */
    const val PINCH_STEP = 1.08f

    /** Next zoom state after a pinch of total [scale] (start→end); null = unchanged. */
    fun afterPinch(zoomed: Boolean, scale: Float): Boolean? = when {
        !zoomed && scale >= PINCH_STEP -> true
        zoomed && scale <= 1f / PINCH_STEP -> false
        else -> null
    }
}
