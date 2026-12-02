package app.pitstop.video

import android.content.SharedPreferences
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.lyrics.LyricsFinder
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.netease.NeteaseCookieJar
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class LyricsFinderTest {
    /** Lets every request through [answer]; counts them. */
    private class FakeWeb(val answer: (Request) -> String?) {
        var calls = 0
        val http: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val req = chain.request()
            val body = answer(req) ?: throw IOException("offline")
            val code = if (body == "404") 404 else 200
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(body.toResponseBody()).build()
        }.build()
        fun finder() = LyricsFinder(http, NeteaseApi(http, NeteaseCookieJar(MemoryPrefs())))
    }

    private val song = VideoItem(SourceId.YT_MUSIC, "abc", "Shape of You", author = "Ed Sheeran", durationSec = 233)

    @Test fun aFailedLookupIsNotRememberedAsNoLyrics() = runBlocking {
        val web = FakeWeb { null }
        val finder = web.finder()
        assertNull(finder.find(song))
        val first = web.calls
        assertNull(finder.find(song))
        assertEquals("asked again", first * 2, web.calls)
    }

    @Test fun noLyricsFoundIsRemembered() = runBlocking {
        val web = FakeWeb { req ->
            when {
                req.url.encodedPath.endsWith("/api/get") -> "404"
                req.url.encodedPath.endsWith("/api/search") -> "[]"
                else -> """{"code":200,"result":{"songs":[],"songCount":0}}"""
            }
        }
        val finder = web.finder()
        assertNull(finder.find(song))
        val first = web.calls
        assertNull(finder.find(song))
        assertEquals(first, web.calls)
    }

    @Test fun aNeteaseSongFallsBackWhenItsOwnLyricsFail() = runBlocking {
        val web = FakeWeb { req ->
            when {
                req.url.host == "lrclib.net" && req.url.encodedPath.endsWith("/api/get") ->
                    """{"syncedLyrics":"[00:01.00]one\n[00:02.00]two"}"""
                else -> null
            }
        }
        val lyrics = web.finder().find(song.copy(source = SourceId.NETEASE, id = "123"))
        assertNotNull(lyrics)
        assertEquals(listOf("one", "two"), lyrics!!.lines.map { it.text })
    }

    /** Answers for a song nobody has lyrics for. */
    private fun notFound(req: Request): String = when {
        req.url.encodedPath.endsWith("/api/get") -> "404"
        req.url.encodedPath.endsWith("/api/search") -> "[]"
        else -> """{"code":200,"result":{"songs":[],"songCount":0}}"""
    }

    @Test fun aNeteaseErrorAnswerIsNotRememberedAsNoLyrics() = runBlocking {
        val web = FakeWeb { req ->
            if (req.url.encodedPath.contains("/song/lyric")) """{"code":-460,"message":"Cheating"}""" else notFound(req)
        }
        val finder = web.finder()
        val neteaseSong = song.copy(source = SourceId.NETEASE, id = "123")
        assertNull(finder.find(neteaseSong))
        val first = web.calls
        assertNull(finder.find(neteaseSong))
        assertEquals("asked again", first * 2, web.calls)
    }

    @Test fun aFailedExactLrclibLookupIsNotRememberedAsNoLyrics() = runBlocking {
        // The exact lookup times out, the search and NetEase find nothing.
        val web = FakeWeb { req -> if (req.url.encodedPath.endsWith("/api/get")) null else notFound(req) }
        val finder = web.finder()
        assertNull(finder.find(song))
        val first = web.calls
        assertNull(finder.find(song))
        assertEquals("asked again", first * 2, web.calls)
    }

    /** SharedPreferences in memory (android.jar's are stubs in JVM tests). */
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
