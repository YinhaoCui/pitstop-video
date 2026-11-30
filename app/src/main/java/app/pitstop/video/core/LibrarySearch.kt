package app.pitstop.video.core

/** A search result in the user's own lists: the item and the names of the lists that hold it. */
data class LibraryHit(val item: VideoItem, val lists: List<String>)

/**
 * Search across playlists (and Watch later / Listen later): songs, videos and live rooms whose title or
 * author contains every word of the query. Case, full-width / half-width and spaces don't matter.
 */
object LibrarySearch {
    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase().filterNot { it.isWhitespace() }

    /** The query's words, normalised; empty = no search. */
    fun words(query: String): List<String> = query.split(Regex("\\s+")).map(::normalize).filter { it.isNotEmpty() }

    fun matches(item: VideoItem, words: List<String>): Boolean {
        if (words.isEmpty()) return false
        val hay = normalize(item.title) + "\u0000" + normalize(item.author.orEmpty())
        return words.all { hay.contains(it) }
    }

    /** [lists]: list name → items, in display order. One hit per item (same source + id), in first-seen order. */
    fun search(lists: List<Pair<String, List<VideoItem>>>, query: String): List<LibraryHit> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        val hits = LinkedHashMap<Pair<SourceId, String>, LibraryHit>()
        for ((name, items) in lists) for (item in items) {
            if (!matches(item, w)) continue
            val key = item.source to item.id
            val old = hits[key]
            hits[key] = if (old == null) LibraryHit(item, listOf(name))
            else if (name in old.lists) old else old.copy(lists = old.lists + name)
        }
        return hits.values.toList()
    }
}
