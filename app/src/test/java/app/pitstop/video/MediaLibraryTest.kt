package app.pitstop.video

import app.pitstop.video.core.Creator
import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.player.LibraryData
import app.pitstop.video.player.LibraryEntry
import app.pitstop.video.player.LibraryNode
import app.pitstop.video.player.LibraryRef
import app.pitstop.video.player.ListPlay
import app.pitstop.video.player.MediaIds
import app.pitstop.video.player.MediaLibrary
import app.pitstop.video.player.VoicePlay
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLibraryTest {
    private fun song(id: String, title: String = id, source: SourceId = SourceId.NETEASE) = VideoItem(source, id, title, author = "A")

    /** A music platform: [feed] pages of [pageSize] songs ([pageCount] pages), folders "list:..." open to [folder]. */
    private class FakeSource(
        override val id: SourceId,
        override val supportsSearch: Boolean = true,
        override val supportsCreators: Boolean = false,
        private val pageSize: Int = 40,
        private val pageCount: Int = 5,
        private val results: List<VideoItem> = emptyList(),
        private val folder: List<VideoItem> = emptyList(),
        private val withFolder: Boolean = false,
    ) : VideoSource {
        override val displayName = id.name
        var pagesLoaded = 0
        override fun feeds() = listOf(Feed("hot", "Hot"), Feed("fav", "Favourites"))
        override fun isPlaylistFeed(feed: Feed) = feed.key == "fav"
        override suspend fun load(feed: Feed) = loadPage(feed, null).items
        override suspend fun loadPage(feed: Feed, cursor: String?): FeedPage {
            pagesLoaded++
            val n = cursor?.toInt() ?: 0
            val songs = (0 until pageSize).map { VideoItem(id, "${feed.key}-$n-$it", "Song $n $it") }
            val items = if (withFolder && n == 0) listOf(VideoItem(id, "list:album", "Album")) + songs else songs
            return FeedPage(items, if (n + 1 < pageCount) "${n + 1}" else null)
        }
        override suspend fun search(query: String) = results
        override suspend fun resolve(item: VideoItem) = PlayableStream(item.id)
        override fun isFolder(item: VideoItem) = item.id.startsWith("list:")
        override suspend fun browse(item: VideoItem) = folder
        override suspend fun creatorPage(authorId: String, cursor: String?) =
            FeedPage(listOf(VideoItem(id, "by-$authorId", "Work of $authorId")))
    }

    private class Data(
        override var playlists: List<Playlist> = emptyList(),
        override var later: LaterItems = LaterItems(),
        override var history: List<HistoryEntry> = emptyList(),
        override var musicSources: List<VideoSource> = emptyList(),
        override val creators: CreatorStore = CreatorStore(File.createTempFile("creators", ".json").apply { writeText("[]"); deleteOnExit() }),
    ) : LibraryData

    private fun titles(entries: List<LibraryEntry>) = entries.map { it.title }
    private fun nodes(entries: List<LibraryEntry>) = entries.map { (it.ref as LibraryRef.Node).node }

    @Test fun mediaIdsRoundTrip() {
        val odd = "a/b:c %2F d?x=1&y=你好+"
        val refs = listOf(
            LibraryRef.Node(LibraryNode.Root),
            LibraryRef.Node(LibraryNode.More),
            LibraryRef.Node(LibraryNode.Playlists),
            LibraryRef.Node(LibraryNode.Playlist(odd)),
            LibraryRef.Node(LibraryNode.Later(true)),
            LibraryRef.Node(LibraryNode.Later(false)),
            LibraryRef.Node(LibraryNode.History),
            LibraryRef.Node(LibraryNode.FollowedMusic),
            LibraryRef.Node(LibraryNode.Platform(SourceId.YT_MUSIC)),
            LibraryRef.Node(LibraryNode.Feed(SourceId.NETEASE, "creator:$odd")),
            LibraryRef.Node(LibraryNode.Creators(SourceId.SOUNDCLOUD)),
            LibraryRef.Node(LibraryNode.Folder(SourceId.GDRIVE, "list:show:https://x/feed.xml")),
            LibraryRef.Node(LibraryNode.SearchLists(odd)),
            LibraryRef.Node(LibraryNode.SearchPlatform(SourceId.BILI_MUSIC, "")),
            LibraryRef.Item(LibraryNode.Playlist("p1"), 7, SourceId.BILIBILI, "BV1xx/$odd", part = 3),
            LibraryRef.Item(LibraryNode.Feed(SourceId.YT_MUSIC, "hot"), 0, SourceId.YT_MUSIC, "", part = null),
            LibraryRef.Shuffle(LibraryNode.Later(true)),
        )
        refs.forEach { assertEquals(it, MediaIds.decode(MediaIds.encode(it))) }
        assertEquals(refs.size, refs.map(MediaIds::encode).toSet().size)
        assertNull(MediaIds.decode(""))
        assertNull(MediaIds.decode("x/y"))
        assertNull(MediaIds.decode("n/platform/NOT_A_SOURCE"))
        assertNull(MediaIds.decode("i/notanumber/NETEASE//id/history"))
    }

    @Test fun rootListsWhatHasItemsThenPlatforms() {
        val a = FakeSource(SourceId.NETEASE, supportsCreators = true)
        val b = FakeSource(SourceId.GDRIVE)
        val data = Data(
            playlists = listOf(Playlist("p0", "Empty"), Playlist("p1", "Road", listOf(song("1")))),
            later = LaterItems(listen = listOf(song("2"))),
            history = listOf(HistoryEntry(song("3"), 1L)),
            musicSources = listOf(a, b),
        )
        val library = MediaLibrary(data)
        assertEquals(
            listOf(LibraryNode.Playlists, LibraryNode.Later(true), LibraryNode.History, LibraryNode.Platform(SourceId.NETEASE), LibraryNode.Platform(SourceId.GDRIVE)),
            nodes(library.localChildren(LibraryNode.Root)!!),
        )
        // Followed music shows once someone is followed on a music platform that lists creators.
        data.creators.toggle(Creator(SourceId.NETEASE, "c1", "Singer"))
        assertEquals(LibraryNode.FollowedMusic, nodes(library.localChildren(LibraryNode.Root)!!)[3])
        // Titles in the app's language.
        val s = I18n.s
        assertEquals(listOf(s.playlists, s.listenLaterList, s.libraryRecent, s.followedMusic, s.sourceName(SourceId.NETEASE), s.sourceName(SourceId.GDRIVE)), titles(library.localChildren(LibraryNode.Root)!!))
        // Empty playlists are left out.
        assertEquals(listOf("Road"), titles(library.localChildren(LibraryNode.Playlists)!!))
    }

    @Test fun rootRowsPastTheHostLimitGoUnderMore() {
        val data = Data(
            playlists = listOf(Playlist("p", "P", listOf(song("1")))),
            musicSources = listOf(SourceId.NETEASE, SourceId.SOUNDCLOUD, SourceId.GDRIVE, SourceId.LOCAL_MUSIC).map { FakeSource(it) },
        )
        val library = MediaLibrary(data)
        library.rootLimit = 4
        assertEquals(
            listOf(LibraryNode.Playlists, LibraryNode.Platform(SourceId.NETEASE), LibraryNode.Platform(SourceId.SOUNDCLOUD), LibraryNode.More),
            nodes(library.localChildren(LibraryNode.Root)!!),
        )
        assertEquals(
            listOf(LibraryNode.Platform(SourceId.GDRIVE), LibraryNode.Platform(SourceId.LOCAL_MUSIC)),
            nodes(library.localChildren(LibraryNode.More)!!),
        )
    }

    @Test fun playlistRowsPlayTheWholePlaylistFromThePickedItem() = runBlocking {
        val items = (0 until 5).map { song("s$it") }
        val data = Data(playlists = listOf(Playlist("p", "P", items)))
        val library = MediaLibrary(data)
        val rows = library.children(LibraryNode.Playlist("p"))
        assertEquals(LibraryRef.Shuffle(LibraryNode.Playlist("p")), rows[0].ref)
        assertEquals(listOf("s0", "s1", "s2", "s3", "s4"), rows.drop(1).map { it.item!!.id })
        val third = rows[3].ref as LibraryRef.Item
        // A cold id (only the string) finds the list and the item again.
        val request = library.request(MediaIds.decode(MediaIds.encode(third))!!)!!
        assertEquals(items, request.items)
        assertEquals(2, request.index)
        assertEquals(ListPlay.QUEUE, request.play)
        // The playlist was reordered on the phone: the item is found where it went.
        data.playlists = listOf(Playlist("p", "P", listOf(items[2]) + (items - items[2])))
        assertEquals(0, library.request(third)!!.index)
        data.playlists = listOf(Playlist("p", "P", items.take(2)))
        assertNull(library.request(third))
        val shuffle = library.request(LibraryRef.Shuffle(LibraryNode.Playlist("p")))!!
        assertTrue(shuffle.shuffle)
        assertEquals(items.take(2), shuffle.items)
    }

    @Test fun historyIsNewestFirstWithoutShuffle() = runBlocking {
        val data = Data(history = listOf(HistoryEntry(song("new"), 2L), HistoryEntry(song("old"), 1L)))
        val rows = MediaLibrary(data).children(LibraryNode.History)
        assertEquals(listOf("new", "old"), rows.map { it.item!!.id })
    }

    @Test fun ownListsAreCappedButPlayInFull() = runBlocking {
        val items = (0 until MediaLibrary.OWN_MAX + 20).map { song("s$it") }
        val data = Data(later = LaterItems(listen = items))
        val library = MediaLibrary(data)
        val rows = library.children(LibraryNode.Later(true))
        assertEquals(MediaLibrary.OWN_MAX + 1, rows.size)
        assertEquals(items.size, library.request(rows[1].ref)!!.items.size)
    }

    @Test fun platformFeedsPageAndCap() = runBlocking {
        val source = FakeSource(SourceId.NETEASE)
        val library = MediaLibrary(Data(musicSources = listOf(source)))
        assertEquals(listOf("Hot", "Favourites"), titles(library.localChildren(LibraryNode.Platform(SourceId.NETEASE))!!))
        val hot = LibraryNode.Feed(SourceId.NETEASE, "hot")
        val first = library.page(hot, 0, 20)
        assertEquals(20, first.size)
        assertEquals(1, source.pagesLoaded)
        assertEquals("hot-1-0", library.page(hot, 2, 20).first().item!!.id)
        assertEquals(2, source.pagesLoaded)
        // Never more than NETWORK_MAX rows, however many pages the feed has.
        assertEquals(MediaLibrary.NETWORK_MAX, library.page(hot, 0, Int.MAX_VALUE).size)
        assertTrue(library.page(hot, 5, 20).isEmpty())
        // A discovery feed plays like a tapped feed item: the platform's recommendations follow.
        assertEquals(ListPlay.BROWSED, library.request(first[3].ref)!!.play)
        assertEquals(3, library.request(first[3].ref)!!.index)
        // A collection plays in its order, with the pages after it.
        val fav = library.children(LibraryNode.Feed(SourceId.NETEASE, "fav"))
        val request = library.request(fav[0].ref)!!
        assertEquals(ListPlay.OWN_IN_ORDER, request.play)
        assertEquals("1", request.next)
    }

    @Test fun foldersOpenAndAreNotPartOfTheQueue() = runBlocking {
        val inside = listOf(song("t1", source = SourceId.SOUNDCLOUD), song("t2", source = SourceId.SOUNDCLOUD))
        val source = FakeSource(SourceId.SOUNDCLOUD, pageSize = 3, pageCount = 1, folder = inside, withFolder = true)
        val library = MediaLibrary(Data(musicSources = listOf(source)))
        val rows = library.children(LibraryNode.Feed(SourceId.SOUNDCLOUD, "hot"))
        val folder = LibraryNode.Folder(SourceId.SOUNDCLOUD, "list:album")
        assertEquals(LibraryRef.Node(folder), rows[0].ref)
        assertEquals("Album", library.nodeEntry(folder).title)
        // Tracks are numbered without the folder.
        assertEquals(0, (rows[1].ref as LibraryRef.Item).index)
        assertEquals(3, library.request(rows[1].ref)!!.items.size)
        val tracks = library.children(folder)
        assertEquals(listOf("t1", "t2"), tracks.map { it.item!!.id })
        val r = library.request(tracks[1].ref)!!
        assertEquals(ListPlay.QUEUE, r.play)
        assertEquals(1, r.index)
    }

    @Test fun followRowsOnlyWithFollowedCreators() = runBlocking {
        val source = FakeSource(SourceId.NETEASE, supportsCreators = true)
        val data = Data(musicSources = listOf(source))
        val library = MediaLibrary(data)
        assertEquals(listOf("Hot", "Favourites"), titles(library.localChildren(LibraryNode.Platform(SourceId.NETEASE))!!))
        data.creators.toggle(Creator(SourceId.NETEASE, "c1", "Singer"))
        val s = I18n.s
        assertEquals(listOf(s.followedMusic, s.savedCreators, "Hot", "Favourites"), titles(library.localChildren(LibraryNode.Platform(SourceId.NETEASE))!!))
        assertEquals(listOf("Singer"), titles(library.localChildren(LibraryNode.Creators(SourceId.NETEASE))!!))
        val works = library.children(LibraryNode.FollowedMusic)
        assertEquals(listOf("by-c1"), works.map { it.item!!.id })
        assertEquals(ListPlay.IN_ORDER, library.request(works[0].ref)!!.play)
    }

    @Test fun searchListsYourListsFirstThenTheFirstSearchingPlatform() = runBlocking {
        val noSearch = FakeSource(SourceId.LOCAL_MUSIC, supportsSearch = false, results = listOf(song("radio", "Hello radio", SourceId.LOCAL_MUSIC)))
        val platform = FakeSource(SourceId.NETEASE, results = listOf(song("web1", "Hello web"), song("web2", "Hello again")))
        val data = Data(
            playlists = listOf(Playlist("p", "Morning", listOf(song("mine", "Hello mine"), song("other", "Other")))),
            musicSources = listOf(noSearch, platform),
        )
        val library = MediaLibrary(data)
        assertEquals(SourceId.NETEASE, library.searchSource()!!.id)
        val results = library.search("hello")
        assertEquals(listOf("mine", "web1", "web2"), results.map { it.item!!.id })
        assertEquals(I18n.s.libraryInYourLists, results[0].group)
        assertEquals(I18n.s.sourceName(SourceId.NETEASE), results[1].group)
        assertEquals(ListPlay.QUEUE, library.request(results[0].ref)!!.play)
        assertEquals(ListPlay.BROWSED, library.request(results[2].ref)!!.play)
        assertEquals(1, library.request(results[2].ref)!!.index)
        // A playlist named like the query is listed before the items.
        assertEquals(LibraryRef.Node(LibraryNode.Playlist("p")), library.search("morning").first().ref)
    }

    @Test fun voicePlaysYourListsBeforeThePlatform() = runBlocking {
        val platform = FakeSource(SourceId.NETEASE, results = listOf(song("web1", "Hello web"), song("web2", "Hello again")))
        val road = Playlist("r", "Road trip", listOf(song("r1"), song("r2")))
        val data = Data(
            playlists = listOf(Playlist("e", "Empty"), road, Playlist("m", "Mix", listOf(song("mine", "Hello mine")))),
            musicSources = listOf(platform),
        )
        val library = MediaLibrary(data)
        assertEquals(VoicePlay.Resume, library.voice("", hasQueue = true))
        assertEquals(road.items, (library.voice(" ", hasQueue = false) as VoicePlay.Play).request.items)
        assertEquals(road.items, (library.voice("road trip", hasQueue = true) as VoicePlay.Play).request.items)
        val mine = (library.voice("hello", hasQueue = true) as VoicePlay.Play).request
        assertEquals(listOf("mine"), mine.items.map { it.id })
        assertEquals(ListPlay.QUEUE, mine.play)
        val web = (library.voice("again", hasQueue = true) as VoicePlay.Play).request
        assertEquals(listOf("web1", "web2"), web.items.map { it.id })
        assertEquals(0, web.index)
        assertEquals(ListPlay.BROWSED, web.play)
        data.musicSources = emptyList()
        assertEquals(VoicePlay.NotFound, library.voice("again", hasQueue = true))
    }

    @Test fun pagingSlices() {
        val list = (0 until 10).toList()
        assertEquals(listOf(0, 1, 2, 3), MediaLibrary.slice(list, 0, 4))
        assertEquals(listOf(8, 9), MediaLibrary.slice(list, 2, 4))
        assertTrue(MediaLibrary.slice(list, 3, 4).isEmpty())
        assertEquals(list, MediaLibrary.slice(list, 0, Int.MAX_VALUE))
        assertTrue(MediaLibrary.slice(list, 1, Int.MAX_VALUE).isEmpty())
        assertTrue(MediaLibrary.slice(list, -1, 4).isEmpty())
        assertTrue(MediaLibrary.slice(list, 0, 0).isEmpty())
    }
}
