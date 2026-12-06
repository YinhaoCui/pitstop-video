package app.pitstop.video.player

import app.pitstop.video.core.QueuePlace
import app.pitstop.video.core.QueueStore
import app.pitstop.video.core.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Brings the last queue back (paused) when the app starts, and keeps [store] up to date from then on. */
class QueueMemory(private val hub: PlaybackHub, private val store: QueueStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var saved: List<VideoItem>? = null

    fun start() {
        store.load()?.let { (queue, place) ->
            saved = queue
            hub.restore(queue, place)
        }
        scope.launch {
            hub.state.map { Triple(it.queue, it.index, it.isPlaying) }.distinctUntilChanged().collectLatest { (queue, _, playing) ->
                // Several changes in a row (a load, a drag in the queue) are written once.
                delay(1_000)
                // A live room played on its own is not something to come back to.
                if (queue.isEmpty() || hub.state.value.soloLive) {
                    saved = null
                    withContext(Dispatchers.IO) { store.clear() }
                    return@collectLatest
                }
                if (queue !== saved) {
                    withContext(Dispatchers.IO) { store.saveQueue(queue) }
                    saved = queue
                }
                savePlace()
                while (playing) {
                    delay(PLACE_EVERY_MS)
                    savePlace()
                }
            }
        }
    }

    private suspend fun savePlace() {
        val place: QueuePlace = hub.place()
        withContext(Dispatchers.IO) { store.savePlace(place) }
    }

    private companion object {
        const val PLACE_EVERY_MS = 10_000L
    }
}
