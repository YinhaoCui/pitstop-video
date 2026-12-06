package app.pitstop.video.core

/**
 * The rest of a list that is being played in its order (a following feed, a creator's videos): [next] is
 * the cursor of its following page, null at the end.
 */
class ListPager(next: String?, private val page: suspend (cursor: String) -> FeedPage) {
    var next: String? = next
        private set

    /**
     * What the following page adds to [queue], as [pick] filters it. Pages that add nothing are skipped,
     * [MAX_PAGES] at most per call. A page that fails to load throws and is asked for again next time.
     */
    suspend fun more(queue: List<VideoItem>, pick: (List<VideoItem>) -> List<VideoItem> = { it }): List<VideoItem> {
        repeat(MAX_PAGES) {
            val p = page(next ?: return emptyList())
            next = p.next
            val fresh = pickRelated(pick(p.items), queue, Int.MAX_VALUE)
            if (fresh.isNotEmpty()) return fresh
        }
        return emptyList()
    }

    private companion object {
        const val MAX_PAGES = 3
    }
}
