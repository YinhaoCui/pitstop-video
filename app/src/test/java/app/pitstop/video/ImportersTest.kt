package app.pitstop.video

import app.pitstop.video.core.UserFacingException
import app.pitstop.video.importer.QqMusicParse
import app.pitstop.video.importer.ShortLinks
import app.pitstop.video.importer.SpotifyParse
import app.pitstop.video.importer.TrackMeta
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playlist importers: link parsing + JSON/HTML → ImportedList, with trimmed real responses (Nov 2026). */
class ImportersTest {

    // ---------------- QQ Music ----------------

    private val qq = JSONObject(
        """{"code":0,"cdlist":[{"disstid":"7729596131","dissname":"耳机里的秘密 | 宝藏女声集合站",
        "logo":"http://qpic.y.qq.com/music_cover/qhuJFHlwiayRp1rhWoJk9HaAkric2uNwiaX5vwuDF1mb4LgEId9z2eExg/300?n=1","songnum":1297,
        "songlist":[{"id":738994756,"mid":"003y6XtT1xZJ3c","name":"回见（See U）","title":"回见（See U）","interval":217,
        "singer":[{"id":1158805,"mid":"001TGf0a3dy36i","name":"庄达菲","title":"庄达菲"}],
        "album":{"id":106425376,"mid":"002eeO4w0t6YTG","pmid":"002eeO4w0t6YTG_2","name":"感，觉","title":"感，觉","subtitle":""}},
        {"id":738993886,"mid":"001Gaz3p1WcU9i","name":"重感冒（Overloaded）","title":"重感冒（Overloaded）","interval":223,
        "singer":[{"id":1158805,"mid":"001TGf0a3dy36i","name":"庄达菲","title":"庄达菲"},{"id":1,"mid":"x","name":"客串","title":"客串"}],
        "album":{"id":106425376,"mid":"002eeO4w0t6YTG","pmid":"002eeO4w0t6YTG_2","name":"感，觉","title":"感，觉","subtitle":""}}]}]}""",
    )

    @Test
    fun qqPlaylistIdFromEveryLinkShape() {
        assertEquals("7729596131", QqMusicParse.playlistId("https://y.qq.com/n/ryqq/playlist/7729596131"))
        assertEquals("7729596131", QqMusicParse.playlistId("https://y.qq.com/n/yqq/playlist/7729596131.html"))
        assertEquals(
            "7729596131",
            QqMusicParse.playlistId("https://i.y.qq.com/n2/m/share/details/taoge.html?platform=11&appshare=android_qq&hosteuin=abc&id=7729596131&ADTAG=wxfshare"),
        )
        assertEquals("7729596131", QqMusicParse.playlistId("https://y.qq.com/musicmac/v6/playlist/detail.html?id=7729596131"))
        assertNull(QqMusicParse.playlistId("https://y.qq.com/n/ryqq/songDetail/003y6XtT1xZJ3c"))
        assertNull(QqMusicParse.playlistId("https://example.com/playlist/7729596131"))
    }

    @Test
    fun qqParsesTracks() {
        val list = QqMusicParse.playlist(qq)
        assertEquals("耳机里的秘密 | 宝藏女声集合站", list.name)
        assertTrue(list.coverUrl!!.startsWith("https://qpic.y.qq.com/"))
        assertEquals(TrackMeta("回见（See U）", listOf("庄达菲"), "感，觉", 217), list.tracks[0])
        assertEquals(listOf("庄达菲", "客串"), list.tracks[1].artists)
    }

    @Test(expected = UserFacingException::class)
    fun qqMissingPlaylistIsUserFacing() {
        QqMusicParse.playlist(JSONObject("""{"code":-1,"subcode":0,"cdnum":0,"cdlist":[],"realcdnum":0}"""))
    }

    // ---------------- Spotify ----------------

    @Test
    fun spotifyPlaylistId() {
        assertEquals("37i9dQZF1DX5Ejj0EkURtP", SpotifyParse.playlistId("https://open.spotify.com/playlist/37i9dQZF1DX5Ejj0EkURtP?si=abc123"))
        assertEquals("37i9dQZF1DX5Ejj0EkURtP", SpotifyParse.playlistId("https://open.spotify.com/intl-de/playlist/37i9dQZF1DX5Ejj0EkURtP"))
        assertEquals("37i9dQZF1DX5Ejj0EkURtP", SpotifyParse.playlistId("https://open.spotify.com/embed/playlist/37i9dQZF1DX5Ejj0EkURtP"))
        assertEquals("37i9dQZF1DX5Ejj0EkURtP", SpotifyParse.playlistId("spotify:playlist:37i9dQZF1DX5Ejj0EkURtP"))
        assertNull(SpotifyParse.playlistId("https://open.spotify.com/album/37i9dQZF1DX5Ejj0EkURtP"))
    }

    @Test
    fun spotifyEmbedPage() {
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"type":"playlist",
            "name":"All Out 2010s","coverArt":{"sources":[{"height":null,"width":null,"url":"https://i.scdn.co/image/ab67706f00000002ddeb90231491c14812b062ff"}]},
            "trackList":[{"uri":"spotify:track:190jyVPHYjAqEaOGmMzdyk","title":"Beauty And A Beat","subtitle":"Justin Bieber, Nicki Minaj","duration":227986,"entityType":"track"},
            {"uri":"spotify:track:2QjOHCTQ1Jl3zawyYOpxh6","title":"Sweater Weather","subtitle":"The Neighbourhood","duration":240400,"entityType":"track"}]}},
            "settings":{"session":{"accessToken":"TOKEN","isAnonymous":true}}}}}}</script></html>"""
        val e = SpotifyParse.embed(html)
        assertEquals("TOKEN", e.token)
        assertEquals("All Out 2010s", e.list.name)
        assertEquals(TrackMeta("Beauty And A Beat", listOf("Justin Bieber", "Nicki Minaj"), null, 228), e.list.tracks[0])
    }

    @Test(expected = UserFacingException::class)
    fun spotifyEmbed404IsUserFacing() {
        SpotifyParse.embed(
            """<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"status":404,"title":"Page not found"}}}</script>""",
        )
    }

    @Test
    fun spotifyPathfinderPage() {
        val json = JSONObject(
            """{"data":{"playlistV2":{"__typename":"Playlist","name":"All Out 2010s","images":{"items":[{"sources":[{"height":null,
            "url":"https://i.scdn.co/image/ab67706f00000002ddeb90231491c14812b062ff","width":null}]}]},"content":{"__typename":"PlaylistItemsPage",
            "totalCount":150,"pagingInfo":{"limit":100,"offset":0},"items":[{"itemV2":{"__typename":"TrackResponseWrapper","data":{"__typename":"Track",
            "albumOfTrack":{"name":"Believe (Deluxe Edition)"},"artists":{"items":[{"profile":{"name":"Justin Bieber"},"uri":"spotify:artist:1uNFoZAHBGtllmzznpCI3s"},
            {"profile":{"name":"Nicki Minaj"},"uri":"spotify:artist:0hCNtLu0JehylgoiP8L4Gh"}]},"name":"Beauty And A Beat","trackDuration":{"totalMilliseconds":227986},
            "uri":"spotify:track:190jyVPHYjAqEaOGmMzdyk"}}},{"itemV2":{"__typename":"TrackResponseWrapper","data":{"__typename":"Track",
            "albumOfTrack":{"name":"I Love You."},"artists":{"items":[{"profile":{"name":"The Neighbourhood"},"uri":"spotify:artist:77SW9BnxLY8rJ0RciFqkHh"}]},
            "name":"Sweater Weather","trackDuration":{"totalMilliseconds":240400},"uri":"spotify:track:2QjOHCTQ1Jl3zawyYOpxh6"}}}]}}}}""",
        )
        val p = SpotifyParse.pathfinderPage(json)!!
        assertEquals(150, p.total)
        assertEquals(2, p.rawCount)
        assertEquals("All Out 2010s", p.name)
        assertEquals(TrackMeta("Beauty And A Beat", listOf("Justin Bieber", "Nicki Minaj"), "Believe (Deluxe Edition)", 228), p.tracks[0])
        assertNull(
            SpotifyParse.pathfinderPage(
                JSONObject("""{"data":{"playlistV2":{"__typename":"NotFound","message":"Object with uri 'spotify:playlist:0' not found"}}}"""),
            ),
        )
        val url = SpotifyParse.pathfinderUrl("37i9dQZF1DX5Ejj0EkURtP", 100, 100)
        assertEquals("fetchPlaylist", url.queryParameter("operationName"))
        assertEquals(100, JSONObject(url.queryParameter("variables")!!).getInt("offset"))
    }

    // ---------------- Short links ----------------

    @Test
    fun shortLinks() {
        assertTrue(ShortLinks.isShortLink("https://c6.y.qq.com/base/fcgi-bin/u?__=AbCdEf1"))
        assertTrue(ShortLinks.isShortLink("https://c.y.qq.com/base/fcgi-bin/u?__=AbCdEf1"))
        assertTrue(ShortLinks.isShortLink("https://spotify.link/abcdEFGH12"))
        assertFalse(ShortLinks.isShortLink("https://open.spotify.com/playlist/37i9dQZF1DX5Ejj0EkURtP"))
        assertFalse(ShortLinks.isShortLink("not a url"))
        assertEquals("https://spotify.link/next", ShortLinks.nextHop("https://spotify.link/abc", "/next"))
    }
}
