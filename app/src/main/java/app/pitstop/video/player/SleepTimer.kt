package app.pitstop.video.player

/** The sleep timer's choices: off, a number of minutes, or the end of the playing item. */
enum class SleepChoice(val minutes: Int = 0) {
    OFF, MIN_15(15), MIN_30(30), MIN_60(60), END_OF_ITEM;

    /** The car's one-tap button: the next choice, after the last one back to off. */
    fun next(): SleepChoice = entries[(ordinal + 1) % entries.size]
}

/**
 * The sleep timer: playback pauses (the queue stays) at [untilMs] (SystemClock.elapsedRealtime), or, for
 * [SleepChoice.END_OF_ITEM], when the playing item ends instead of going on to the next one. Not kept
 * when the app is closed.
 */
data class SleepTimer(val choice: SleepChoice = SleepChoice.OFF, val untilMs: Long? = null) {
    val on: Boolean get() = choice != SleepChoice.OFF
    /** Pause when the playing item ends (the gapless next song must not be appended: see GaplessPreload.keeps). */
    val atEnd: Boolean get() = choice == SleepChoice.END_OF_ITEM

    /** Time left at [now]; null when the timer doesn't count down. */
    fun remainingMs(now: Long): Long? = untilMs?.let { (it - now).coerceAtLeast(0) }

    /** The time is up at [now]. */
    fun expired(now: Long): Boolean = untilMs != null && now >= untilMs

    /** Whole minutes left, rounded up (the car shows minutes: it can't refresh every second). */
    fun minutesLeft(now: Long): Int? = remainingMs(now)?.let { ((it + 59_999) / 60_000).toInt() }

    /** "m:ss" (or "h:mm:ss") left, rounded up to the second. */
    fun clock(now: Long): String? = remainingMs(now)?.let { ms ->
        val sec = (ms + 999) / 1000
        val h = sec / 3600
        val m = sec % 3600 / 60
        val s = sec % 60
        if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    companion object {
        fun start(choice: SleepChoice, now: Long): SleepTimer =
            SleepTimer(choice, if (choice.minutes > 0) now + choice.minutes * 60_000L else null)
    }
}
