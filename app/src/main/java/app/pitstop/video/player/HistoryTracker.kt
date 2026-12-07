package app.pitstop.video.player

import androidx.media3.common.C
import androidx.media3.common.Player
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.HistoryStore
import app.pitstop.video.core.Settings
import app.pitstop.video.core.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The decisions of [HistoryTracker], without the player (unit-tested in HistoryTrackerTest). */
object HistoryPlan {
    /**
     * Where [item] starts. [givenMs] is the place the hub already has for it: the same item loaded again
     * ([sameItem]: a reconnect, another quality, the queue of last time restored, a one-item queue on
     * repeat) or any place a caller gave keeps it. Otherwise the place saved in [entry], when the item keeps
     * one (long videos, podcasts) and it wasn't finished. Nothing is resumed while history is off.
     */
    fun startAt(item: VideoItem, entry: HistoryEntry?, sameItem: Boolean, givenMs: Long, enabled: Boolean): Long {
        if (sameItem || givenMs > 0 || !enabled) return givenMs
        val at = entry?.positionMs ?: return givenMs
        val duration = entry.durationMs ?: 0
        return if (at > 0 && HistoryRules.keepsPosition(item, duration) && !HistoryRules.finished(at, duration)) at else givenMs
    }

    /**
     * The place to save for the current item, or null for none: the player doesn't hold it yet (loading, the
     * queue of last time not started), or it is at the very start (saving 0 would wipe the place it is about
     * to resume at). An item that played to the end is saved at its end, which clears its place.
     */
    fun placeToSave(holdsItem: Boolean, ended: Boolean, positionMs: Long, durationMs: Long): Long? = when {
        !holdsItem -> null
        ended -> maxOf(positionMs, durationMs)
        positionMs <= 0 -> null
        else -> positionMs
    }

    /** An item is recorded when it starts playing; a pause and play again doesn't record it twice. */
    fun records(key: String?, recordedKey: String?, playing: Boolean): Boolean = playing && key != null && key != recordedKey
}

/**
 * Recently played ([HistoryStore]) kept from the hub: an item goes in once it really plays, and where a long
 * video or a podcast episode was left is saved every [SAVE_EVERY_MS] while playing, on pause and before
 * another item starts. The hub asks [startAt] where a new item starts. History stays on this device: nothing
 * of it goes to ErrorLog.
 */
class HistoryTracker(private val hub: PlaybackHub, private val store: HistoryStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The item last recorded, so a pause and play again doesn't record it twice. */
    private var recorded: String? = null

    fun start() {
        scope.launch {
            // Playing means the player holds the current item: while the next one loads, the old "playing" is stale.
            hub.state.map { (it.current?.let(::keyOf)) to (it.isPlaying && !it.loading) }.distinctUntilChanged()
                .collectLatest { (key, playing) ->
                    if (!playing) {
                        save()
                        return@collectLatest
                    }
                    val item = hub.state.value.current
                    if (item != null && HistoryPlan.records(key, recorded, true)) {
                        store.record(item)
                        recorded = key
                    }
                    while (true) {
                        delay(SAVE_EVERY_MS)
                        save()
                    }
                }
        }
    }

    /** Saves where the current item is, when the player holds it. The hub calls this before it leaves an item. */
    fun save() {
        val s = hub.state.value
        val item = s.current ?: return
        val player = hub.player
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        val holds = !s.loading && !s.restored && player.currentMediaItem?.mediaId == keyOf(item)
        val at = HistoryPlan.placeToSave(holds, player.playbackState == Player.STATE_ENDED, player.currentPosition, duration) ?: return
        store.savePosition(item, at, duration)
    }

    /** Where [item] starts (see [HistoryPlan.startAt]); [givenMs] is the hub's own place for it. */
    fun startAt(item: VideoItem, sameItem: Boolean, givenMs: Long): Long =
        HistoryPlan.startAt(item, entryOf(item), sameItem, givenMs, Settings.historyEnabled.value)

    /**
     * The song appended for gapless playback took over from [previous] ([ended]: it played to its end, which
     * clears its place). Returns where [next] should start, or null to leave it at the beginning.
     */
    fun advanced(previous: VideoItem?, ended: Boolean, next: VideoItem): Long? {
        if (ended && previous != null) {
            val duration = entryOf(previous)?.durationMs ?: previous.durationSec?.times(1000)
            if (duration != null && duration > 0) store.savePosition(previous, duration, duration)
        }
        return startAt(next, sameItem = false, givenMs = 0).takeIf { it > 0 }
    }

    private fun entryOf(item: VideoItem): HistoryEntry? = store.entries.value.firstOrNull { HistoryRules.same(it.item, item) }

    private companion object {
        const val SAVE_EVERY_MS = 10_000L
    }
}
