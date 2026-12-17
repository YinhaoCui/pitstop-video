package app.pitstop.video.player

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Owns the sleep timer countdown and pause-at-end state for [PlaybackHub].
 * All [HubState.sleep] changes go through [setSleep] (which calls `PlaybackHub.editQueue { }`),
 * preserving the gapless-preload invariant checked by ProjectRulesTest.
 */
internal class SleepController(
    private val scope: CoroutineScope,
    private val currentTimer: () -> SleepTimer,
    private val setSleep: (SleepTimer) -> Unit,
    private val onPause: () -> Unit,
    private val onRefreshPreload: () -> Unit,
) {
    private var sleepJob: Job? = null

    /** The sleep timer paused at the end of an item: play goes on with the next one. */
    var sleptAtEnd = false
        private set

    /** The sleep timer paused playback: a load or reconnect under way must not start it again. */
    var sleptPause = false
        private set

    fun clearPause() {
        sleptPause = false
    }

    /** Clears pause-at-end and returns true if the timer had paused at the end of an item. */
    fun consumeSleptAtEnd(): Boolean {
        sleptPause = false
        val was = sleptAtEnd
        sleptAtEnd = false
        return was
    }

    fun start(choice: SleepChoice) {
        sleepJob?.cancel()
        val timer = SleepTimer.start(choice, SystemClock.elapsedRealtime())
        setSleep(timer)
        onRefreshPreload()
        if (timer.untilMs == null) return
        // Checked against the clock every second: a delay alone runs late while the phone sleeps.
        sleepJob = scope.launch {
            while (!currentTimer().expired(SystemClock.elapsedRealtime())) delay(1_000)
            sleepJob = null
            trigger(ended = false)
        }
    }

    fun trigger(ended: Boolean) {
        sleepJob?.cancel()
        sleptAtEnd = ended
        sleptPause = true
        setSleep(SleepTimer())
        onPause()
        onRefreshPreload()
    }
}
