package app.pitstop.video.player

import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedKind
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.FollowedWorks
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.LibrarySearch
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.feedKind
import app.pitstop.video.core.feedsFor
import app.pitstop.video.core.feedsWith
import app.pitstop.video.core.folderTracks
import app.pitstop.video.core.followedWorks
import app.pitstop.video.core.loadFeedPage
import app.pitstop.video.core.withoutBlocked
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A browsable place in the media library that Android Auto's media app, Assistant and other media
 * browsers see (see [PlaybackService]). Free of Android types so the tree is unit-tested.
 */
sealed interface LibraryNode {
    data object Root : LibraryNode
    /** Root rows past the host's root limit (Android Auto shows a few as tabs). */
    data object More : LibraryNode
    data object Playlists : LibraryNode
    data class Playlist(val id: String) : LibraryNode
    /** Watch later ([listen] false) or Listen later. */
    data class Later(val listen: Boolean) : LibraryNode
    data object History : LibraryNode
    /** The latest uploads of the creators followed on the music platforms, mixed. */
    data object FollowedMusic : LibraryNode
    data class Platform(val source: SourceId) : LibraryNode
    /** A platform feed by its key, creators' feeds ([app.pitstop.video.core.CREATOR_FEED_PREFIX]) included. */
    data class Feed(val source: SourceId, val key: String) : LibraryNode
    /** The creators followed on one platform; each opens their feed. */
    data class Creators(val source: SourceId) : LibraryNode
    /** An album, show or platform playlist ([VideoSource.isFolder]); only known after its list was shown. */
    data class Folder(val source: SourceId, val id: String) : LibraryNode
    /** Items of the user's own lists matching a search. */
    data class SearchLists(val query: String) : LibraryNode
    /** One platform's results for a search. */
    data class SearchPlatform(val source: SourceId, val query: String) : LibraryNode
}

/** What a media id names: a list, one playable item of a list, or "shuffle this list". */
sealed interface LibraryRef {
    data class Node(val node: LibraryNode) : LibraryRef
    /** Track [index] of [list]'s playable items; [source], [id] and [part] find it again if the list changed. */
    data class Item(val list: LibraryNode, val index: Int, val source: SourceId, val id: String, val part: Int? = null) : LibraryRef
    data class Shuffle(val list: LibraryNode) : LibraryRef
}

/**
 * Media ids: URL-encoded segments joined by "/". `n/<node>` a list, `i/<index>/<SOURCE>/<part>/<id>/<node>`
 * an item of a list, `s/<node>` shuffle a list. A node is its kind and arguments, e.g. `playlist/<id>`,
 * `feed/YT_MUSIC/<key>`. An id carries everything needed to find the item again after a restart.
 */
object MediaIds {
    private const val SEP = "/"

    fun encode(ref: LibraryRef): String = when (ref) {
        is LibraryRef.Node -> join(listOf("n") + segments(ref.node))
        is LibraryRef.Item -> join(
            listOf("i", ref.index.toString(), ref.source.name, ref.part?.toString().orEmpty(), ref.id) + segments(ref.list),
        )
        is LibraryRef.Shuffle -> join(listOf("s") + segments(ref.list))
    }

    fun encode(node: LibraryNode): String = encode(LibraryRef.Node(node))

    /** Null for ids this app didn't make (or an older build's, of a kind gone since). */
    fun decode(mediaId: String): LibraryRef? = runCatching {
        val p = mediaId.split(SEP).map { URLDecoder.decode(it, "UTF-8") }
        when (p[0]) {
            "n" -> node(p.drop(1))?.let { LibraryRef.Node(it) }
            "s" -> node(p.drop(1))?.let { LibraryRef.Shuffle(it) }
            "i" -> node(p.drop(5))?.let { LibraryRef.Item(it, p[1].toInt(), SourceId.valueOf(p[2]), p[4], p[3].toIntOrNull()) }
            else -> null
        }
    }.getOrNull()

    private fun join(parts: List<String>) = parts.joinToString(SEP) { URLEncoder.encode(it, "UTF-8") }

    private fun segments(node: LibraryNode): List<String> = when (node) {
        LibraryNode.Root -> listOf("root")
        LibraryNode.More -> listOf("more")
        LibraryNode.Playlists -> listOf("playlists")
        is LibraryNode.Playlist -> listOf("playlist", node.id)
        is LibraryNode.Later -> listOf("later", if (node.listen) "listen" else "watch")
        LibraryNode.History -> listOf("history")
        LibraryNode.FollowedMusic -> listOf("followed")
        is LibraryNode.Platform -> listOf("platform", node.source.name)
        is LibraryNode.Feed -> listOf("feed", node.source.name, node.key)
        is LibraryNode.Creators -> listOf("creators", node.source.name)
        is LibraryNode.Folder -> listOf("folder", node.source.name, node.id)
        is LibraryNode.SearchLists -> listOf("search", node.query)
        is LibraryNode.SearchPlatform -> listOf("searchin", node.source.name, node.query)
    }

    private fun node(p: List<String>): LibraryNode? = when (p.getOrNull(0)) {
        "root" -> LibraryNode.Root
        "more" -> LibraryNode.More
        "playlists" -> LibraryNode.Playlists
        "playlist" -> LibraryNode.Playlist(p[1])
        "later" -> when (p[1]) { "listen" -> LibraryNode.Later(true); "watch" -> LibraryNode.Later(false); else -> null }
        "history" -> LibraryNode.History
        "followed" -> LibraryNode.FollowedMusic
        "platform" -> LibraryNode.Platform(SourceId.valueOf(p[1]))
        "feed" -> LibraryNode.Feed(SourceId.valueOf(p[1]), p[2])
        "creators" -> LibraryNode.Creators(SourceId.valueOf(p[1]))
        "folder" -> LibraryNode.Folder(SourceId.valueOf(p[1]), p[2])
        "search" -> LibraryNode.SearchLists(p[1])
        "searchin" -> LibraryNode.SearchPlatform(SourceId.valueOf(p[1]), p[2])
        else -> null
    }
}

/** One row of a library list. Lists ([LibraryRef.Node]) open; everything else plays. */
data class LibraryEntry(
    val ref: LibraryRef,
    val title: String,
    val subtitle: String? = null,
    val artUri: String? = null,
    /** The video or song the row plays; null for lists and the shuffle row. */
    val item: VideoItem? = null,
    /** The heading the row is shown under (search results). */
    val group: String? = null,
) {
    val browsable: Boolean get() = ref is LibraryRef.Node
}

/** How playing from a list queues, as the phone and car screen do for the same list. */
enum class ListPlay {
    /** The list is the queue ([PlaybackHub.playQueue]): the user's lists, folders. */
    QUEUE,
    /** A discovery list or search ([PlaybackHub.playBrowsed]): the platform's recommendations follow. */
    BROWSED,
    /** A following feed or a creator's videos ([PlaybackHub.playInOrder]), page after page. */
    IN_ORDER,
    /** A platform collection of the user's (favourites, liked ...): in order, blocked items kept. */
    OWN_IN_ORDER,
}

/** Play [items] from [index] the [play] way; [shuffle]: all of them in random order instead. */
data class PlayRequest(
    val items: List<VideoItem>,
    val index: Int,
    val play: ListPlay,
    val shuffle: Boolean = false,
    /** Cursor of the page after [items] ([ListPlay.IN_ORDER] lists). */
    val next: String? = null,
    val pages: (suspend (cursor: String) -> FeedPage)? = null,
)

/** What a spoken "play ..." does. */
sealed interface VoicePlay {
    /** Go on with the queue there is (the session's play resumes it). */
    data object Resume : VoicePlay
    data class Play(val request: PlayRequest) : VoicePlay
    data object NotFound : VoicePlay
}

/** What the library reads: the app's stores and platforms (fakes in tests). */
interface LibraryData {
    val playlists: List<Playlist>
    val later: LaterItems
    /** Newest first. */
    val history: List<HistoryEntry>
    /** The music platforms as the Music bar shows them (order and hidden ones from Settings → Platforms). */
    val musicSources: List<VideoSource>
    val creators: CreatorStore
}

/**
 * The media library tree, paging, playing from a row and search. The user's own lists are read fresh
 * every time; platform lists are loaded on demand, cached for a while ([CACHE_MS]) and capped
 * ([NETWORK_MAX]). Every call that may touch the network is a suspend function: callers run it off the
 * main thread.
 */
class MediaLibrary(private val data: LibraryData, private val now: () -> Long = System::currentTimeMillis) {
    /** Root rows the host shows (Android Auto: its tab limit); the rest go under [LibraryNode.More]. */
    @Volatile var rootLimit: Int = Int.MAX_VALUE

    private val t get() = I18n.s

    // --- The tree ----------------------------------------------------------------------------------

    /** Root rows in order; lists that are empty right now are left out. */
    fun rootNodes(): List<LibraryNode> = buildList {
        if (data.playlists.any { it.items.isNotEmpty() }) add(LibraryNode.Playlists)
        if (data.later.watch.isNotEmpty()) add(LibraryNode.Later(false))
        if (data.later.listen.isNotEmpty()) add(LibraryNode.Later(true))
        if (data.history.isNotEmpty()) add(LibraryNode.History)
        if (followSources().isNotEmpty()) add(LibraryNode.FollowedMusic)
        data.musicSources.forEach { add(LibraryNode.Platform(it.id)) }
    }

    private fun rootSplit(): Pair<List<LibraryNode>, List<LibraryNode>> {
        val all = rootNodes()
        val limit = rootLimit
        if (limit < 2 || all.size <= limit) return all to emptyList()
        return all.take(limit - 1) to all.drop(limit - 1)
    }

    /** Music platforms with followed creators. */
    private fun followSources() = data.musicSources.filter { it.supportsCreators && data.creators.forSource(it.id).isNotEmpty() }

    private fun source(id: SourceId): VideoSource? = data.musicSources.firstOrNull { it.id == id }

    private fun isFolder(item: VideoItem) = source(item.source)?.isFolder(item) == true

    /** The row that opens [node]. */
    fun nodeEntry(node: LibraryNode): LibraryEntry {
        val own = (node as? LibraryNode.Playlist)?.let { p -> data.playlists.firstOrNull { it.id == p.id }?.items }
            ?: (node as? LibraryNode.Later)?.let(::ownTracks)
        val folder = (node as? LibraryNode.Folder)?.let { synchronized(folders) { folders[it.source to it.id] } }
        return LibraryEntry(
            LibraryRef.Node(node), title(node).orEmpty(), subtitle = own?.let(t::itemCount) ?: folder?.author,
            artUri = folder?.thumbnailUrl,
        )
    }

    private fun title(node: LibraryNode): String? = when (node) {
        LibraryNode.Root -> t.appName
        LibraryNode.More -> t.libraryMore
        LibraryNode.Playlists -> t.playlists
        is LibraryNode.Playlist -> data.playlists.firstOrNull { it.id == node.id }?.name
        is LibraryNode.Later -> if (node.listen) t.listenLaterList else t.watchLaterList
        LibraryNode.History -> t.libraryRecent
        LibraryNode.FollowedMusic -> t.followedMusic
        is LibraryNode.Platform -> t.sourceName(node.source)
        is LibraryNode.Feed -> source(node.source)?.let { s ->
            s.feedsWith(data.creators).firstOrNull { it.key == node.key }?.title
                ?: data.creators.feedsFor(s.id).firstOrNull { it.key == node.key }?.title
        }
        is LibraryNode.Creators -> t.savedCreators
        is LibraryNode.Folder -> synchronized(folders) { folders[node.source to node.id] }?.title
        is LibraryNode.SearchLists -> t.libraryInYourLists
        is LibraryNode.SearchPlatform -> t.sourceName(node.source)
    }

    /** The user's own lists, read now (they change on the phone); null for other nodes. */
    private fun ownTracks(node: LibraryNode): List<VideoItem>? = when (node) {
        is LibraryNode.Playlist -> data.playlists.firstOrNull { it.id == node.id }?.items
        is LibraryNode.Later -> if (node.listen) data.later.listen else data.later.watch
        LibraryNode.History -> data.history.map { it.item }
        is LibraryNode.SearchLists -> libraryHits(node.query)
        else -> null
    }

    /** Rows of [node] that need no network; null for lists loaded from a platform. */
    fun localChildren(node: LibraryNode): List<LibraryEntry>? = when (node) {
        LibraryNode.Root -> rootSplit().let { (shown, rest) ->
            shown.map(::nodeEntry) + if (rest.isEmpty()) emptyList() else listOf(nodeEntry(LibraryNode.More))
        }
        LibraryNode.More -> rootSplit().second.map(::nodeEntry)
        LibraryNode.Playlists -> data.playlists.filter { it.items.isNotEmpty() }.map { nodeEntry(LibraryNode.Playlist(it.id)) }
        is LibraryNode.Playlist, is LibraryNode.Later, LibraryNode.History, is LibraryNode.SearchLists ->
            ownTracks(node).orEmpty().let { ownRows(node, it) }
        is LibraryNode.Platform -> source(node.source)?.let(::platformRows).orEmpty()
        is LibraryNode.Creators -> data.creators.feedsFor(node.source).map {
            LibraryEntry(LibraryRef.Node(LibraryNode.Feed(node.source, it.key)), it.title)
        }
        else -> null
    }

    private fun ownRows(node: LibraryNode, items: List<VideoItem>): List<LibraryEntry> {
        val shuffle = node is LibraryNode.Playlist || node is LibraryNode.Later
        val head = if (shuffle && items.size > 1) listOf(LibraryEntry(LibraryRef.Shuffle(node), t.shuffle)) else emptyList()
        return head + items.take(OWN_MAX).mapIndexed { i, item -> itemEntry(node, i, item) }
    }

    private fun itemEntry(list: LibraryNode, index: Int, item: VideoItem) = LibraryEntry(
        LibraryRef.Item(list, index, item.source, item.id, item.part),
        item.title.ifBlank { "—" }, item.author?.takeIf { it.isNotBlank() }, item.thumbnailUrl, item,
    )

    /** A platform's feeds as on the car screen; the follow lists only when someone is followed there. */
    private fun platformRows(s: VideoSource): List<LibraryEntry> {
        val follows = data.creators.forSource(s.id).isNotEmpty()
        return s.feedsWith(data.creators).mapNotNull { feed ->
            when (s.feedKind(feed)) {
                FeedKind.SAVED_CREATORS -> if (follows) LibraryEntry(LibraryRef.Node(LibraryNode.Creators(s.id)), feed.title) else null
                FeedKind.FOLLOWED_WORKS -> if (follows) LibraryEntry(LibraryRef.Node(LibraryNode.Feed(s.id, feed.key)), feed.title) else null
                // Live rooms are not part of the music library.
                FeedKind.LIVE_FOLLOWING -> null
                else -> LibraryEntry(LibraryRef.Node(LibraryNode.Feed(s.id, feed.key)), feed.title)
            }
        }
    }

    /** All rows of [node]. */
    suspend fun children(node: LibraryNode): List<LibraryEntry> =
        localChildren(node) ?: loaded(node)?.let { rows(node, it) }.orEmpty()

    /** Rows [page] × [pageSize] of [node]; platform lists load further pages as needed, up to [NETWORK_MAX]. */
    suspend fun page(node: LibraryNode, page: Int, pageSize: Int): List<LibraryEntry> {
        localChildren(node)?.let { return slice(it, page, pageSize) }
        val list = loaded(node) ?: return emptyList()
        list.ensure(((page.toLong() + 1) * pageSize).coerceAtMost(NETWORK_MAX.toLong()).toInt())
        return slice(rows(node, list), page, pageSize)
    }

    // --- Platform lists ----------------------------------------------------------------------------

    /** A list loaded from platforms; [rows] may hold folders, which are not part of what plays. */
    private inner class Loaded(
        val rows: MutableList<VideoItem>,
        val play: ListPlay,
        var next: String? = null,
        val pages: (suspend (String) -> FeedPage)? = null,
        /** Applied to each page (blocked items out of discovery lists). */
        val filter: (List<VideoItem>) -> List<VideoItem> = { it },
    ) {
        val at = now()
        private val more = Mutex()
        val tracks: List<VideoItem> get() = synchronized(rows) { rows.filterNot { isFolder(it) } }

        /** Loads pages until [count] rows (a few pages per call at most). */
        suspend fun ensure(count: Int) = more.withLock {
            var tries = 0
            while (synchronized(rows) { rows.size } < count && tries++ < 3) {
                val cursor = next ?: break
                val page = pages?.invoke(cursor) ?: break
                synchronized(rows) {
                    val seen = rows.mapTo(HashSet()) { it.id }
                    rows += filter(page.items).filter { seen.add(it.id) }
                }
                next = page.next
            }
        }
    }

    private val cache = object : LinkedHashMap<LibraryNode, Loaded>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LibraryNode, Loaded>?) = size > 40
    }

    /** Folders seen in lists, so their node can be opened (and named) later. */
    private val folders = object : LinkedHashMap<Pair<SourceId, String>, VideoItem>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<SourceId, String>, VideoItem>?) = size > 1000
    }

    private suspend fun loaded(node: LibraryNode): Loaded? {
        synchronized(cache) { cache[node] }?.takeIf { now() - it.at < CACHE_MS }?.let { return it }
        val fresh = fetch(node) ?: return null
        synchronized(cache) { cache[node] = fresh }
        return fresh
    }

    private suspend fun fetch(node: LibraryNode): Loaded? = when (node) {
        is LibraryNode.Folder -> {
            val s = source(node.source)
            val folder = synchronized(folders) { folders[node.source to node.id] }
            if (s == null || folder == null) null else Loaded(s.browse(folder).toMutableList(), ListPlay.QUEUE)
        }
        LibraryNode.FollowedMusic -> {
            val lists = coroutineScope {
                followSources().map { s -> async { s.withoutBlocked(s.followedWorks(data.creators)) } }.awaitAll()
            }
            Loaded(FollowedWorks.interleave(lists, NETWORK_MAX).toMutableList(), ListPlay.IN_ORDER)
        }
        is LibraryNode.Feed -> source(node.source)?.let { s ->
            val feed = Feed(node.key, "")
            when (s.feedKind(feed)) {
                FeedKind.FOLLOWED_WORKS -> Loaded(s.withoutBlocked(s.followedWorks(data.creators)).toMutableList(), ListPlay.IN_ORDER)
                FeedKind.SAVED_CREATORS, FeedKind.LIVE_FOLLOWING -> null
                FeedKind.COLLECTION -> paged(ListPlay.OWN_IN_ORDER, { it }) { s.loadFeedPage(feed, it) }
                FeedKind.IN_ORDER -> paged(ListPlay.IN_ORDER, s::withoutBlocked) { s.loadFeedPage(feed, it) }
                FeedKind.DISCOVERY -> paged(ListPlay.BROWSED, s::withoutBlocked) { s.loadFeedPage(feed, it) }
            }
        }
        is LibraryNode.SearchPlatform -> source(node.source)?.let { s ->
            paged(ListPlay.BROWSED, s::withoutBlocked) { s.searchPage(node.query, it) }
        }
        else -> null
    }

    private suspend fun paged(play: ListPlay, filter: (List<VideoItem>) -> List<VideoItem>, page: suspend (String?) -> FeedPage): Loaded {
        val first = page(null)
        return Loaded(filter(first.items).distinctBy { it.id }.toMutableList(), play, first.next, { page(it) }, filter)
    }

    /** [list]'s rows, at most [NETWORK_MAX]: folders open, other items play (numbered among the tracks). */
    private fun rows(node: LibraryNode, list: Loaded): List<LibraryEntry> {
        val shown = synchronized(list.rows) { list.rows.take(NETWORK_MAX) }
        var track = 0
        return shown.map { item ->
            if (isFolder(item)) {
                synchronized(folders) { folders[item.source to item.id] = item }
                LibraryEntry(
                    LibraryRef.Node(LibraryNode.Folder(item.source, item.id)), item.title.ifBlank { "—" },
                    item.author?.takeIf { it.isNotBlank() }, item.thumbnailUrl,
                )
            } else itemEntry(node, track++, item)
        }
    }

    // --- Playing -----------------------------------------------------------------------------------

    /** The playable items of [node] and how they play; null when [node] is not a list of items. */
    private suspend fun playable(node: LibraryNode): PlayRequest? {
        ownTracks(node)?.let { return PlayRequest(it, 0, ListPlay.QUEUE) }
        val list = loaded(node) ?: return null
        return PlayRequest(list.tracks, 0, list.play, next = list.next, pages = list.pages)
    }

    /** What picking [ref] plays; null when it can't be found (any more). */
    suspend fun request(ref: LibraryRef): PlayRequest? = when (ref) {
        is LibraryRef.Node -> playable(ref.node)?.takeIf { it.items.isNotEmpty() }
        is LibraryRef.Shuffle -> playable(ref.list)?.takeIf { it.items.isNotEmpty() }?.let { PlayRequest(it.items, 0, ListPlay.QUEUE, shuffle = true) }
        is LibraryRef.Item -> playable(ref.list)?.let { r ->
            val i = locate(r.items, ref)
            if (i < 0) null else r.copy(index = i)
        }
    }

    /** The row [ref] names. */
    suspend fun entry(ref: LibraryRef): LibraryEntry? = when (ref) {
        is LibraryRef.Node -> nodeEntry(ref.node)
        is LibraryRef.Shuffle -> LibraryEntry(ref, t.shuffle)
        is LibraryRef.Item -> request(ref)?.let { itemEntry(ref.list, it.index, it.items[it.index]) }
    }

    // --- Search and voice --------------------------------------------------------------------------

    /** The platform searched when the user's lists have nothing: the first shown music platform that searches. */
    fun searchSource(): VideoSource? = data.musicSources.firstOrNull { it.supportsSearch }

    /** Items of the user's lists matching [query]: playlists first, then Watch later and Listen later. */
    fun libraryHits(query: String): List<VideoItem> = LibrarySearch.search(
        data.playlists.map { it.name to it.items } +
            listOf(t.watchLaterList to data.later.watch, t.listenLaterList to data.later.listen),
        query,
    ).map { it.item }

    /** Playlists whose name holds every word of [query]. */
    private fun playlistsMatching(query: String): List<Playlist> {
        val words = LibrarySearch.words(query)
        if (words.isEmpty()) return emptyList()
        return data.playlists.filter { p -> p.items.isNotEmpty() && LibrarySearch.normalize(p.name).let { n -> words.all(n::contains) } }
    }

    /**
     * Search results as a list: playlists named like [query] and items of the user's lists, then the
     * first searching music platform's results ([searchSource]). A failing platform leaves the lists' part.
     */
    suspend fun search(query: String): List<LibraryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val mine = t.libraryInYourLists
        val lists = playlistsMatching(q).map { nodeEntry(LibraryNode.Playlist(it.id)).copy(group = mine) } +
            localChildren(LibraryNode.SearchLists(q)).orEmpty().map { it.copy(group = mine) }
        val s = searchSource() ?: return lists
        val node = LibraryNode.SearchPlatform(s.id, q)
        val found = try {
            loaded(node)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return lists + found?.let { rows(node, it) }.orEmpty().map { it.copy(group = t.sourceName(s.id)) }
    }

    /**
     * A spoken "play [query]". Nothing said: go on with the queue there is ([hasQueue]), else the first
     * playlist. Otherwise a playlist of that name, then the matching items of the user's lists, then the
     * first result of the first searching music platform, played like a tapped search result.
     */
    suspend fun voice(query: String, hasQueue: Boolean): VoicePlay {
        val q = query.trim()
        if (q.isEmpty()) {
            if (hasQueue) return VoicePlay.Resume
            val first = data.playlists.firstOrNull { it.items.isNotEmpty() } ?: return VoicePlay.NotFound
            return VoicePlay.Play(PlayRequest(first.items, 0, ListPlay.QUEUE))
        }
        val name = LibrarySearch.normalize(q)
        data.playlists.firstOrNull { it.items.isNotEmpty() && LibrarySearch.normalize(it.name) == name }?.let {
            return VoicePlay.Play(PlayRequest(it.items, 0, ListPlay.QUEUE))
        }
        libraryHits(q).takeIf { it.isNotEmpty() }?.let { return VoicePlay.Play(PlayRequest(it, 0, ListPlay.QUEUE)) }
        val s = searchSource() ?: return VoicePlay.NotFound
        val found = s.withoutBlocked(s.searchPage(q, null).items)
        val tracks = found.filterNot(s::isFolder)
        if (tracks.isNotEmpty()) return VoicePlay.Play(PlayRequest(tracks, 0, ListPlay.BROWSED))
        // Only albums or shows found: the first one's tracks.
        val folder = found.firstOrNull() ?: return VoicePlay.NotFound
        val inside = s.folderTracks(folder, NETWORK_MAX)
        return if (inside.isEmpty()) VoicePlay.NotFound else VoicePlay.Play(PlayRequest(inside, 0, ListPlay.QUEUE))
    }

    companion object {
        /** Most rows shown of a platform list. */
        const val NETWORK_MAX = 100
        /** Most rows shown of one of the user's own lists (playing still queues all of it). */
        const val OWN_MAX = 500
        /** How long a loaded platform list is reused. */
        const val CACHE_MS = 10 * 60_000L

        /** Page [page] of [pageSize] rows; empty past the end or for a bad request. */
        fun <T> slice(list: List<T>, page: Int, pageSize: Int): List<T> {
            if (page < 0 || pageSize <= 0) return emptyList()
            val from = page.toLong() * pageSize
            if (from >= list.size) return emptyList()
            return list.subList(from.toInt(), minOf(list.size.toLong(), from + pageSize).toInt())
        }

        /** Where [ref]'s item is in [items]: its index when it is still there, else wherever it moved; -1 when gone. */
        fun locate(items: List<VideoItem>, ref: LibraryRef.Item): Int {
            fun same(v: VideoItem) = v.source == ref.source && v.id == ref.id && v.part == ref.part
            return if (items.getOrNull(ref.index)?.let(::same) == true) ref.index else items.indexOfFirst(::same)
        }
    }
}
