package app.pitstop.video.desktop

import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.BlockedVideo
import app.pitstop.video.core.Blocklist
import java.io.File
import app.pitstop.video.core.AudioFiles
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.Creator
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.I18n
import app.pitstop.video.core.SourceLinks
import app.pitstop.video.core.SAVED_CREATORS_FEED
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.feedsWith
import app.pitstop.video.core.followTarget
import app.pitstop.video.core.isFollowFeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

enum class Section { VIDEO, MUSIC, LIVE, LATER, PLAYLISTS, SETTINGS }

val Section.tab: Tab? get() = when (this) {
    Section.VIDEO -> Tab.VIDEO
    Section.MUSIC -> Tab.MUSIC
    Section.LIVE -> Tab.LIVE
    else -> null
}

/** UI state of the window: which tab and platform is open, and each tab's stack of pages. */
class AppState(val graph: DesktopGraph) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val player = DesktopPlayer(graph)
    val thumbs = Thumbnails(graph.http)

    var section by mutableStateOf(Section.VIDEO)
    var fullScreen by mutableStateOf(false)
    /** The watch page: the playing video fills the main area. Off shows the library with a side player. */
    var watching by mutableStateOf(false)
    private val selected = mutableStateMapOf<Tab, SourceId>()
    private val stacks = mutableStateMapOf<Tab, List<Page>>()
    private val lists = HashMap<Page, PagedList>()
    var playlistStack by mutableStateOf<List<Page>>(emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    fun toast(text: String) { _messages.tryEmit(text) }

    /** Keys for the list on screen (Esc / Ctrl+A while cards are selected); checked before the window's own. */
    var keyHandler: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null

    /** Folders, collections and offline rooms open a page instead of playing, so they can't be selected or queued. */
    fun isPlayable(item: VideoItem): Boolean =
        !graph.source(item.source).isFolder(item) && !item.id.startsWith(COLLECTION_PREFIX) && !item.id.startsWith(PagedList.OFFLINE_PREFIX)

    fun sourcesOf(tab: Tab): List<VideoSource> = graph.tabSources(tab)

    fun sourceOf(tab: Tab): VideoSource? {
        val all = sourcesOf(tab)
        return all.firstOrNull { it.id == selected[tab] } ?: all.firstOrNull()
    }

    fun selectSource(tab: Tab, source: VideoSource) {
        selected[tab] = source.id
        stacks[tab] = listOf(rootPage(source))
    }

    /** The first page of a platform: its first own feed (follow lists ask once per creator, so not those). */
    private fun rootPage(source: VideoSource): Page {
        val feeds = source.feedsWith(graph.creators)
        val feed = feeds.firstOrNull { !isFollowFeed(it.key) } ?: feeds.firstOrNull()
        return if (feed == null) Page.CreatorsPg(source) else Page.FeedPg(source, feed)
    }

    fun stack(tab: Tab): List<Page> {
        val source = sourceOf(tab) ?: return emptyList()
        val s = stacks[tab]
        if (s.isNullOrEmpty() || s.first().source?.id != source.id) {
            val fresh = listOf(rootPage(source))
            stacks[tab] = fresh
            return fresh
        }
        return s
    }

    /** Replaces the tab's pages with one (a feed chip, a category). */
    fun open(tab: Tab, page: Page) {
        stacks[tab].orEmpty().forEach(::drop)
        stacks[tab] = listOf(page)
    }

    fun push(tab: Tab, page: Page) {
        stacks[tab] = stack(tab) + page
    }

    fun back(tab: Tab) {
        val s = stack(tab)
        if (s.size > 1) {
            drop(s.last())
            stacks[tab] = s.dropLast(1)
        }
    }

    fun openFeedKey(tab: Tab, source: VideoSource, key: String) {
        val feed = source.feedsWith(graph.creators).firstOrNull { it.key == key } ?: return
        open(tab, if (feed.key == SAVED_CREATORS_FEED) Page.CreatorsPg(source) else Page.FeedPg(source, feed))
    }

    private fun drop(page: Page) {
        lists.remove(page)?.cancel()
    }

    /** The loader behind a page, made once per page and kept while the page is on a stack. */
    fun listFor(page: Page): PagedList = lists.getOrPut(page) {
        when (page) {
            is Page.FeedPg -> PagedList.forFeed(scope, page.source, page.feed, graph.creators)
            is Page.SearchPg -> PagedList(scope) { cursor -> page.source.searchPage(page.query, cursor) }
            is Page.CreatorPg -> PagedList(scope) { cursor -> page.source.creatorPage(page.authorId, cursor) }
            is Page.FolderPg -> PagedList(scope) {
                val src = page.source
                FeedPage(if (src.isFolder(page.folder)) src.browse(page.folder) else src.expand(page.folder).orEmpty())
            }
            is Page.CreatorsPg, is Page.PlaylistPg -> PagedList(scope) { FeedPage(emptyList()) }
        }
    }

    /** A tap on a row: folders and collections open as a page, anything else plays with the rest of the list. */
    fun activate(tab: Tab?, item: VideoItem, list: List<VideoItem>) {
        val source = graph.source(item.source)
        when {
            item.id.startsWith(PagedList.OFFLINE_PREFIX) -> toast(I18n.s.nothingHere)
            source.isFolder(item) || item.id.startsWith(COLLECTION_PREFIX) -> {
                val page = Page.FolderPg(source, item)
                if (tab != null) push(tab, page) else playlistStack = playlistStack + page
            }
            else -> {
                val playable = list.filterNot { it.id.startsWith(PagedList.OFFLINE_PREFIX) }
                // Discovery lists (feeds that aren't collections, searches, creator pages) queue the
                // platform's recommendations; collections, folders and playlists play in their order.
                val discovery = when (val page = tab?.let { stack(it).lastOrNull() }) {
                    is Page.FeedPg -> !page.source.isPlaylistFeed(page.feed)
                    is Page.SearchPg, is Page.CreatorPg -> true
                    else -> false
                }
                if (discovery) player.playBrowsed(playable, playable.indexOf(item)) else player.play(playable, playable.indexOf(item))
                if (!item.source.music) watching = true
            }
        }
    }

    fun openCreator(tab: Tab?, item: VideoItem) {
        val source = graph.source(item.source)
        val id = item.authorId ?: return
        if (!source.supportsCreators) return
        val page = Page.CreatorPg(source, id, item.author?.trim().orEmpty().ifEmpty { item.title })
        watching = false
        if (tab != null) push(tab, page) else {
            section = Section.entries.first { it.tab?.has(item.source) == true }
            push(section.tab!!, page)
        }
    }

    /** Plays a list (Play all, Shuffle, menus); a video opens the watch page, songs keep the library in view. */
    fun playAll(items: List<VideoItem>, start: Int) {
        val item = items.getOrNull(start) ?: return
        player.play(items, start)
        if (!item.source.music) watching = true
    }

    /**
     * Files dragged onto the window from Explorer: songs and videos play (in the order dropped), folders
     * join the music folders of On this computer.
     */
    fun dropFiles(files: List<File>) {
        val folders = files.filter { it.isDirectory }
        val media = files.filter { it.isFile && (AudioFiles.isAudio(it.name, "") || isVideoFile(it.name)) }
        folders.forEach(graph.computerMusic.folders::add)
        if (media.isNotEmpty()) {
            val items = media.map { VideoItem(SourceId.LOCAL_MUSIC, FolderBrowse.FILE + it.absolutePath, it.nameWithoutExtension, author = it.parentFile?.name) }
            player.play(items, 0)
            if (isVideoFile(media[0].name)) watching = true
        }
        if (folders.isNotEmpty()) {
            toast(I18n.s.droppedFolders(folders.size))
            if (media.isEmpty()) {
                section = Section.MUSIC
                watching = false
                selectSource(Tab.MUSIC, graph.computerMusic)
            }
        }
        if (folders.isEmpty() && media.isEmpty()) toast(I18n.s.droppedNothing)
    }

    fun creatorOf(item: VideoItem): Creator? = graph.source(item.source).followTarget(item)

    /** Opens [item]'s page on its platform in the system browser ([SourceLinks]); false when it has none. */
    fun openInBrowser(item: VideoItem): Boolean {
        val url = SourceLinks.webUrl(item) ?: return false
        val ok = runCatching {
            val desktop = java.awt.Desktop.getDesktop()
            if (!desktop.isSupported(java.awt.Desktop.Action.BROWSE)) error("no browser")
            desktop.browse(java.net.URI(url))
        }.isSuccess
        if (!ok) toast(I18n.s.cantOpenLink)
        return ok
    }

    /** The item whose block dialog (creator / video / category) is open. */
    var blocking by mutableStateOf<VideoItem?>(null)
    /** The platform whose category list is open to block categories. */
    var pickingCategories by mutableStateOf<VideoSource?>(null)

    fun blockVideo(video: BlockedVideo) {
        player.blockVideo(video)
        toast(I18n.s.blockedName(video.title))
    }

    fun blockCategory(category: BlockedCategory, quiet: Boolean = false) {
        player.blockCategory(category)
        if (!quiet) toast(I18n.s.blockedName(category.title))
    }

    /** Blocks [creator]: their items leave feeds, searches, recommendations and the waiting queue. */
    fun block(creator: Creator) {
        player.blockCreator(creator)
        toast(I18n.s.blockedName(creator.name))
    }

    fun unblock(creator: Creator) {
        Blocklist.unblock(creator)
        toast(I18n.s.unblockedName(creator.name))
    }

    fun toggleFollow(creator: Creator) {
        val was = graph.creators.isSaved(creator.source, creator.id)
        graph.creators.toggle(creator)
        toast(if (was) I18n.s.unfollowedName(creator.name) else I18n.s.followedName(creator.name))
    }
}

private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "wmv", "flv", "ts", "m2ts", "mpg", "mpeg", "3gp")

fun isVideoFile(name: String) = name.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS
