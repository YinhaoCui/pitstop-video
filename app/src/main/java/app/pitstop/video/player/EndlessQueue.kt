package app.pitstop.video.player

import app.pitstop.video.core.ListPager
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.pickRelated
import app.pitstop.video.core.withoutBlocked
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * A queue that goes on ([HubState.endless]): the rest of a list played in its order ([followList]), or
 * the platform's recommendations ([followRelated]). New items go through [applyQueue] and [order];
 * [update] changes the hub's state. Runs on the hub's main-thread [scope].
 */
internal class EndlessQueue(
    private val scope: CoroutineScope,
    private val sources: Map<SourceId, VideoSource>,
    private val order: QueueOrder,
    private val state: () -> HubState,
    private val update: ((HubState) -> HubState) -> Unit,
    private val applyQueue: (QueueOps.Result) -> Unit,
) {
    private var keepBlocked = false

    /** The rest of the list being played ([followList]); null when there is none. */
    private var listPager: ListPager? = null
        set(value) {
            field = value
            update { it.copy(endless = value != null || relatedMode) }
        }

    /** The queue is topped up with the platform's recommendations ([followRelated]), endlessly. */
    var relatedMode = false
        set(value) {
            field = value
            if (!value) usedSeeds.clear()
            update { it.copy(endless = value || listPager != null) }
        }
    /** The list a related queue was started from: played as before if the platform recommends nothing. */
    private var browsedFrom: Pair<List<VideoItem>, Int>? = null
    private var relatedJob: Job? = null
    /** Queue items whose recommendations were already added ([keyOf]). */
    private val usedSeeds = HashSet<String>()

    /** Not in the queue (any more) and not to be added to it by itself: taken out, played, or before the pick. */
    private val left = HashSet<VideoItem>()

    fun leaveOut(items: Collection<VideoItem>) { left += items }

    fun allow(items: Collection<VideoItem>) { left -= items.toSet() }

    /** A new queue was picked or cleared: it doesn't go on. */
    fun reset() {
        left.clear()
        relatedMode = false
        listPager = null
        browsedFrom = null
        relatedJob?.cancel()
    }

    /** The queue is topped up with recommendations; [list] at [index] is where its first item was picked. */
    fun followRelated(list: List<VideoItem>, index: Int) {
        relatedMode = true
        browsedFrom = list to index
    }

    /** The queue goes on with the pages of [pager]. [own]: the user's own collection, which keeps blocked items. */
    fun followList(pager: ListPager, own: Boolean) {
        keepBlocked = own
        listPager = pager
    }

    /** Waits for a load of more items that is under way. */
    suspend fun awaitMore() {
        relatedJob?.join()
    }

    /** Item [i] of a queue ending at [last] started: an endless queue gets more before it runs out. */
    fun topUp(i: Int, last: Int) {
        // List pages are asked for a little early, so a failed request has another chance.
        if (i >= last - (if (listPager != null) LIST_AHEAD else 0)) exploreMore()
    }

    /** The next page of the list being played ([followList]). */
    private fun loadListPage(pager: ListPager) {
        relatedJob = scope.launch {
            update { it.copy(loadingMore = true) }
            try {
                val queue = state().queue + left
                val found = withContext(Dispatchers.IO) {
                    pager.more(queue) { page ->
                        page.filterNot { item -> sources[item.source]?.let { it.isFolder(item) || (!keepBlocked && it.isBlocked(item)) } == true }
                    }
                }
                if (listPager !== pager) return@launch
                if (found.isNotEmpty()) {
                    val s = state()
                    applyQueue(QueueOps.Result(s.queue + order.more(found, s.shuffle), s.index))
                }
                if (pager.next == null) listPager = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline or refused: asked again when the next item starts or the queue is scrolled.
            } finally {
                if (relatedJob === coroutineContext[Job]) update { it.copy(loadingMore = false) }
            }
        }
    }

    /**
     * More for an endless queue: the last item started, or the queue was scrolled to its end. A list
     * played in order goes on with its next page; a related queue gets more recommendations.
     * They come from the newest item not asked yet, so each batch leads further from the first pick
     * (an item with nothing new hands over to the one before it).
     */
    fun exploreMore() {
        if (relatedJob?.isActive == true) return
        listPager?.let { loadListPage(it); return }
        if (!relatedMode) return
        val source = { item: VideoItem -> sources[item.source]?.takeIf { it.supportsRelated } }
        relatedJob = scope.launch {
            update { it.copy(loadingMore = true) }
            try {
                // A few seeds at most per request: one with nothing new hands over to the next.
                repeat(MAX_SEEDS_PER_LOAD) {
                    val q = state().queue
                    val seed = q.asReversed().firstOrNull { keyOf(it) !in usedSeeds && source(it) != null } ?: return@launch
                    val src = source(seed)!!
                    usedSeeds += keyOf(seed)
                    val found = runCatching { withContext(Dispatchers.IO) { src.related(seed) } }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                    val s = state()
                    if (!relatedMode) return@launch
                    val from = browsedFrom
                    browsedFrom = null
                    val picked = pickRelated(src.withoutBlocked(found), s.queue + left, RELATED_COUNT, src::isFolder)
                    if (picked.isNotEmpty()) {
                        order.added(picked)
                        applyQueue(QueueOps.Result(s.queue + picked, s.index))
                        return@launch
                    }
                    if (from != null && s.queue.size == 1 && from.first.getOrNull(from.second)?.let(::keyOf) == keyOf(seed)) {
                        // Nothing recommended for the first pick: the list it came from plays on, as before.
                        relatedMode = false
                        order.reset(from.first)
                        applyQueue(QueueOps.Result(from.first, from.second))
                        return@launch
                    }
                }
            } finally {
                if (relatedJob === coroutineContext[Job]) update { it.copy(loadingMore = false) }
            }
        }
    }

    companion object {
        /** Recommendations added to a related queue at a time. */
        const val RELATED_COUNT = 10
        /** A list played in order loads its next page when this many items are left. */
        const val LIST_AHEAD = 2
        /** Items asked for recommendations, at most, before a load gives up (none had anything new). */
        const val MAX_SEEDS_PER_LOAD = 3
    }
}
