package app.pitstop.video.core

import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A user playlist; items can mix YouTube, Bilibili and local videos. */
data class Playlist(val id: String, val name: String, val items: List<VideoItem> = emptyList())

/** Pure playlist operations + JSON codec (unit-tested). */
object PlaylistOps {
    /** Same video = same source, id and part (Bilibili parts share one id). */
    fun contains(p: Playlist, item: VideoItem) =
        p.items.any { it.source == item.source && it.id == item.id && it.part == item.part }

    fun add(p: Playlist, item: VideoItem): Playlist = if (contains(p, item)) p else p.copy(items = p.items + item)

    /** Id of the playlist that was the built-in "Starred" one; now an ordinary playlist (stars became follows). */
    const val STARRED = "starred"

    /** Appends [items] in order, skipping ones already in the playlist (or repeated in [items]). */
    fun addAll(p: Playlist, items: List<VideoItem>): Playlist {
        if (items.isEmpty()) return p
        val seen = p.items.mapTo(HashSet(p.items.size + items.size)) { Triple(it.source, it.id, it.part) }
        val fresh = items.filter { seen.add(Triple(it.source, it.id, it.part)) }
        return if (fresh.isEmpty()) p else p.copy(items = p.items + fresh)
    }

    fun removeAt(p: Playlist, index: Int): Playlist =
        if (index !in p.items.indices) p else p.copy(items = p.items.filterIndexed { i, _ -> i != index })

    /** [item] back at [index] after a removal (not twice when it was added again meanwhile). */
    fun putBack(p: Playlist, index: Int, item: VideoItem): Playlist =
        if (contains(p, item)) p else p.copy(items = p.items.toMutableList().apply { add(index.coerceIn(0, size), item) })

    /** Removes the items at [indices] (a multi-selection), keeping the order of the rest. */
    fun removeAll(p: Playlist, indices: Set<Int>): Playlist =
        if (indices.none { it in p.items.indices }) p else p.copy(items = Selection.removeSelected(p.items, indices))

    fun move(p: Playlist, from: Int, to: Int): Playlist {
        if (from !in p.items.indices || to !in p.items.indices || from == to) return p
        val list = p.items.toMutableList()
        list.add(to, list.removeAt(from))
        return p.copy(items = list)
    }

    fun toJson(playlists: List<Playlist>): String = JSONArray().apply {
        playlists.forEach { p ->
            put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("items", JSONArray().apply { p.items.forEach { put(itemToJson(it)) } })
            })
        }
    }.toString()

    /** One item in the format playlists.json uses (also used by history and backups). */
    fun itemToJson(v: VideoItem): JSONObject = JSONObject().apply {
        put("source", v.source.name)
        put("id", v.id)
        put("title", v.title)
        v.author?.let { put("author", it) }
        v.thumbnailUrl?.let { put("thumb", it) }
        v.durationSec?.let { put("duration", it) }
        v.extra?.let { put("extra", it) }
        v.part?.let { put("part", it) }
        v.authorId?.let { put("authorId", it) }
    }

    /** The item [itemToJson] wrote, or null when its source is unknown to this build. */
    fun itemFromJson(v: JSONObject): VideoItem? {
        val source = runCatching { SourceId.valueOf(v.getString("source")) }.getOrNull() ?: return null
        return VideoItem(
            source = source,
            id = v.getString("id"),
            title = v.optString("title"),
            author = v.optString("author").ifEmpty { null },
            thumbnailUrl = v.optString("thumb").ifEmpty { null },
            durationSec = if (v.has("duration")) v.getLong("duration") else null,
            extra = v.optString("extra").ifEmpty { null },
            part = if (v.has("part")) v.getInt("part") else null,
            authorId = v.optString("authorId").ifEmpty { null },
        )
    }

    fun fromJson(text: String): List<Playlist> {
        val arr = JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                val items = o.optJSONArray("items") ?: JSONArray()
                Playlist(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    items = (0 until items.length()).mapNotNull { j ->
                        runCatching { itemFromJson(items.getJSONObject(j)) }.getOrNull()
                    },
                )
            }.getOrNull()
        }
    }
}

/** Playlists persisted as JSON in app-private storage; shared by phone UI and car screens. */
class PlaylistStore(file: File) {
    private val store = JsonFileStore(
        file = file,
        tag = "playlists",
        default = { emptyList() },
        encode = PlaylistOps::toJson,
        decode = PlaylistOps::fromJson,
        debounceMs = 200L,
    )
    val playlists: StateFlow<List<Playlist>> = store.state

    fun get(id: String): Playlist? = store.value.firstOrNull { it.id == id }

    fun create(name: String, items: List<VideoItem> = emptyList()): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "Playlist" }, items)
        store.mutate { it + p }
        return p
    }

    fun rename(id: String, name: String) {
        edit(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    }
    fun delete(id: String) {
        store.mutate { list -> list.filterNot { it.id == id } }
    }
    fun deleteAll(ids: Set<String>) { store.mutate { list -> list.filterNot { it.id in ids } } }
    /** Every playlist replaced by [list] (restoring a backup). */
    fun replaceAll(list: List<Playlist>) { store.mutate { list } }
    fun removeAll(id: String, indices: Set<Int>) = edit(id) { PlaylistOps.removeAll(it, indices) }

    fun add(id: String, item: VideoItem) = edit(id) { PlaylistOps.add(it, item) }
    fun addAll(id: String, items: List<VideoItem>) = edit(id) { PlaylistOps.addAll(it, items) }
    fun removeAt(id: String, index: Int) = edit(id) { PlaylistOps.removeAt(it, index) }
    /** Undoes [removeAt]. */
    fun putBack(id: String, index: Int, item: VideoItem) = edit(id) { PlaylistOps.putBack(it, index, item) }
    fun move(id: String, from: Int, to: Int) = edit(id) { PlaylistOps.move(it, from, to) }
    /**
     * Replaces items everywhere [f] returns a substitute (e.g. a song that moved), dropping duplicates it
     * creates in a playlist. Returns how many items were replaced.
     */
    fun replaceItems(f: (VideoItem) -> VideoItem?): Int {
        var count = 0
        store.mutate { list ->
            count = 0
            list.map { p ->
                val items = p.items.map { old -> f(old)?.also { count++ } ?: old }
                if (items == p.items) p else p.copy(items = PlaylistOps.addAll(p.copy(items = emptyList()), items).items)
            }
        }
        return count
    }

    /** Saves a new order of the same items (Sort & filter → Keep this order). */
    fun reorder(id: String, items: List<VideoItem>) = edit(id) { p -> if (items.size == p.items.size) p.copy(items = items) else p }

    fun flush() = store.flushAsync()

    private fun edit(id: String, f: (Playlist) -> Playlist) { store.mutate { list -> list.map { if (it.id == id) f(it) else it } } }
}
