package app.pitstop.video.importer

import app.pitstop.video.core.BlockCodec
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.BlockRules
import app.pitstop.video.core.KeywordFilter
import app.pitstop.video.core.Creator
import app.pitstop.video.core.CreatorCodec
import app.pitstop.video.core.HistoryCodec
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.PlaylistOps
import app.pitstop.video.core.VideoItem
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a Pitstop file holds. Playlists are always there (possibly empty); every other section is
 * null when the file doesn't carry it. [settings] is the object of Settings.exportJson.
 */
data class Backup(
    val playlists: List<Playlist> = emptyList(),
    val settings: JSONObject? = null,
    val follows: List<Creator>? = null,
    val blocklist: BlockRules? = null,
    val later: LaterItems? = null,
    val history: List<HistoryEntry>? = null,
) {
    /** True when the file has more than playlists (a full backup). */
    val hasExtras: Boolean get() = settings != null || follows != null || blocklist != null || later != null || history != null
}

/** The sections of a backup, for choosing what goes into a file. */
enum class BackupSection { PLAYLISTS, SETTINGS, FOLLOWS, BLOCKLIST, LATER, HISTORY }

/**
 * The Pitstop file, version 2: `{"format":"pitstop-playlists","version":2,"playlists":[...],
 * "settings":{...},"follows":[...],"blocklist":{...},"later":{"watch":[...],"listen":[...]},"history":[...]}`.
 * Version 1 files have only playlists. Sections and keys this build doesn't know are ignored, also in
 * files of a newer version. Sign-ins (cookies, tokens) are never part of it. Pure, unit-tested.
 */
object BackupFile {
    fun encode(b: Backup): String {
        val o = JSONObject().put("format", PlaylistFiles.FORMAT).put("version", PlaylistFiles.VERSION)
            .put("playlists", JSONArray(PlaylistOps.toJson(b.playlists)))
        b.settings?.let { o.put("settings", it) }
        b.follows?.let { o.put("follows", JSONArray(CreatorCodec.encode(it))) }
        b.blocklist?.let { o.put("blocklist", JSONObject(BlockCodec.encode(it))) }
        b.later?.let { l -> o.put("later", JSONObject().put("watch", items(l.watch)).put("listen", items(l.listen))) }
        b.history?.let { o.put("history", HistoryCodec.encodeArray(it)) }
        return o.toString(2)
    }

    /** The backup in [text], or null when it isn't a Pitstop file. A broken section is left out. */
    fun decode(text: String): Backup? = runCatching {
        val o = JSONObject(text.trim())
        if (o.optString("format") != PlaylistFiles.FORMAT) return null
        Backup(
            playlists = PlaylistOps.fromJson(o.getJSONArray("playlists").toString()),
            settings = o.optJSONObject("settings"),
            follows = section { o.optJSONArray("follows")?.let { CreatorCodec.decode(it.toString()) } },
            blocklist = section { o.optJSONObject("blocklist")?.let { BlockCodec.decode(it.toString()) } },
            later = section {
                o.optJSONObject("later")?.let { l -> LaterItems(watch = items(l.optJSONArray("watch")), listen = items(l.optJSONArray("listen"))) }
            },
            history = section { o.optJSONArray("history")?.let(HistoryCodec::decodeArray) },
        )
    }.getOrNull()

    /**
     * [text] says it is a Pitstop file. When [decode] still gives null for it, the file is damaged:
     * it must not be read as a pasted track list.
     */
    fun claimsFormat(text: String): Boolean =
        Regex("\"format\"\\s*:\\s*\"" + Regex.escape(PlaylistFiles.FORMAT) + "\"").containsMatchIn(text)

    private fun <T> section(read: () -> T?): T? = runCatching(read).getOrNull()

    private fun items(list: List<VideoItem>) = JSONArray().apply { list.forEach { put(PlaylistOps.itemToJson(it)) } }

    private fun items(a: JSONArray?) =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { runCatching { PlaylistOps.itemFromJson(it) }.getOrNull() } }
}

/** How a section of a file is restored: added to what is here, or put in place of it. */
enum class RestoreMode { MERGE, REPLACE }

/** The merge rules for restoring a backup (pure, unit-tested). */
object BackupMerge {
    /**
     * Merge: the file's playlists are added as new playlists with new ids (as importing always did),
     * except one that is already here with the same name and items (the same file restored twice).
     * Replace: only the file's.
     */
    fun playlists(
        have: List<Playlist>, file: List<Playlist>, mode: RestoreMode, newId: () -> String = { UUID.randomUUID().toString() },
    ): List<Playlist> = if (mode == RestoreMode.REPLACE) file.distinctBy { it.id } else {
        have + file.filter { f -> have.none { it.name == f.name && it.items == f.items } }.map { it.copy(id = newId()) }
    }

    /** Union without duplicates (same platform and id). */
    fun follows(have: List<Creator>, file: List<Creator>, mode: RestoreMode): List<Creator> =
        (if (mode == RestoreMode.REPLACE) file else have + file).distinctBy { it.source to it.id }

    /** Union of creators, videos, categories and words without duplicates. */
    fun blocklist(have: BlockRules, file: BlockRules, mode: RestoreMode): BlockRules {
        val base = if (mode == RestoreMode.REPLACE) BlockRules() else have
        val all = BlockRules(base.creators + file.creators, base.videos + file.videos, base.categories + file.categories, base.keywords + file.keywords)
        return BlockRules(
            creators = all.creators.fold(emptyList()) { acc, c -> if (acc.any { BlockMatcher.same(it, c) }) acc else acc + c },
            videos = all.videos.fold(emptyList()) { acc, v -> if (acc.any { BlockMatcher.same(it, v) }) acc else acc + v },
            categories = all.categories.fold(emptyList()) { acc, c -> if (acc.any { BlockMatcher.same(it, c) }) acc else acc + c },
            keywords = all.keywords.fold(emptyList()) { acc, w -> if (acc.any { KeywordFilter.same(it, w) }) acc else acc + w },
        )
    }

    /** Each list: union without duplicates, what is here first. */
    fun later(have: LaterItems, file: LaterItems, mode: RestoreMode): LaterItems {
        val base = if (mode == RestoreMode.REPLACE) LaterItems() else have
        return LaterItems(watch = LaterLists.add(base.watch, file.watch), listen = LaterLists.add(base.listen, file.listen))
    }

    /** Union; the newest entry of each item wins; at most [HistoryRules.MAX]. */
    fun history(have: List<HistoryEntry>, file: List<HistoryEntry>, mode: RestoreMode): List<HistoryEntry> =
        if (mode == RestoreMode.REPLACE) HistoryRules.tidy(file) else HistoryRules.merge(have, file)
}
