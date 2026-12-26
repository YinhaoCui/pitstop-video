package app.pitstop.video.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One failure: when, on which platform (or part of the app), doing what, and the error. */
data class ErrorEntry(val atMs: Long, val where: String, val action: String, val message: String)

/**
 * What went wrong, kept on this device only (Settings → Updates & about → Error log) so a report can say
 * why something didn't play. It holds the time, the platform, the action and the error text, never what
 * was played or searched: [clean] drops link parameters, and callers pass no titles or queries.
 */
object ErrorLog {
    const val MAX_ENTRIES = 200
    private const val MAX_MESSAGE = 240

    private var file: File? = null
    private val _entries = MutableStateFlow<List<ErrorEntry>>(emptyList())
    /** Newest first. */
    val entries: StateFlow<List<ErrorEntry>> = _entries.asStateFlow()

    fun init(file: File) {
        this.file = file
        _entries.value = runCatching { parse(file.readText()) }.getOrDefault(emptyList())
    }

    /** Records [error] for [action] on [where]; a cancelled job is not a failure. */
    fun record(where: String, action: String, error: Throwable) {
        if (error is CancellationException) return
        // A JSON error quotes the answer it couldn't read, which may hold titles: its kind is enough.
        val message = error.message?.takeIf { it.isNotBlank() && error !is org.json.JSONException }
        record(where, action, message?.let { "${error.javaClass.simpleName}: $it" } ?: error.javaClass.simpleName)
    }

    @Synchronized
    fun record(where: String, action: String, message: String) {
        val entry = ErrorEntry(System.currentTimeMillis(), where, action, clean(message))
        val last = _entries.value.firstOrNull()
        // The same failure again right away (a retry loop) is one line.
        if (last != null && last.copy(atMs = entry.atMs) == entry && entry.atMs - last.atMs < 60_000) return
        _entries.value = add(_entries.value, entry)
        save()
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        save()
    }

    private fun save() {
        val f = file ?: return
        val text = toJson(_entries.value)
        runCatching { atomicWriteText(f, text) }
    }

    fun add(list: List<ErrorEntry>, entry: ErrorEntry): List<ErrorEntry> = (listOf(entry) + list).take(MAX_ENTRIES)

    private val linkQuery = Regex("""\?[^\s"'<>)\]]*""")
    private val longToken = Regex("""[A-Za-z0-9_\-%.]{48,}""")
    private val link = Regex("""\b(https?://[^/\s"'<>)\]]+)/[^\s"'<>)\]]*""")
    private val contentUri = Regex("""\b(content|file)://[^\s"'<>)\]]*""")
    private val filePath = Regex("""(?<![:/\w.…])/(?:[^/\n:]+/)+[^\n:]*""")
    private val whitespace = Regex("""\s+""")

    /**
     * One line. Links keep only their server (paths and parameters carry titles, search words, sign-in
     * tokens and signatures); file paths and long tokens go too (a download's file is named after its title).
     */
    fun clean(message: String): String = message
        .replace(link, "$1/…")
        .replace(linkQuery, "?…")
        .replace(contentUri, "$1://…")
        .replace(filePath, "(file)")
        .replace(longToken, "…")
        .replace(whitespace, " ")
        .trim()
        .take(MAX_MESSAGE)

    fun toJson(list: List<ErrorEntry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("at", it.atMs).put("where", it.where).put("action", it.action).put("message", it.message)) }
    }.toString()

    fun parse(text: String): List<ErrorEntry> {
        val arr = JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                ErrorEntry(o.getLong("at"), o.optString("where"), o.optString("action"), o.optString("message"))
            }.getOrNull()
        }.take(MAX_ENTRIES)
    }

    private fun timeFormat() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun formatTime(atMs: Long): String = timeFormat().format(Date(atMs))

    /** The log as text to share: a header line ([about]: app version, device), then one line per failure. */
    fun asText(list: List<ErrorEntry>, about: String): String = buildString {
        appendLine(about)
        val fmt = timeFormat()
        list.forEach { appendLine("${fmt.format(Date(it.atMs))}  ${it.where}  ${it.action}  ${it.message}") }
    }
}

/**
 * [source] with its failures written to [ErrorLog]: every request the app makes of a platform goes
 * through here, so a platform that changed its API shows up in the log whichever screen asked.
 */
class LoggedSource(private val source: VideoSource) : VideoSource by source {
    private val where get() = source.id.name

    private inline fun <T> logged(action: String, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        // Asking the user to sign in or grant a permission is not a fault.
        if (e !is UserFacingException) ErrorLog.record(where, action, e)
        throw e
    }

    override suspend fun load(feed: Feed) = logged("feed") { source.load(feed) }
    override suspend fun loadPage(feed: Feed, cursor: String?) = logged("feed") { source.loadPage(feed, cursor) }
    override suspend fun search(query: String) = logged("search") { source.search(query) }
    override suspend fun searchPage(query: String, cursor: String?) = logged("search") { source.searchPage(query, cursor) }
    override suspend fun searchPage(query: String, cursor: String?, picked: Picked) = logged("search") { source.searchPage(query, cursor, picked) }
    override suspend fun categories() = logged("categories") { source.categories() }
    override suspend fun resolve(item: VideoItem) = logged("play") { source.resolve(item) }
    override suspend fun expand(item: VideoItem) = logged("open") { source.expand(item) }
    override suspend fun browse(item: VideoItem) = logged("open") { source.browse(item) }
    override suspend fun creatorVideos(authorId: String) = logged("creator") { source.creatorVideos(authorId) }
    override suspend fun creatorPage(authorId: String, cursor: String?) = logged("creator") { source.creatorPage(authorId, cursor) }
    override suspend fun creatorPage(authorId: String, cursor: String?, picked: Picked) = logged("creator") { source.creatorPage(authorId, cursor, picked) }
    override suspend fun followedRooms(creators: List<Creator>) = logged("following") { source.followedRooms(creators) }
    override suspend fun accountFollowing() = logged("following") { source.accountFollowing() }
    override suspend fun related(item: VideoItem) = logged("related") { source.related(item) }
    override suspend fun comments(item: VideoItem, cursor: String?) = logged("comments") { source.comments(item, cursor) }
    override suspend fun commentReplies(item: VideoItem, cursor: String) = logged("comments") { source.commentReplies(item, cursor) }
}
