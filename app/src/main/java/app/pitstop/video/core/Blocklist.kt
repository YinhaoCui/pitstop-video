package app.pitstop.video.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** One video the user never wants to see again (拉黑这个视频). */
data class BlockedVideo(val source: SourceId, val id: String, val title: String)

/**
 * A blocked category (拉黑分类): a Bilibili zone, a live area, a Twitch game ...
 * [keys] and [names] are what items of it carry ([VideoItem.category]): a zone also lists its sub-zones,
 * a live platform's "all of" entry every area under it. Names catch items that only know the name.
 */
data class BlockedCategory(
    val source: SourceId,
    val key: String,
    val title: String,
    val keys: Set<String> = setOf(key),
    val names: Set<String> = setOf(title),
) {
    companion object {
        fun of(source: SourceId, c: Category) = BlockedCategory(source, c.key, c.title)
    }
}

/** Everything blocked: creators, single videos, categories. */
data class BlockRules(
    val creators: List<Creator> = emptyList(),
    val videos: List<BlockedVideo> = emptyList(),
    val categories: List<BlockedCategory> = emptyList(),
) {
    val isEmpty: Boolean get() = creators.isEmpty() && videos.isEmpty() && categories.isEmpty()
}

/**
 * What the user never wants to see again (拉黑): creators, single videos and whole categories. Their
 * items are left out of feeds, searches, creator lists and recommendation queues. The user's own
 * playlists, favourites, Watch later and folders keep what was put there by hand. Persisted as JSON in
 * app storage ([init]); shared by the phone, the car screens and the desktop.
 */
object Blocklist {
    @Volatile private var file: File? = null
    private val _rules = MutableStateFlow(BlockRules())
    val rules: StateFlow<BlockRules> = _rules.asStateFlow()
    @Volatile private var matcher = BlockMatcher(BlockRules())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private var pendingWrite: Job? = null

    /** Blocked creators only (follow buttons, creator pages). */
    val creators: StateFlow<List<Creator>> get() = creatorFlow
    private val creatorFlow = MutableStateFlow<List<Creator>>(emptyList())

    @Synchronized
    fun init(file: File) {
        this.file = file
        pendingWrite?.cancel()
        pendingWrite = null
        set(readJsonOrBackup(file, "blocklist", { BlockRules() }, BlockCodec::decode), save = false)
    }

    fun isBlocked(c: Creator) = _rules.value.creators.any { BlockMatcher.same(it, c) }
    fun isBlocked(v: BlockedVideo) = _rules.value.videos.any { BlockMatcher.same(it, v) }
    fun isBlocked(c: BlockedCategory) = _rules.value.categories.any { BlockMatcher.same(it, c) }

    fun block(c: Creator) = update { r -> if (r.creators.any { BlockMatcher.same(it, c) }) r else r.copy(creators = r.creators + c) }
    fun unblock(c: Creator) = update { r -> r.copy(creators = r.creators.filterNot { BlockMatcher.same(it, c) }) }

    fun block(v: BlockedVideo) = update { r -> if (r.videos.any { BlockMatcher.same(it, v) }) r else r.copy(videos = r.videos + v) }
    fun unblock(v: BlockedVideo) = update { r -> r.copy(videos = r.videos.filterNot { BlockMatcher.same(it, v) }) }

    fun block(c: BlockedCategory) = update { r -> if (r.categories.any { BlockMatcher.same(it, c) }) r else r.copy(categories = r.categories + c) }
    fun unblock(c: BlockedCategory) = update { r -> r.copy(categories = r.categories.filterNot { BlockMatcher.same(it, c) }) }

    /** Everything blocked replaced by [rules] (restoring a backup). */
    fun replaceAll(rules: BlockRules) = update { rules }

    /** True when [item] is blocked itself, by its creator ([target], see [blockTarget]) or by its category. */
    fun blocks(item: VideoItem, target: Creator?): Boolean = matcher.blocks(item, target)

    @Synchronized
    private fun update(change: (BlockRules) -> BlockRules) {
        val before = _rules.value
        val next = change(before)
        if (next === before || next == before) return
        set(next, save = true)
    }

    private fun set(rules: BlockRules, save: Boolean = true) {
        matcher = BlockMatcher(rules)
        _rules.value = rules
        creatorFlow.value = rules.creators
        if (save) scheduleWrite()
    }

    private fun scheduleWrite() {
        val target = file ?: return
        if (pendingWrite?.isActive == true) return
        pendingWrite = scope.launch {
            delay(200L)
            synchronized(this@Blocklist) { pendingWrite = null }
            writeLock.withLock {
                val snapshot = _rules.value
                runCatching { atomicWriteText(target, BlockCodec.encode(snapshot)) }
                    .onFailure { ErrorLog.record("blocklist", "save", it.javaClass.simpleName) }
            }
        }
    }
}

/** Who blocking [item] blocks: its creator, or (without one) its author's name. Null for own files. */
fun VideoSource.blockTarget(item: VideoItem): Creator? {
    if (item.source in OWN_FILES) return null
    followTarget(item)?.let { return it }
    val name = item.author?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return Creator(item.source, "", name)
}

/** [item] as a blocked video; null for the user's own files. */
fun blockedVideo(item: VideoItem): BlockedVideo? =
    if (item.source in OWN_FILES) null else BlockedVideo(item.source, item.id, item.title)

/** True when [item] is blocked (itself, its creator or its category). */
fun VideoSource.isBlocked(item: VideoItem): Boolean = Blocklist.blocks(item, followTarget(item))

/** [items] without blocked ones. */
fun VideoSource.withoutBlocked(items: List<VideoItem>): List<VideoItem> =
    if (Blocklist.rules.value.isEmpty) items else items.filterNot(::isBlocked)

/** Local files and the user's own Drive: nothing to block there. */
private val OWN_FILES = setOf(SourceId.LOCAL, SourceId.LOCAL_MUSIC, SourceId.GDRIVE)

/**
 * A blocked category built from a platform's category list: a group's "all of it" entry ([isAll])
 * covers every category in that group, so all their keys and names go in.
 */
fun groupBlock(source: SourceId, c: Category, all: List<Category>, isAll: Boolean): BlockedCategory {
    if (!isAll || c.group == null) return BlockedCategory.of(source, c)
    val members = all.filter { it.group == c.group }
    return BlockedCategory(
        source, c.key, c.group,
        keys = members.mapTo(HashSet()) { it.key } + c.key,
        names = members.mapTo(HashSet()) { it.title } + c.group,
    )
}

/**
 * The matching rule (pure; unit-tested).
 * - Creators: a blocked creator with an id matches items whose creator has that id on the same platform;
 *   its name also matches items that carry no creator id (some lists give only a name).
 * - Videos: same platform and id.
 * - Categories: the item's category key, name or group name is one of the blocked category's.
 * The music and video sides of one platform (Bilibili, YouTube) share all three.
 */
class BlockMatcher(rules: BlockRules) {
    /** Creators only (older callers and tests). */
    constructor(blocked: List<Creator>) : this(BlockRules(creators = blocked))

    private val empty = rules.isEmpty
    private val ids = rules.creators.filter { it.id.isNotEmpty() }.mapTo(HashSet()) { platform(it.source) to it.id }
    private val names = rules.creators.mapTo(HashSet()) { platform(it.source) to norm(it.name) }
    /** Creators blocked when only their name was known. */
    private val nameOnly = rules.creators.filter { it.id.isEmpty() }.mapTo(HashSet()) { platform(it.source) to norm(it.name) }
    private val videos = rules.videos.mapTo(HashSet()) { platform(it.source) to it.id }
    private val catKeys = rules.categories.flatMapTo(HashSet()) { c -> c.keys.map { platform(c.source) to it } }
    private val catNames = rules.categories.flatMapTo(HashSet()) { c -> c.names.map { platform(c.source) to norm(it) } }

    fun blocks(item: VideoItem, target: Creator?): Boolean {
        if (empty) return false
        val p = platform(item.source)
        if ((p to item.id) in videos) return true
        item.category?.let { c ->
            if ((p to c.key) in catKeys) return true
            if (c.title.isNotBlank() && (p to norm(c.title)) in catNames) return true
            if (!c.group.isNullOrBlank() && (p to norm(c.group)) in catNames) return true
        }
        if (names.isEmpty()) return false
        val hasId = target != null && target.id.isNotEmpty()
        if (hasId && (platform(target!!.source) to target.id) in ids) return true
        val name = item.author?.let(::norm)?.takeIf { it.isNotEmpty() } ?: return false
        val key = p to name
        // An item with its own creator id is someone else when the ids differ, even with the same name;
        // only a creator blocked by name alone matches it then.
        return if (hasId) key in nameOnly else key in names
    }

    companion object {
        fun platform(s: SourceId): SourceId = when (s) {
            SourceId.BILI_MUSIC -> SourceId.BILIBILI
            SourceId.YT_MUSIC -> SourceId.YOUTUBE
            else -> s
        }

        private fun norm(name: String) = name.trim().removeSuffix(" - Topic").lowercase()

        fun same(a: Creator, b: Creator) = platform(a.source) == platform(b.source) &&
            if (a.id.isNotEmpty() || b.id.isNotEmpty()) a.id == b.id else norm(a.name) == norm(b.name)

        fun same(a: BlockedVideo, b: BlockedVideo) = platform(a.source) == platform(b.source) && a.id == b.id

        fun same(a: BlockedCategory, b: BlockedCategory) = platform(a.source) == platform(b.source) && a.key == b.key
    }
}

/**
 * blocked.json: `{"creators":[...],"videos":[...],"categories":[...]}`. Files from before videos and
 * categories could be blocked are a bare creator array, read as creators.
 */
object BlockCodec {
    fun encode(r: BlockRules): String = JSONObject()
        .put("creators", CreatorCodec.encodeArray(r.creators))
        .put("videos", JSONArray(r.videos.map { JSONObject().put("source", it.source.name).put("id", it.id).put("title", it.title) }))
        .put("categories", JSONArray(r.categories.map {
            JSONObject().put("source", it.source.name).put("key", it.key).put("title", it.title)
                .put("keys", JSONArray(it.keys.toList())).put("names", JSONArray(it.names.toList()))
        }))
        .toString()

    fun decode(text: String): BlockRules {
        val t = text.trim()
        if (t.startsWith("[")) return BlockRules(creators = CreatorCodec.decode(t))
        val o = JSONObject(t)
        fun source(j: JSONObject) = runCatching { SourceId.valueOf(j.getString("source")) }.getOrNull()
        fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).ifEmpty { null } }
        fun objects(name: String) = o.optJSONArray(name).let { a -> if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        return BlockRules(
            creators = o.optJSONArray("creators")?.let(CreatorCodec::decodeArray).orEmpty(),
            videos = objects("videos").mapNotNull { j ->
                BlockedVideo(source(j) ?: return@mapNotNull null, j.optString("id").ifEmpty { return@mapNotNull null }, j.optString("title"))
            },
            categories = objects("categories").mapNotNull { j ->
                val key = j.optString("key").ifEmpty { return@mapNotNull null }
                val title = j.optString("title")
                BlockedCategory(
                    source(j) ?: return@mapNotNull null, key, title,
                    keys = (strings(j.optJSONArray("keys")) + key).toSet(),
                    names = (strings(j.optJSONArray("names")) + title).filter { it.isNotBlank() }.toSet(),
                )
            },
        )
    }
}
