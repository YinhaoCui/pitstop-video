package app.pitstop.video.health

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.bilibili.BiliCookieJar
import app.pitstop.video.bilibili.BiliLiveSource
import app.pitstop.video.bilibili.BiliMusicSource
import app.pitstop.video.bilibili.BiliSource
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.CompositeCookieJar
import app.pitstop.video.core.ErrorLog
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.buildHttpClient
import app.pitstop.video.live.TwitchSource
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.netease.NeteaseCookieJar
import app.pitstop.video.netease.NeteaseSource
import app.pitstop.video.newpipe.BandcampSource
import app.pitstop.video.newpipe.PeerTubeSource
import app.pitstop.video.newpipe.SoundCloudSource
import app.pitstop.video.podcast.PodcastSource
import app.pitstop.video.radio.RadioSource
import app.pitstop.video.youtube.NewPipeDownloader
import app.pitstop.video.youtube.YouTubeAccount
import app.pitstop.video.youtube.YouTubeMusicSource
import app.pitstop.video.youtube.YouTubeSource
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe

/**
 * Asks every platform, over the real network and signed out, for its first feed, a search and one
 * playable link: the three things that stop working when a platform changes its API.
 *
 * Not part of the normal unit tests: `./gradlew testParkedDebugUnitTest -Ppitstop.health=true` runs only
 * this (see .github/workflows/platform-health.yml, daily). It never fails the build; it writes
 * build/health/report.md, and failures.txt when a platform that should answer from anywhere didn't.
 * Platforms that refuse visitors from outside mainland China are reported as warnings only.
 * Douyu is left out (its link signing runs in a WebView) and so are the on-device and Drive sources.
 */
class PlatformHealthTest {
    private data class Check(val platform: SourceId, val step: String, val error: String?)

    /** These often refuse a data-centre address abroad: a failure here says little about the app. */
    private val regional = setOf(SourceId.BILIBILI, SourceId.BILI_MUSIC, SourceId.BILI_LIVE, SourceId.NETEASE)

    @Test fun everyPlatformAnswers() {
        val context = MemoryContext()
        val biliCookies = BiliCookieJar(MemoryPrefs())
        val neteaseCookies = NeteaseCookieJar(MemoryPrefs())
        val http = buildHttpClient(CompositeCookieJar(listOf(biliCookies, neteaseCookies)))
        NewPipe.init(NewPipeDownloader(http))
        val youTube = YouTubeAccount(context, http)
        val biliApi = BiliApi(http, biliCookies, File("build/health/cache").apply { mkdirs() })
        val sources: List<VideoSource> = listOf(
            YouTubeSource(youTube), YouTubeMusicSource(youTube), PeerTubeSource(), SoundCloudSource(), BandcampSource(),
            PodcastSource(http), RadioSource(http), TwitchSource(http),
            BiliSource(biliApi, biliCookies), BiliMusicSource(biliApi, biliCookies), BiliLiveSource(http, biliCookies),
            NeteaseSource(NeteaseApi(http, neteaseCookies), neteaseCookies),
        )
        val checks = sources.flatMap { check(it) }
        val out = File("build/health").apply { mkdirs() }
        File(out, "report.md").writeText(report(checks))
        val broken = checks.filter { it.error != null && !warningOnly(it) }
        val failures = File(out, "failures.txt")
        if (broken.isEmpty()) failures.delete() else failures.writeText(broken.joinToString("\n") { "${it.platform} ${it.step}: ${it.error}" })
        println(report(checks))
    }

    /**
     * A failure that says little about the app: a regional platform, or YouTube asking a data-centre
     * address to sign in ("confirm you're not a bot"), which it doesn't ask of phones at home.
     */
    private fun warningOnly(c: Check): Boolean =
        c.platform in regional || c.error.orEmpty().let { "LOGIN_REQUIRED" in it || "Sign in to confirm" in it }

    private fun check(source: VideoSource): List<Check> {
        val out = ArrayList<Check>()
        // One slow answer or one odd item is not a broken platform: each step gets a second try.
        fun <T> step(name: String, block: suspend () -> T): T? {
            var failure: Throwable? = null
            repeat(2) {
                try {
                    return runBlocking { withTimeout(60_000) { block() } }.also { out += Check(source.id, name, null) }
                } catch (e: Throwable) {
                    failure = e
                }
            }
            out += Check(source.id, name, ErrorLog.clean("${failure?.javaClass?.simpleName}: ${failure?.message}"))
            return null
        }
        val feed = step("feed") {
            val first = source.feeds().firstOrNull() ?: error("no feeds")
            source.loadPage(first, null).items.ifEmpty { error("empty feed") }
        }
        if (source.supportsSearch) step("search") {
            listOf("music", "love", "live").firstNotNullOfOrNull { q -> source.search(q).takeIf { it.isNotEmpty() } } ?: error("no results")
        }
        if (feed != null) step("play") {
            // Any one of the first few items playing is enough (a single one may be paid or regional).
            var last: Throwable = IllegalStateException("nothing playable in the feed")
            for (item in playable(source, feed)) {
                try {
                    return@step source.resolve(item).videoUri.ifBlank { error("empty link") }
                } catch (e: Exception) {
                    last = e
                }
            }
            throw last
        }
        return out
    }

    /** Up to three items that play as they are: a folder (podcast show, album) is opened, a multi-part video split. */
    private suspend fun playable(source: VideoSource, items: List<VideoItem>): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        for (item in items.take(6)) {
            val inside = runCatching {
                when {
                    source.isFolder(item) -> source.browse(item).filterNot { source.isFolder(it) }
                    item.id.startsWith(COLLECTION_PREFIX) -> source.expand(item).orEmpty()
                    else -> listOf(item)
                }
            }.getOrDefault(emptyList())
            val first = inside.firstOrNull() ?: continue
            out += runCatching { source.expand(first) }.getOrNull()?.firstOrNull() ?: first
            if (out.size == 3) break
        }
        return out
    }

    private fun report(checks: List<Check>): String = buildString {
        appendLine("| Platform | Step | Result |")
        appendLine("|---|---|---|")
        checks.forEach { c ->
            val result = when {
                c.error == null -> "ok"
                warningOnly(c) -> "warning: ${c.error}"
                else -> "FAILED: ${c.error}"
            }
            appendLine("| ${c.platform} | ${c.step} | ${result.replace("|", "/")} |")
        }
    }

    /** Just enough of a Context for the sources: preference files in memory. */
    private class MemoryContext : ContextWrapper(null) {
        private val prefs = HashMap<String, SharedPreferences>()
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { MemoryPrefs() }
        override fun getApplicationContext(): Context = this
        override fun getCacheDir(): File = File("build/health/cache").apply { mkdirs() }
        override fun getFilesDir(): File = cacheDir
    }

    private class MemoryPrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = map[key] as MutableSet<String>? ?: defValues
        override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String) = key in map
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { map[key] = values }
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putFloat(key: String, value: Float) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }
}
