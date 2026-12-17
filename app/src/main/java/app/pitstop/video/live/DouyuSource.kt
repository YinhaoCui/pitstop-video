package app.pitstop.video.live

import app.pitstop.video.core.groupBlock
import app.pitstop.video.core.BlockedCategory
import android.content.Context
import app.pitstop.video.core.Category
import app.pitstop.video.core.Creator
import app.pitstop.video.core.FollowedRoom
import app.pitstop.video.core.DESKTOP_UA
import app.pitstop.video.core.Feed
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.StreamPolicy
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.categoryKey
import app.pitstop.video.core.getString
import app.pitstop.video.core.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.SecureRandom

/**
 * Douyu (斗鱼) live rooms. Lists popular rooms and every category's rooms, searches rooms (endlessly),
 * and plays the web player's FLV stream.
 * The play URL is signed in pure Kotlin from the site's getEncryption endpoint (see [DouyuParse]); no JS engine.
 */
class DouyuSource(private val context: Context, private val http: OkHttpClient) : VideoSource {
    override val id = SourceId.DOUYU
    override val displayName get() = I18n.s.douyu

    /** Device id Douyu ties the signature to; any 32 hex chars work, kept for the app's lifetime. */
    private val did: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    override fun feeds() = listOf(Feed(FEED_POPULAR, I18n.s.popular))

    override suspend fun load(feed: Feed): List<VideoItem> = loadPage(feed, null).items

    @Volatile private var cachedCategories: Triple<app.pitstop.video.core.AppLanguage, Long, List<Category>>? = null
    private val catLock = Mutex()

    override suspend fun categories(): List<Category> {
        val lang = I18n.language.value
        val now = System.currentTimeMillis()
        cachedCategories?.takeIf { it.first == lang && now - it.second < 60 * 60_000L }?.let { return it.third }
        return catLock.withLock {
            val againNow = System.currentTimeMillis()
            cachedCategories?.takeIf { it.first == lang && againNow - it.second < 60 * 60_000L }?.let { return@withLock it.third }
            DouyuParse.parseCategories(get("$MOBILE/api/cate/list", "$MOBILE/"), I18n.s::douyuAllOf).also {
                if (it.isNotEmpty()) cachedCategories = Triple(lang, againNow, it)
            }
        }
    }

    override val blocksCategories: Boolean get() = true

    /** A parent area's "all of" entry (1_<id>) blocks every category under it. */
    override suspend fun categoryBlock(category: Category): BlockedCategory {
        val all = runCatchingCancellable { categories() }.getOrDefault(emptyList())
        // Items carry the category's name only from some lists; names of the group cover them too.
        return groupBlock(id, category, all, isAll = category.key.startsWith("1_"))
    }

    /** The room's category, then its whole parent area. */
    override suspend fun blockableCategories(item: VideoItem): List<Category> {
        val own = item.category ?: return emptyList()
        val all = runCatchingCancellable { categories() }.getOrDefault(emptyList())
        val mine = all.firstOrNull { it.key == own.key } ?: own
        val parent = mine.group?.let { g -> all.firstOrNull { it.group == g && it.key.startsWith("1_") } }
        return listOfNotNull(mine, parent?.copy(title = mine.group ?: parent.title))
    }

    override suspend fun loadPage(feed: Feed, cursor: String?): FeedPage {
        val page = cursor?.toIntOrNull() ?: 1
        feed.categoryKey()?.let { key ->
            if (!DouyuParse.isCategoryKey(key)) return FeedPage(emptyList())
            val json = get(BASE + DouyuParse.directoryPath(key, page), "$BASE/")
            val rooms = DouyuParse.parseListPage(json)
            val next = DouyuParse.nextPage(page, rooms.size, DouyuParse.pageCount(json), MAX_PAGES)
            return FeedPage(rooms.map(::toItem), next?.toString())
        }
        val rooms = DouyuParse.parseListPage(get("$BASE/japi/weblist/apinc/allpage/6/$page", "$BASE/"))
        return FeedPage(rooms.map(::toItem), next = if (rooms.isEmpty() || page >= MAX_PAGES) null else (page + 1).toString())
    }

    override val supportsFollowing get() = true

    /** One room page request per streamer (Douyu has no batch lookup), a few at a time. */
    override suspend fun followedRooms(creators: List<Creator>): List<FollowedRoom> = coroutineScope {
        val gate = Semaphore(FOLLOW_PARALLEL)
        creators.map { c ->
            async {
                gate.withPermit {
                    val state = runCatching { DouyuParse.parseRoomState(get("$BASE/betard/${c.id}", "$BASE/${c.id}")) }.getOrNull()
                    if (state == null) FollowedRoom(c, null, live = false)
                    else FollowedRoom(c.copy(name = state.room.streamer.ifBlank { c.name }), toItem(state.room), state.live)
                }
            }
        }.awaitAll()
    }

    override suspend fun search(query: String): List<VideoItem> = searchPage(query, null).items

    /** Live rooms matching [query], [SEARCH_PAGE] per page (cursor = page number from 1). */
    override suspend fun searchPage(query: String, cursor: String?): FeedPage {
        val page = cursor?.toIntOrNull() ?: 1
        val url = "$BASE/japi/search/api/searchShow".toHttpUrl().newBuilder()
            .addQueryParameter("kw", query)
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pageSize", SEARCH_PAGE.toString())
            .build().toString()
        val json = get(url, "$BASE/search/", cookie = "dy_did=$did; acf_did=$did")
        val rooms = DouyuParse.parseSearch(json)
        val total = DouyuParse.searchTotal(json)
        val pages = if (total > 0) (total + SEARCH_PAGE - 1) / SEARCH_PAGE else 0
        return FeedPage(rooms.map(::toItem), DouyuParse.nextPage(page, rooms.size, pages, MAX_PAGES)?.toString())
    }

    override suspend fun resolve(item: VideoItem): PlayableStream {
        val rid = item.id
        // A line picked in the room's menu (Douyu's cdn code); "" lets Douyu choose.
        val cdn = StreamPolicy.liveLine.orEmpty()
        val first = try {
            play(rid, "-1", cdn)
        } catch (e: UserFacingException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A lost connection is not "unavailable": the player waits for the network and tries again.
            if (app.pitstop.video.core.isConnectionLoss(e)) throw e
            throw UserFacingException(I18n.s.liveUnavailable)
        }
        val (signed, ok) = first
        // A quality picked in the menu (its rate code), else the best that fits the quality setting.
        val picked = StreamPolicy.liveQuality?.toIntOrNull()?.let { r -> ok.rates.firstOrNull { it.rate == r } }
        val chosen = picked ?: DouyuParse.chooseRate(ok.rates, StreamPolicy.maxHeight, StreamPolicy.audioOnly)
        val final = if (chosen == null || chosen.rate == ok.rate) ok else {
            // Same signature is accepted again for another rate.
            runCatching { requestPlay(rid, signed, chosen.rate.toString(), cdn) }.getOrNull()
                ?.let { DouyuParse.parsePlay(it) as? DouyuParse.PlayResult.Ok } ?: ok
        }
        return PlayableStream(
            videoUri = final.url,
            headers = mapOf("User-Agent" to DESKTOP_UA, "Referer" to "$BASE/$rid"),
            kind = PlayableStream.Kind.PROGRESSIVE,
            live = true,
            audioOnly = StreamPolicy.audioOnly,
            liveOptions = DouyuParse.options(final),
        )
    }

    private suspend fun play(rid: String, rate: String, cdn: String): Pair<DouyuSignParams, DouyuParse.PlayResult.Ok> {
        val tt = (System.currentTimeMillis() / 1000).toString()
        val enc = get("$BASE/wgapi/livenc/liveweb/websec/getEncryption?did=$did", "$BASE/")
        val signed = DouyuParse.signParams(enc, rid, did, tt)
        return when (val r = DouyuParse.parsePlay(requestPlay(rid, signed, rate, cdn))) {
            is DouyuParse.PlayResult.Ok -> signed to r
            DouyuParse.PlayResult.Offline -> throw UserFacingException(I18n.s.streamOffline)
            is DouyuParse.PlayResult.Failed -> throw UserFacingException(I18n.s.liveUnavailable)
        }
    }

    private suspend fun requestPlay(rid: String, p: DouyuSignParams, rate: String, cdn: String): String {
        val body = FormBody.Builder()
            .add("enc_data", p.encData)
            .add("tt", p.tt)
            .add("did", p.did)
            .add("auth", p.auth)
            .add("cdn", cdn)
            .add("rate", rate)
            .add("hevc", "0") // H.264 only: plays on every head unit
            .add("fa", "0")
            .add("ive", "0")
            .add("iar", "0")
            .build()
        val req = Request.Builder().url("$BASE/lapi/live/getH5PlayV1/$rid").post(body)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "$BASE/$rid")
            .build()
        return http.getString(req)
    }

    private suspend fun get(url: String, referer: String, cookie: String? = null): String {
        val b = Request.Builder().url(url).header("User-Agent", DESKTOP_UA).header("Referer", referer)
        if (cookie != null) b.header("Cookie", cookie)
        return http.getString(b.build())
    }

    private fun toItem(r: DouyuRoom) = VideoItem(
        source = SourceId.DOUYU,
        id = r.rid,
        title = r.title.ifBlank { r.streamer },
        author = listOfNotNull(r.streamer.ifBlank { null }, r.viewers?.let { I18n.s.viewers(it) }).joinToString(" · ").ifBlank { null },
        thumbnailUrl = r.cover,
        durationSec = null,
        authorId = r.rid,
        category = r.category,
    )

    companion object {
        const val FEED_POPULAR = "popular"
        private const val BASE = "https://www.douyu.com"
        private const val MOBILE = "https://m.douyu.com"
        private const val SEARCH_PAGE = 20
        private const val FOLLOW_PARALLEL = 4
        /** The all-rooms list ends with an empty page well before this; a guard against endless loops. */
        private const val MAX_PAGES = 150
    }
}
