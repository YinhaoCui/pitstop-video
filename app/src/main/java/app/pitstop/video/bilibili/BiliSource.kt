package app.pitstop.video.bilibili

import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.Category
import app.pitstop.video.core.Chapter
import app.pitstop.video.core.CommentPage
import app.pitstop.video.core.cleanChapters
import app.pitstop.video.core.Danmaku
import app.pitstop.video.core.I18n
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.Picked
import app.pitstop.video.core.pick
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.Published
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.categoryKey

class BiliSource(private val api: BiliApi, private val cookies: BiliCookieJar) : VideoSource {
    override val id = SourceId.BILIBILI
    override val displayName get() = I18n.s.bilibili

    override fun feeds(): List<Feed> = buildList {
        add(Feed(FEED_RECOMMENDED, I18n.s.recommended))
        add(Feed(FEED_POPULAR, I18n.s.popular))
        if (cookies.loggedIn.value) {
            add(Feed(FEED_FOLLOWING, I18n.s.following))
            add(Feed(FEED_FAVOURITES, I18n.s.favourites))
        }
    }

    override suspend fun load(feed: Feed): List<VideoItem> = when (feed.key) {
        FEED_POPULAR -> api.popular()
        FEED_FOLLOWING -> api.following().items
        FEED_FAVOURITES -> api.myFavourites(SourceId.BILIBILI)
        else -> feed.categoryKey()?.toIntOrNull()?.let { api.zonePage(it, 1).items } ?: api.recommended()
    }

    /** Following scrolls endlessly; the cursor is Bilibili's offset plus our page number ("offset|page"). */
    override suspend fun loadPage(feed: Feed, cursor: String?): FeedPage {
        val n = cursor?.toIntOrNull() ?: 1
        when (feed.key) {
            FEED_POPULAR -> return api.popularPage(n)
            FEED_RECOMMENDED -> return api.recommendedPage(n)
            FEED_FOLLOWING -> {}
            FEED_FAVOURITES -> return super.loadPage(feed, cursor)
            else -> {
                // A zone (分区) picked in Categories: its recommendation feed, endless.
                val tid = feed.categoryKey()?.toIntOrNull() ?: return super.loadPage(feed, cursor)
                return api.zonePage(tid, n)
            }
        }
        val (offset, page) = cursor?.split('|', limit = 2)?.let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 2) } ?: (null to 1)
        val p = api.following(offset, page)
        return p.copy(next = p.next?.let { "$it|${page + 1}" })
    }

    override suspend fun search(query: String) = api.search(query)

    /** Bilibili's video zones (分区). Only top-level zones have a working video list, so sub-zones are not offered. */
    override suspend fun categories(): List<Category> = api.zones().map { Category(it.tid.toString(), it.name) }

    override val blocksCategories: Boolean get() = true

    /** A zone also blocks its sub-zones (items carry the sub-zone). */
    override suspend fun categoryBlock(category: Category): BlockedCategory {
        val zones = runCatching { api.zones() }.getOrDefault(emptyList())
        val (zone, sub) = category.key.toIntOrNull()?.let { BiliZones.locate(zones, it) } ?: return BlockedCategory.of(id, category)
        return if (sub == null) BiliZones.block(id, zone) else BlockedCategory.of(id, Category(sub.tid.toString(), sub.name))
    }

    /** The item's sub-zone, then the zone it belongs to. */
    override suspend fun blockableCategories(item: VideoItem): List<Category> {
        val own = item.category ?: return emptyList()
        val zones = runCatching { api.zones() }.getOrDefault(emptyList())
        val (zone, sub) = own.key.toIntOrNull()?.let { BiliZones.locate(zones, it) } ?: return listOfNotNull(own.takeIf { it.title.isNotBlank() })
        return listOfNotNull(sub?.let { Category(it.tid.toString(), it.name.ifBlank { own.title }) }, Category(zone.tid.toString(), zone.name))
    }

    /** Endless search; the cursor is the next page number. */
    override suspend fun searchPage(query: String, cursor: String?): FeedPage =
        api.searchPage(query, cursor?.toIntOrNull() ?: 1)

    override fun searchOptions() = BiliOptions.search()

    override suspend fun searchPage(query: String, cursor: String?, picked: Picked): FeedPage =
        api.searchPage(query, cursor?.toIntOrNull() ?: 1, order = picked[BiliOptions.SORT], duration = picked[BiliOptions.LENGTH])

    override suspend fun suggestions(query: String): List<String> = api.suggestions(query)

    override val supportsCreators get() = true

    override fun creatorOptions() = BiliOptions.creator()

    override suspend fun creatorPage(authorId: String, cursor: String?, picked: Picked): FeedPage =
        api.uploaderPage(authorId, cursor?.toIntOrNull() ?: 1, SourceId.BILIBILI, picked.pick(BiliOptions.SORT, "pubdate"))

    override suspend fun creatorVideos(authorId: String) = api.uploaderVideos(authorId, SourceId.BILIBILI)

    override suspend fun creatorPage(authorId: String, cursor: String?): FeedPage =
        api.uploaderPage(authorId, cursor?.toIntOrNull() ?: 1, SourceId.BILIBILI)

    /** Favourites folders and 合集 open like folders; their videos can be saved to a playlist. */
    override fun isFolder(item: VideoItem) = BiliFavs.parse(item.id) != null

    override suspend fun browse(item: VideoItem): List<VideoItem> = api.favouriteItems(item.id, SourceId.BILIBILI).orEmpty()

    /** 分P: a video with several parts becomes one queue entry per part; a favourites row plays its videos. */
    override suspend fun expand(item: VideoItem): List<VideoItem>? {
        api.favouriteItems(item.id, SourceId.BILIBILI)?.let { return it }
        if (item.part != null) return null
        val v = api.view(item.id)
        if (v.pages.size <= 1) return null
        return v.pages.map { p ->
            VideoItem(
                source = SourceId.BILIBILI,
                id = item.id,
                title = BiliSubtitles.partTitle(v.title.ifEmpty { item.title }, p.page, p.name),
                author = item.author ?: v.author,
                thumbnailUrl = item.thumbnailUrl ?: v.cover,
                durationSec = p.durationSec.takeIf { it > 0 },
                extra = p.cid.toString(),
                part = p.page,
            )
        }
    }

    override suspend fun resolve(item: VideoItem): PlayableStream {
        val cid = item.extra?.toLongOrNull() ?: api.cidOf(item.id)
        return api.playUrl(item.id, cid)
    }

    /** The chapters of the part being played (its cid), from the player info its subtitles came with. */
    override suspend fun chapters(item: VideoItem): List<Chapter> {
        val cid = item.extra?.toLongOrNull() ?: api.cidOf(item.id)
        return cleanChapters(api.chapters(item.id, cid), (item.durationSec ?: 0) * 1000)
    }

    override suspend fun published(item: VideoItem): Published? = api.publishedMs(item.id)?.let { Published(it) }

    override val supportsDanmaku get() = true

    /** The segments used last: turning the phone or changing the style lays them out again. */
    private val danmaku = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<Danmaku>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Danmaku>>) = size > 8
    })

    override suspend fun danmaku(item: VideoItem, segment: Int): List<Danmaku> {
        val key = "${item.id}|${item.extra}|$segment"
        return danmaku[key] ?: api.danmaku(item.extra?.toLongOrNull() ?: api.cidOf(item.id), segment).also { danmaku[key] = it }
    }

    override fun isPlaylistFeed(feed: Feed) = feed.key == FEED_FAVOURITES

    override fun isFollowingFeed(feed: Feed) = feed.key == FEED_FOLLOWING

    override val supportsRelated get() = true

    override suspend fun related(item: VideoItem) = api.related(item.id, SourceId.BILIBILI)

    override val supportsComments get() = true

    override suspend fun comments(item: VideoItem, cursor: String?): CommentPage =
        BiliComments.aid(item.id)?.let { api.comments(it, cursor) } ?: CommentPage(emptyList())

    /** The cursor is "root comment id|page". */
    override suspend fun commentReplies(item: VideoItem, cursor: String): CommentPage {
        val aid = BiliComments.aid(item.id) ?: return CommentPage(emptyList())
        return api.commentReplies(aid, cursor.substringBefore('|'), cursor.substringAfter('|').toIntOrNull() ?: 1)
    }

    companion object {
        const val FEED_RECOMMENDED = "recommended"
        const val FEED_POPULAR = "popular"
        const val FEED_FOLLOWING = "following"
        const val FEED_FAVOURITES = "favourites"
    }
}
