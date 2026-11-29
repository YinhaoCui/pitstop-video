package app.pitstop.video.desktop

import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.FOLLOWED_WORKS_FEED
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.LiveFollow
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.followedWorks
import app.pitstop.video.core.following
import app.pitstop.video.core.loadFeedPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the browse area shows; the back button pops the stack of these. */
sealed interface Page {
    val source: VideoSource?

    data class FeedPg(override val source: VideoSource, val feed: Feed) : Page
    data class SearchPg(override val source: VideoSource, val query: String) : Page
    data class CreatorPg(override val source: VideoSource, val authorId: String, val name: String) : Page
    data class FolderPg(override val source: VideoSource, val folder: VideoItem) : Page
    /** The followed creators of one platform (opens each one's page). */
    data class CreatorsPg(override val source: VideoSource) : Page
    data class PlaylistPg(val playlistId: String) : Page { override val source: VideoSource? get() = null }
}

/** Items of one page, loaded a page at a time as the grid nears its end. */
class PagedList(
    private val scope: CoroutineScope,
    /** Filled by [fetch] for the Following list: rooms whose streamer is offline. */
    private val offlineIds: Set<String> = emptySet(),
    /** A list that is already known (a playlist, Watch later): shown at once, nothing to load. */
    initial: List<VideoItem>? = null,
    private val fetch: suspend (String?) -> FeedPage,
) {
    data class State(
        val items: List<VideoItem> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
        val end: Boolean = false,
        /** Live rooms whose streamer is offline (Following list): shown greyed. */
        val offline: Set<String> = emptySet(),
    )

    private val _state = MutableStateFlow(if (initial != null) State(items = initial, end = true) else State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var cursor: String? = null
    private var job: Job? = null

    init { if (initial == null) loadMore() }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.end) return
        _state.value = s.copy(loading = true, error = null)
        job = scope.launch {
            try {
                val page = fetch(cursor)
                cursor = page.next
                val seen = _state.value.items.map { it.source to it.id }.toSet()
                val fresh = page.items.filter { (it.source to it.id) !in seen }
                _state.value = _state.value.copy(
                    items = _state.value.items + fresh,
                    loading = false,
                    offline = offlineIds.toSet(),
                    // A page with nothing new also ends it, so a misbehaving cursor can't loop forever.
                    end = page.next == null || fresh.isEmpty(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = (e as? UserFacingException)?.message ?: e.message ?: e.toString())
            }
        }
    }

    fun retry() {
        _state.value = _state.value.copy(error = null)
        loadMore()
    }

    fun cancel() = job?.cancel()

    companion object {
        /** [items] as they are, in order (repeats kept, so positions match the stored list). */
        fun fixed(scope: CoroutineScope, items: List<VideoItem>) = PagedList(scope, initial = items) { FeedPage(emptyList()) }

        /** Placeholder rows for followed streamers whose room couldn't be listed. */
        const val OFFLINE_PREFIX = "offline:"

        /** The loader for a feed, including the follow feeds the phone shows after Categories. */
        fun forFeed(scope: CoroutineScope, source: VideoSource, feed: Feed, creators: CreatorStore): PagedList = when (feed.key) {
            FOLLOWED_WORKS_FEED -> PagedList(scope) { FeedPage(source.followedWorks(creators)) }
            LiveFollow.FEED -> {
                val offline = mutableSetOf<String>()
                PagedList(scope, offline) {
                    val rooms = source.following(creators)
                    val items = rooms.map { r ->
                        r.item ?: VideoItem(source.id, OFFLINE_PREFIX + r.creator.id, r.creator.name, author = r.creator.name, authorId = r.creator.id)
                    }
                    offline += rooms.zip(items).filter { (r, _) -> !r.live }.map { (_, item) -> item.id }
                    FeedPage(items)
                }
            }
            else -> PagedList(scope) { cursor -> source.loadFeedPage(feed, cursor) }
        }
    }
}
