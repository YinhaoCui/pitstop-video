package app.pitstop.video.core

import java.io.File
import kotlinx.coroutines.flow.StateFlow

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
    fun add(list: List<VideoItem>, items: List<VideoItem>): List<VideoItem> {
        if (items.isEmpty()) return list
        val seen = list.mapTo(HashSet(list.size + items.size)) { it.source to it.id }
        val fresh = items.filter { seen.add(it.source to it.id) }
        return if (fresh.isEmpty()) list else list + fresh
    }
    fun remove(list: List<VideoItem>, items: List<VideoItem>): List<VideoItem> {
        if (items.isEmpty()) return list
        val drop = items.mapTo(HashSet(items.size)) { it.source to it.id }
        return list.filterNot { (it.source to it.id) in drop }
    }

    /** [item] back at [index] after a removal (not twice when it was added again meanwhile). */
    fun putBack(list: List<VideoItem>, index: Int, item: VideoItem): List<VideoItem> =
        if (contains(list, item)) list else list.toMutableList().apply { add(index.coerceIn(0, size), item) }

    fun move(list: List<VideoItem>, from: Int, to: Int) = Reorder.move(list, from, to)
}

/** The two lists; [of] picks one by [LaterLists.WATCH] / [LaterLists.LISTEN]. */
data class LaterItems(val watch: List<VideoItem> = emptyList(), val listen: List<VideoItem> = emptyList()) {
    fun of(id: String) = if (id == LaterLists.LISTEN) listen else watch
    fun with(id: String, items: List<VideoItem>) = if (id == LaterLists.LISTEN) copy(listen = items) else copy(watch = items)
}

/** Watch later / Listen later, saved as JSON next to the playlists (in its own file). Shared by phone and desktop. */
class LaterStore(file: File) {
    private val store = JsonFileStore(
        file = file,
        tag = "later",
        default = { LaterItems() },
        encode = { snapshot ->
            PlaylistOps.toJson(listOf(Playlist(LaterLists.WATCH, "watch", snapshot.watch), Playlist(LaterLists.LISTEN, "listen", snapshot.listen)))
        },
        decode = { text ->
            val lists = PlaylistOps.fromJson(text)
            LaterItems(
                watch = lists.firstOrNull { it.id == LaterLists.WATCH }?.items.orEmpty(),
                listen = lists.firstOrNull { it.id == LaterLists.LISTEN }?.items.orEmpty(),
            )
        },
        debounceMs = 200L,
    )
    val items: StateFlow<LaterItems> = store.state

    fun contains(item: VideoItem) = LaterLists.contains(store.value.of(LaterLists.idFor(item)), item)

    /** Adds [item] to its list, or takes it out when it is there. Returns true when it is now in the list. */
    fun toggle(item: VideoItem): Boolean {
        val now = !contains(item)
        if (now) add(listOf(item)) else remove(listOf(item))
        return now
    }

    /** Each item goes to its own list (a selection may mix videos and songs). */
    fun add(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val grouped = items.groupBy(LaterLists::idFor)
        store.mutate { cur ->
            var next = cur
            grouped.forEach { (id, group) -> next = next.with(id, LaterLists.add(next.of(id), group)) }
            next
        }
    }

    fun remove(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val grouped = items.groupBy(LaterLists::idFor)
        store.mutate { cur ->
            var next = cur
            grouped.forEach { (id, group) -> next = next.with(id, LaterLists.remove(next.of(id), group)) }
            next
        }
    }

    /** Undoes the removal of [item] from place [index] of the list [id]. */
    fun putBack(id: String, index: Int, item: VideoItem) { store.mutate { it.with(id, LaterLists.putBack(it.of(id), index, item)) } }

    fun clear(id: String) { store.mutate { it.with(id, emptyList()) } }

    /** Both lists replaced (restoring a backup). */
    fun replaceAll(items: LaterItems) { store.mutate { items } }

    fun move(id: String, from: Int, to: Int) { store.mutate { it.with(id, LaterLists.move(it.of(id), from, to)) } }

    fun flush() = store.flushAsync()

    /** Playback finished [item]: it leaves its list when the user chose so (Settings → Playback). */
    fun finished(item: VideoItem) {
        if (Settings.removeLaterWhenDone.value && contains(item)) remove(listOf(item))
    }
}
