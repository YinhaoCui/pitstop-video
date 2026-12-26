package app.pitstop.video.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import app.pitstop.video.core.StreamPolicy

/**
 * Streaming-app buffering (30-120 s ahead; start fast, wait for 4 s after a stall), but on mobile data
 * it stops downloading once [StreamPolicy.maxBufferAheadMs] is buffered, so skipping wastes little.
 */
@OptIn(UnstableApi::class)
class MeteredLoadControl private constructor(private val memory: DefaultAllocator) : DefaultLoadControl(
    memory,
    30_000, 120_000, 1_500, 4_000,
    DEFAULT_TARGET_BUFFER_BYTES,
    /* prioritizeTimeOverSizeThresholds = */ true,
    /* backBufferDurationMs = */ 30_000,
    /* retainBackBufferFromKeyframe = */ true,
) {
    constructor() : this(DefaultAllocator(true, 64 * 1024))

    /**
     * Songs (and videos fetched as sound only) start after 0.5 s of data instead of 1.5 s: audio needs
     * little to play smoothly, and the wait is what makes "next" feel slow. Not after a stall.
     */
    @Volatile var fastStart = false

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        super.shouldStartPlayback(parameters) ||
            (fastStart && !parameters.rebuffering && parameters.bufferedDurationUs >= FAST_START_US)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val wants = super.shouldContinueLoading(parameters)
        // Two minutes of a 4K video would not fit in the app's memory: then a few seconds ahead must do.
        val full = memory.totalBytesAllocated > MAX_BYTES && parameters.bufferedDurationUs > MIN_AHEAD_US
        return wants && !full && parameters.bufferedDurationUs < StreamPolicy.maxBufferAheadMs * 1000
    }

    private companion object {
        const val FAST_START_US = 500_000L
        const val MIN_AHEAD_US = 6_000_000L
        val MAX_BYTES = minOf(Runtime.getRuntime().maxMemory() * 2 / 5, 200L * 1024 * 1024)
    }
}
