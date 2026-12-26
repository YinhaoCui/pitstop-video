package app.pitstop.video.core

/**
 * Counts mid-playback stalls (rebuffering after the video was already playing). Several stalls in
 * a short window mean the connection can't sustain the current quality, so [onStall] says "step down".
 */
class StallTracker(private val windowMs: Long = 90_000, private val limit: Int = 3) {
    private val stalls = ArrayDeque<Long>()

    /** Records a stall at [nowMs]; true when quality should drop (the history is then cleared). */
    fun onStall(nowMs: Long): Boolean {
        stalls.addLast(nowMs)
        while (stalls.isNotEmpty() && nowMs - stalls.first() > windowMs) stalls.removeFirst()
        if (stalls.size < limit) return false
        stalls.clear()
        return true
    }

    fun reset() = stalls.clear()
}

/**
 * Items that can't be played are skipped, but not endlessly: after [limit] in a row (each within
 * [windowMs] of the one before) something else is wrong, and playback stops with the error.
 */
class SkipLimit(private val limit: Int = 3, private val windowMs: Long = 60_000) {
    private var count = 0
    private var last = 0L

    /** An item failed at [nowMs]: true when it may be skipped. */
    fun allow(nowMs: Long): Boolean {
        if (nowMs - last > windowMs) count = 0
        last = nowMs
        return ++count <= limit
    }

    fun reset() { count = 0 }
}

/** The connection failed, rather than the server answering that something can't be played. */
fun isConnectionLoss(e: Throwable): Boolean =
    e is java.net.UnknownHostException || e is java.net.SocketException || e is java.net.SocketTimeoutException

object QualityLadder {
    val steps = listOf(2160, 1440, 1080, 720, 480, 360)

    /** The next lower height cap, or null when already at the bottom. */
    fun lower(current: Int): Int? = steps.firstOrNull { it < current }

    /** A lowered cap is tried at full quality again on the next video once this much time has passed. */
    const val RECOVER_MS = 10 * 60_000L

    /** Whether a cap lowered at [loweredAt] is over at [now] (both elapsedRealtime). */
    fun recovered(loweredAt: Long, now: Long): Boolean = now - loweredAt >= RECOVER_MS
}

/** Exponential backoff for reconnect attempts: 1 s, 2 s, 4 s, 8 s, then 16 s. */
fun retryDelayMs(attempt: Int): Long = (1_000L shl attempt.coerceIn(0, 4))

/** Network-type failures worth a reconnect (rather than a hard error): ExoPlayer error codes 2000-2008. */
fun isNetworkErrorCode(code: Int): Boolean = code in 2000..2008

/** What to do when a stream's server answered with an HTTP error instead of the media. */
enum class HttpFailure {
    /** The link or its sign-in token expired / was refused: resolve the item again (fresh token / URL). */
    REFRESH,
    /** A busy or failing server: retry like a dropped connection. */
    RETRY,
    /** Gone for good (not found, bad request ...): show the error, retrying won't help. */
    FAIL,
}

fun httpFailure(status: Int): HttpFailure = when {
    status == 401 || status == 403 || status == 410 -> HttpFailure.REFRESH
    status == 408 || status == 429 || status >= 500 -> HttpFailure.RETRY
    else -> HttpFailure.FAIL
}
