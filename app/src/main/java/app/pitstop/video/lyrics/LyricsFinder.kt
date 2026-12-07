package app.pitstop.video.lyrics

import app.pitstop.video.core.DESKTOP_UA
import app.pitstop.video.core.Lyrics
import app.pitstop.video.core.LyricsParser
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.getString
import app.pitstop.video.importer.TrackMatcher
import app.pitstop.video.importer.TrackMeta
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.netease.NeteaseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The song name and artist hidden in a video-site title: "【MV】周杰伦 - 稻香 官方高清", "周杰伦《稻香》",
 * "Ed Sheeran - Shape of You [Official Video]". Pure, unit-tested.
 */
object LyricsQuery {
    private val NOISE = Regex(
        """(官方|高清|完整版|正式版|无损|动态歌词|歌词版|字幕版|中字|超清|蓝光|Hi-?Res|\bMV\b|\bM/V\b|\bofficial\b|\bmusic video\b|\blyrics?\b|\bvideo\b|\baudio\b|\b4K\b|\bHD\b|\bHQ\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val VERSION = Regex("""remaster|live|version|ver\.|edit""", RegexOption.IGNORE_CASE)
    private val DASH = Regex("""\s*[-–—|｜]\s*""")

    fun guess(title: String, author: String?, durationSec: Long?): TrackMeta {
        val artists = mutableListOf<String>()
        author?.takeIf { it.isNotBlank() }?.let(artists::add)
        // 《song》 is the song name in Chinese titles; what's before it is usually the singer.
        book(title)?.let { (open, close) ->
            val before = clean(title.substring(0, open))
            if (before.isNotEmpty() && before.length <= 20) artists.add(0, before)
            return TrackMeta(title.substring(open + 1, close).trim(), artists.distinct(), durationSec = durationSec)
        }
        var name = clean(title)
        val parts = name.split(DASH).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2) {
            val norm = author?.let(TrackMatcher::normalize).orEmpty()
            // "artist - song" (the usual order) or "song - artist" when the second part is the uploader.
            val (singer, song) = when {
                norm.isNotEmpty() && TrackMatcher.normalize(parts.last()).let { it.isNotEmpty() && (norm.contains(it) || it.contains(norm)) } -> parts.last() to parts.first()
                else -> parts.first() to parts.drop(1).joinToString(" ")
            }
            name = song
            if (singer.length <= 30) artists.add(0, singer)
        }
        return TrackMeta(name.ifEmpty { TrackMatcher.cleanTitle(title) }, artists.distinct(), durationSec = durationSec)
    }

    /**
     * Where the first "《song》" is (what `《([^》]+)》` finds, without that regex's quadratic time
     * on a run of 《): the positions of 《 and 》.
     */
    private fun book(title: String): Pair<Int, Int>? {
        var open = title.indexOf('《')
        while (open >= 0) {
            val close = title.indexOf('》', open + 1)
            if (close < 0) return null
            if (close > open + 1) return open to close
            open = title.indexOf('《', open + 1)
        }
        return null
    }

    private fun clean(s: String) = TrackMatcher.replaceBracketed(TrackMatcher.cleanTitle(s), "【[", "】]")
        .let { TrackMatcher.replaceBracketed(it, "(（", ")）") { inside -> VERSION.containsMatchIn(inside) } }
        .replace(NOISE, " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', '–', '—', '|', '｜', '·')
}

/**
 * Timed lyrics for a song, for the KTV and scrolling lyric views. NetEase songs use their own lyrics;
 * other songs are looked up by title, artist and length on NetEase (best for Chinese songs) and
 * LRCLIB (lrclib.net, often word-timed, best for the rest). Untimed lyrics can't follow the song and are
 * skipped. Results (also "none") are kept for the session; a lookup that failed (network error)
 * isn't, so the next try asks again.
 */
class LyricsFinder(private val http: OkHttpClient, private val netease: NeteaseApi) {
    private val cache = object : LinkedHashMap<String, Lyrics?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics?>) = size > 40
    }

    /** Songs only: podcasts and radio have nothing to sing along to. */
    fun hasLyrics(item: VideoItem) = item.source.music && item.source != SourceId.PODCASTS && item.source != SourceId.RADIO

    suspend fun find(item: VideoItem): Lyrics? {
        if (!hasLyrics(item)) return null
        val key = "${item.source}:${item.id}:${item.part}"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        var failed = false
        val found = lookUp(item) { failed = true }?.takeIf { it.lines.any { l -> l.text.isNotBlank() } }
        if (found != null || !failed) synchronized(cache) { cache[key] = found }
        return found
    }

    /** Tries each place in turn; one that fails ([onError]) doesn't stop the others. */
    private suspend fun lookUp(item: VideoItem, onError: () -> Unit): Lyrics? {
        suspend fun attempt(find: suspend () -> Lyrics?): Lyrics? = try {
            find()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onError(); null
        }
        if (item.source == SourceId.NETEASE) item.id.toLongOrNull()?.let { attempt { neteaseLyrics(it) } }?.let { return it }
        val track = LyricsQuery.guess(item.title, item.author, item.durationSec)
        val chinese = (item.title + " " + item.author.orEmpty()).any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        val order: List<suspend (TrackMeta) -> Lyrics?> = if (chinese) listOf(::fromNetease, ::fromLrclib) else listOf(::fromLrclib, ::fromNetease)
        for (find in order) attempt { find(track) }?.let { return it }
        return null
    }

    private suspend fun fromNetease(track: TrackMeta): Lyrics? {
        val results = netease.search(TrackMatcher.query(track)).take(10)
        val best = results.map { TrackMatcher.Scored(it, TrackMatcher.score(track, it)) }.maxByOrNull { it.score }
            ?.takeIf { it.score >= TrackMatcher.MIN_SCORE } ?: return null
        return best.item.id.toLongOrNull()?.let { neteaseLyrics(it) }
    }

    /**
     * NetEase's plain lyric endpoint: line-timed LRC plus a translation for foreign songs. An error
     * answer (HTTP 200 with a "code" other than 200: risk control, rate limit) throws, so it isn't
     * taken for "no lyrics".
     */
    private suspend fun neteaseLyrics(id: Long): Lyrics? {
        val url = "https://music.163.com/api/song/lyric/v1".toHttpUrl().newBuilder()
            .addQueryParameter("id", id.toString())
            .addQueryParameter("lv", "0").addQueryParameter("tv", "0").addQueryParameter("kv", "0")
            .build()
        val json = JSONObject(http.getString(Request.Builder().url(url).header("User-Agent", DESKTOP_UA).header("Referer", "https://music.163.com/").build()))
        val code = json.optInt("code", 200)
        if (code != 200) throw NeteaseException(code, json.optString("message", json.optString("msg")))
        val lrc = json.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val lines = LyricsParser.lrc(lrc)
        if (lines.count { it.text.isNotBlank() } < 2) return null
        val tr = LyricsParser.lrc(json.optJSONObject("tlyric")?.optString("lyric").orEmpty())
        return Lyrics(LyricsParser.withTranslation(lines, tr))
    }

    private suspend fun fromLrclib(track: TrackMeta): Lyrics? {
        val artist = track.artists.firstOrNull().orEmpty()
        // The exact lookup first (needs the length), then a search scored like a playlist import.
        // If the exact one failed (not a 404) and the search finds nothing, that's still a failure.
        var exactError: Exception? = null
        if (artist.isNotEmpty() && track.durationSec != null) {
            val exact = try {
                lrclib("get", "track_name" to track.title, "artist_name" to artist, "duration" to track.durationSec.toString())
                    ?.let(::JSONObject)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exactError = e; null
            }
            exact?.let(::lrclibLyrics)?.let { return it }
        }
        return fromLrclibSearch(track) ?: exactError?.let { throw it }
    }

    private suspend fun fromLrclibSearch(track: TrackMeta): Lyrics? {
        val found = JSONArray(lrclib("search", "q" to TrackMatcher.query(track)) ?: return null)
        val candidates = (0 until found.length()).map { found.getJSONObject(it) }.filter { !it.optString("syncedLyrics").isNullOrBlank() || it.optBoolean("hasWordSync") }
        val best = candidates.maxByOrNull { o ->
            TrackMatcher.score(track, VideoItem(SourceId.LOCAL_MUSIC, o.optString("id"), o.optString("trackName"), author = o.optString("artistName"), durationSec = o.optDouble("duration").toLong()))
        } ?: return null
        val score = TrackMatcher.score(track, VideoItem(SourceId.LOCAL_MUSIC, "", best.optString("trackName"), author = best.optString("artistName"), durationSec = best.optDouble("duration").toLong()))
        return if (score >= TrackMatcher.MIN_SCORE) lrclibLyrics(best) else null
    }

    private fun lrclibLyrics(o: JSONObject): Lyrics? {
        if (o.optBoolean("instrumental")) return null
        if (o.optBoolean("hasWordSync")) {
            o.optString("lyricsfile").takeIf { it.isNotBlank() && it != "null" }?.let { LyricsParser.lyricsFile(it) }
                ?.takeIf { it.size >= 2 }?.let { return Lyrics(it) }
        }
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" } ?: return null
        return LyricsParser.lrc(synced).takeIf { it.size >= 2 }?.let { Lyrics(it) }
    }

    /** An LRCLIB answer; null for 404 (LRCLIB's "no such track"). Other failures throw. */
    private suspend fun lrclib(path: String, vararg params: Pair<String, String>): String? = withContext(Dispatchers.IO) {
        val url = "https://lrclib.net/api/$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        // LRCLIB asks clients to name themselves.
        http.newCall(Request.Builder().url(url).header("User-Agent", "PitstopVideo").build()).execute().use { resp ->
            when {
                resp.code == 404 -> null
                !resp.isSuccessful -> throw IOException("HTTP ${resp.code} for ${url.encodedPath}")
                else -> resp.body?.string() ?: throw IOException("Empty body")
            }
        }
    }
}
