package app.pitstop.video.core

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Creators the user never wants to see again (拉黑): their videos, songs and rooms are left out of
 * feeds, searches, creator lists and recommendation queues. The user's own playlists, Watch later
 * and folders keep what was put there by hand. Persisted as JSON in app storage ([init]); shared by
 * the phone, the car screens and the desktop.
 */
object Blocklist {
    private var file: File? = null
    private val _creators = MutableStateFlow<List<Creator>>(emptyList())
    val creators: StateFlow<List<Creator>> = _creators.asStateFlow()
    @Volatile private var matcher = BlockMatcher(emptyList())

    fun init(file: File) {
        this.file = file
        set(runCatching { CreatorCodec.decode(file.readText()) }.getOrDefault(emptyList()), save = false)
    }

    fun isBlocked(c: Creator) = _creators.value.any { BlockMatcher.same(it, c) }

    fun block(c: Creator) { if (!isBlocked(c)) set(_creators.value + c) }

    fun unblock(c: Creator) = set(_creators.value.filterNot { BlockMatcher.same(it, c) })

    /** True when [item]'s creator ([target], see [blockTarget]) or its author name is blocked. */
    fun blocks(item: VideoItem, target: Creator?): Boolean = matcher.blocks(item, target)

    private fun set(list: List<Creator>, save: Boolean = true) {
        matcher = BlockMatcher(list)
        _creators.value = list
        if (save) runCatching { file?.writeText(CreatorCodec.encode(list)) }
    }
}

/** Who blocking [item] blocks: its creator, or (without one) its author's name. Null for own files. */
fun VideoSource.blockTarget(item: VideoItem): Creator? {
    if (item.source in OWN_FILES) return null
    followTarget(item)?.let { return it }
    val name = item.author?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return Creator(item.source, "", name)
}

/** True when [item] comes from a blocked creator. */
fun VideoSource.isBlocked(item: VideoItem): Boolean = Blocklist.blocks(item, followTarget(item))

/** [items] without those from blocked creators. */
fun VideoSource.withoutBlocked(items: List<VideoItem>): List<VideoItem> =
    if (Blocklist.creators.value.isEmpty()) items else items.filterNot(::isBlocked)

/** Local files and the user's own Drive: nothing to block there. */
private val OWN_FILES = setOf(SourceId.LOCAL, SourceId.LOCAL_MUSIC, SourceId.GDRIVE)

/**
 * The matching rule (pure; unit-tested). A blocked creator with an id matches items whose creator has
 * that id on the same platform; its name also matches items that carry no creator id (some lists
 * give only a name). The music and video sides of one platform (Bilibili, YouTube) share creators.
 */
class BlockMatcher(blocked: List<Creator>) {
    private val ids = blocked.filter { it.id.isNotEmpty() }.mapTo(HashSet()) { platform(it.source) to it.id }
    private val names = blocked.mapTo(HashSet()) { platform(it.source) to norm(it.name) }
    /** Creators blocked when only their name was known. */
    private val nameOnly = blocked.filter { it.id.isEmpty() }.mapTo(HashSet()) { platform(it.source) to norm(it.name) }

    fun blocks(item: VideoItem, target: Creator?): Boolean {
        if (names.isEmpty()) return false
        val hasId = target != null && target.id.isNotEmpty()
        if (hasId && (platform(target!!.source) to target.id) in ids) return true
        val name = item.author?.let(::norm)?.takeIf { it.isNotEmpty() } ?: return false
        val key = platform(item.source) to name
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
    }
}
