package app.pitstop.video.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Watch later (videos) and Listen later (music): a section of its own, apart from playlists. Every
 * item menu can add to it; with [Settings.removeLaterWhenDone] an item leaves once it has been played
 * to the end. These are the pure rules (unit-tested); [LaterStore] keeps the two lists.
 */
object LaterLists {
    const val WATCH = "later:watch"
    const val LISTEN = "later:listen"

    fun idFor(item: VideoItem) = if (item.source.music) LISTEN else WATCH

    /** Played far enough to count as finished: 90% of a known length (credits and outros may be skipped). */
    fun finished(positionMs: Long, durationMs: Long): Boolean = durationMs > 0 && positionMs >= durationMs * 9 / 10

    /**
     * The item that finishing queue[[index]] completes, or null. A multi-part video (Bilibili 分P) is
     * complete only after its last part, so not while another part of it comes next. Live never ends.
     */
    fun completes(queue: List<VideoItem>, index: Int): VideoItem? {
        val item = queue.getOrNull(index) ?: return null
        if (item.source.live) return null
        val next = queue.getOrNull(index + 1)
        if (item.part != null && next != null && next.source == item.source && next.id == item.id) return null
        return item
    }

    /** Same video for the lists: source and id, any part (a list holds the whole video). */
    fun same(a: VideoItem, b: VideoItem) = a.source == b.source && a.id == b.id

    fun contains(list: List<VideoItem>, item: VideoItem) = list.any { same(it, item) }
    fun add(list: List<VideoItem>, items: List<VideoItem>) = items.fold(list) { acc, it -> if (contains(acc, it)) acc else acc + it }
    fun remove(list: List<VideoItem>, items: List<VideoItem>) = list.filterNot { old -> items.any { same(it, old) } }

    fun move(list: List<VideoItem>, from: Int, to: Int) = Reorder.move(list, from, to)
}

/** The two lists; [of] picks one by [LaterLists.WATCH] / [LaterLists.LISTEN]. */
data class LaterItems(val watch: List<VideoItem> = emptyList(), val listen: List<VideoItem> = emptyList()) {
    fun of(id: String) = if (id == LaterLists.LISTEN) listen else watch
    fun with(id: String, items: List<VideoItem>) = if (id == LaterLists.LISTEN) copy(listen = items) else copy(watch = items)
}

/** Watch later / Listen later, saved as JSON next to the playlists (in its own file). Shared by phone and desktop. */
class LaterStore(private val file: File) {
    private val _items = MutableStateFlow(load())
    val items: StateFlow<LaterItems> = _items.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    fun contains(item: VideoItem) = LaterLists.contains(_items.value.of(LaterLists.idFor(item)), item)

    /** Adds [item] to its list, or takes it out when it is there. Returns true when it is now in the list. */
    fun toggle(item: VideoItem): Boolean {
        val now = !contains(item)
        if (now) add(listOf(item)) else remove(listOf(item))
        return now
    }

    /** Each item goes to its own list (a selection may mix videos and songs). */
    fun add(items: List<VideoItem>) = items.groupBy(LaterLists::idFor).forEach { (id, group) ->
        mutate { it.with(id, LaterLists.add(it.of(id), group)) }
    }

    fun remove(items: List<VideoItem>) = items.groupBy(LaterLists::idFor).forEach { (id, group) ->
        mutate { it.with(id, LaterLists.remove(it.of(id), group)) }
    }

    fun clear(id: String) = mutate { it.with(id, emptyList()) }

    /** Both lists replaced (restoring a backup). */
    fun replaceAll(items: LaterItems) = mutate { items }

    fun move(id: String, from: Int, to: Int) = mutate { it.with(id, LaterLists.move(it.of(id), from, to)) }

    /** Playback finished [item]: it leaves its list when the user chose so (Settings → Playback). */
    fun finished(item: VideoItem) {
        if (Settings.removeLaterWhenDone.value && contains(item)) remove(listOf(item))
    }

    private fun mutate(f: (LaterItems) -> LaterItems) {
        _items.update(f)
        scope.launch {
            writeLock.withLock {
                // Read here, not before the launch: writes can run in any order, and the last one must hold the newest lists.
                val snapshot = _items.value
                // A full disk must not crash the app; the lists stay in memory and the next change writes again.
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    // The playlist codec stores both lists (same item format as playlists.json).
                    tmp.writeText(PlaylistOps.toJson(listOf(Playlist(LaterLists.WATCH, "watch", snapshot.watch), Playlist(LaterLists.LISTEN, "listen", snapshot.listen))))
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                }.onFailure { ErrorLog.record("later", "save", it.javaClass.simpleName) }
            }
        }
    }

    private fun load(): LaterItems = runCatching {
        if (!file.exists()) return@runCatching LaterItems()
        val lists = PlaylistOps.fromJson(file.readText())
        LaterItems(
            watch = lists.firstOrNull { it.id == LaterLists.WATCH }?.items.orEmpty(),
            listen = lists.firstOrNull { it.id == LaterLists.LISTEN }?.items.orEmpty(),
        )
    }.getOrDefault(LaterItems())
}
