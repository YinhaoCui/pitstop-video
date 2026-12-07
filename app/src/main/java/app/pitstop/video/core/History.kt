package app.pitstop.video.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** One played item: when it was last played and, for long videos and podcasts, where it was left. */
data class HistoryEntry(
    val item: VideoItem,
    val playedAtMs: Long,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
)

/**
 * Recently played, kept on this device only. The pure rules (unit-tested); [HistoryStore] keeps the list.
 * - Newest first, at most [MAX] entries; the same item (source + id + part) appears once.
 * - A resume position is kept for videos longer than [LONG_VIDEO_MS] and for every podcast episode;
 *   never for songs, radio or live streams.
 * - Reaching the last 5% counts as finished: the position is cleared, the entry stays.
 * - With [enabled] false nothing is recorded or changed.
 */
object HistoryRules {
    const val MAX = 500
    const val LONG_VIDEO_MS = 10 * 60 * 1000L

    fun same(a: VideoItem, b: VideoItem) = a.source == b.source && a.id == b.id && a.part == b.part

    /** True when [item] keeps a resume position; [durationMs] is the player's length (0 or less when unknown). */
    fun keepsPosition(item: VideoItem, durationMs: Long): Boolean = when {
        item.source == SourceId.PODCASTS -> true
        item.source.music || item.source.live -> false
        else -> (durationMs.takeIf { it > 0 } ?: item.durationSec?.times(1000) ?: 0) > LONG_VIDEO_MS
    }

    /** In the last 5% of a known length. */
    fun finished(positionMs: Long, durationMs: Long): Boolean = durationMs > 0 && positionMs >= durationMs * 95 / 100

    /** [item] played at [nowMs] goes to the top; a resume position it already had is kept. */
    fun record(list: List<HistoryEntry>, item: VideoItem, nowMs: Long, enabled: Boolean): List<HistoryEntry> {
        if (!enabled) return list
        val old = list.firstOrNull { same(it.item, item) }
        val entry = HistoryEntry(item, nowMs, old?.positionMs, old?.durationMs)
        return (listOf(entry) + list.filterNot { same(it.item, item) }).take(MAX)
    }

    /**
     * Where [item] is now. Items that keep no position are left alone; a finished one loses its position.
     * An item not in the list yet is recorded at [nowMs].
     */
    fun savePosition(
        list: List<HistoryEntry>, item: VideoItem, positionMs: Long, durationMs: Long, nowMs: Long, enabled: Boolean,
    ): List<HistoryEntry> {
        if (!enabled || !keepsPosition(item, durationMs)) return list
        val base = if (list.any { same(it.item, item) }) list else record(list, item, nowMs, true)
        val keep = positionMs > 0 && !finished(positionMs, durationMs)
        return base.map { e ->
            if (!same(e.item, item)) e
            else if (keep) e.copy(positionMs = positionMs, durationMs = durationMs.takeIf { it > 0 })
            else e.copy(positionMs = null, durationMs = durationMs.takeIf { it > 0 } ?: e.durationMs)
        }
    }

    fun resumePosition(list: List<HistoryEntry>, item: VideoItem): Long? = list.firstOrNull { same(it.item, item) }?.positionMs

    fun remove(list: List<HistoryEntry>, item: VideoItem) = list.filterNot { same(it.item, item) }

    /** Both lists together: the newest entry of each item wins, newest first, at most [MAX]. */
    fun merge(a: List<HistoryEntry>, b: List<HistoryEntry>): List<HistoryEntry> = tidy(a + b)

    /** Newest first, one entry per item, at most [MAX]. */
    fun tidy(list: List<HistoryEntry>): List<HistoryEntry> {
        val out = mutableListOf<HistoryEntry>()
        list.sortedByDescending { it.playedAtMs }.forEach { e -> if (out.none { same(it.item, e.item) }) out += e }
        return out.take(MAX)
    }
}

/** history.json: `[{"item":{...},"playedAt":ms,"position":ms,"duration":ms}]`; the item as in playlists.json. */
object HistoryCodec {
    fun encode(list: List<HistoryEntry>): String = encodeArray(list).toString()

    fun encodeArray(list: List<HistoryEntry>): JSONArray = JSONArray().apply {
        list.forEach { e ->
            put(JSONObject().apply {
                put("item", PlaylistOps.itemToJson(e.item))
                put("playedAt", e.playedAtMs)
                e.positionMs?.let { put("position", it) }
                e.durationMs?.let { put("duration", it) }
            })
        }
    }

    fun decode(text: String): List<HistoryEntry> = decodeArray(JSONArray(text))

    /** Entries of unknown sources or broken entries are skipped. */
    fun decodeArray(arr: JSONArray): List<HistoryEntry> = (0 until arr.length()).mapNotNull { i ->
        runCatching {
            val o = arr.getJSONObject(i)
            val item = PlaylistOps.itemFromJson(o.getJSONObject("item")) ?: return@runCatching null
            HistoryEntry(
                item = item,
                playedAtMs = o.getLong("playedAt"),
                positionMs = if (o.has("position")) o.getLong("position") else null,
                durationMs = if (o.has("duration")) o.getLong("duration") else null,
            )
        }.getOrNull()
    }
}

/**
 * Recently played, saved as JSON in app storage. Changes are written on an IO thread at most once per
 * [WRITE_DELAY_MS], so position updates while playing don't rewrite the file each time.
 * Nothing is recorded while [Settings.historyEnabled] is off.
 */
class HistoryStore(private val file: File) {
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private var pending: Job? = null

    private val enabled get() = Settings.historyEnabled.value

    fun record(item: VideoItem, nowMs: Long = System.currentTimeMillis()) =
        mutate { HistoryRules.record(it, item, nowMs, enabled) }

    fun savePosition(item: VideoItem, positionMs: Long, durationMs: Long, nowMs: Long = System.currentTimeMillis()) =
        mutate { HistoryRules.savePosition(it, item, positionMs, durationMs, nowMs, enabled) }

    /** Where to start [item] again, or null to start from the beginning. */
    fun resumePosition(item: VideoItem): Long? = HistoryRules.resumePosition(_entries.value, item)

    fun remove(item: VideoItem) = mutate { HistoryRules.remove(it, item) }

    fun clear() = mutate { emptyList() }

    /** The whole list replaced (restoring a backup); tidied to the rules. */
    fun replaceAll(list: List<HistoryEntry>) = mutate { HistoryRules.tidy(list) }

    private fun mutate(f: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val before = _entries.value
        _entries.update(f)
        if (_entries.value !== before) scheduleWrite()
    }

    @Synchronized
    private fun scheduleWrite() {
        if (pending?.isActive == true) return
        pending = scope.launch {
            delay(WRITE_DELAY_MS)
            // A change from here on schedules the next write.
            synchronized(this@HistoryStore) { pending = null }
            writeLock.withLock {
                val snapshot = _entries.value
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(HistoryCodec.encode(snapshot))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }
            }
        }
    }

    private fun load(): List<HistoryEntry> =
        runCatching { if (file.exists()) HistoryCodec.decode(file.readText()) else emptyList() }.getOrDefault(emptyList())

    companion object {
        const val WRITE_DELAY_MS = 2_000L
    }
}
