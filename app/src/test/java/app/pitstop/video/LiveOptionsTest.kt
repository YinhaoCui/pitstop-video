package app.pitstop.video

import app.pitstop.video.bilibili.BiliLiveParse
import app.pitstop.video.live.DouyuParse
import app.pitstop.video.live.TwitchParse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveOptionsTest {
    @Test
    fun bilibiliQualitiesUseTheRoomsNamesAndLinesAreItsServers() {
        val data = JSONObject(
            """{"playurl_info":{"playurl":{
              "g_qn_desc":[{"qn":10000,"desc":"原画"},{"qn":400,"desc":"蓝光"},{"qn":250,"desc":"超清"}],
              "stream":[{"protocol_name":"http_stream","format":[{"format_name":"flv","codec":[{"codec_name":"avc",
                "current_qn":400,"accept_qn":[250,10000,400],"base_url":"/live/x.flv",
                "url_info":[{"host":"https://a.bilivideo.com","extra":"?k=1"},{"host":"https://b.bilivideo.com","extra":"?k=2"}]}]}]}]
            }}}""",
        )
        val choice = BiliLiveParse.streamChoices(data).first()
        val o = BiliLiveParse.options(data, choice, choice.urls[1]) { "线路$it" }
        assertEquals(listOf("原画", "蓝光", "超清"), o.qualities.map { it.label })
        assertEquals("400", o.quality)
        assertEquals(listOf("线路1", "线路2"), o.lines.map { it.label })
        assertEquals("b.bilivideo.com", o.line)
        assertTrue(o.hasChoice)
    }

    @Test
    fun douyuQualitiesAndLinesAreItsOwn() {
        val json = """{"error":0,"data":{"rtmp_url":"https://hw.douyucdn.cn/live","rtmp_live":"x.flv","rate":2,"rtmp_cdn":"hw-h5",
            "multirates":[{"name":"原画","rate":0},{"name":"蓝光4M","rate":4},{"name":"超清","rate":2}],
            "cdnsWithName":[{"name":"主线路","cdn":"hw-h5"},{"name":"备用线路5","cdn":"tct-h5"}]}}"""
        val ok = DouyuParse.parsePlay(json) as DouyuParse.PlayResult.Ok
        val o = DouyuParse.options(ok)
        assertEquals(listOf("原画", "蓝光4M", "超清"), o.qualities.map { it.label })
        assertEquals("2", o.quality)
        assertEquals(listOf("hw-h5" to "主线路", "tct-h5" to "备用线路5"), o.lines.map { it.key to it.label })
        assertEquals("hw-h5", o.line)
    }

    @Test
    fun twitchVariantsCarryTwitchsNamesWithoutAudioOnly() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="chunked",NAME="1080p60 (source)",AUTOSELECT=YES,DEFAULT=YES
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080,VIDEO="chunked"
            https://video/chunked.m3u8
            #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="720p60",NAME="720p60",AUTOSELECT=YES,DEFAULT=YES
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,VIDEO="720p60"
            https://video/720p60.m3u8
            #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="audio_only",NAME="audio_only",AUTOSELECT=NO,DEFAULT=NO
            #EXT-X-STREAM-INF:BANDWIDTH=160000,VIDEO="audio_only"
            https://video/audio.m3u8
        """.trimIndent()
        assertEquals(
            listOf("1080p60 (source)" to "https://video/chunked.m3u8", "720p60" to "https://video/720p60.m3u8"),
            TwitchParse.variants(master),
        )
    }

    /** Usher's playlists since late 2026: no `#EXT-X-MEDIA` lines, the names sit on the STREAM-INF line itself. */
    @Test
    fun twitchVariantsFromStableVariantIds() {
        val master = """
            #EXTM3U
            #EXT-X-SESSION-DATA:DATA-ID="NODE",VALUE="x"
            #EXT-X-STREAM-INF:BANDWIDTH=8459164,RESOLUTION=1920x1080,CODECS="avc1.4D402A,mp4a.40.2",FRAME-RATE=60.000,STABLE-VARIANT-ID="1080p60",IVS-NAME="1080p60",IVS-VARIANT-SOURCE="source"
            https://use23.playlist.ttvnw.net/v1/playlist/a.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2373000,RESOLUTION=1280x720,CODECS="avc1.4D401F,mp4a.40.2",FRAME-RATE=30.000,STABLE-VARIANT-ID="720p30",IVS-NAME="720p",IVS-VARIANT-SOURCE="transcode"
            https://use23.playlist.ttvnw.net/v1/playlist/b.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=160000,CODECS="mp4a.40.2",STABLE-VARIANT-ID="audio_only",IVS-NAME="audio_only",IVS-VARIANT-SOURCE="transcode"
            https://use23.playlist.ttvnw.net/v1/playlist/c.m3u8
        """.trimIndent()
        assertEquals(
            listOf(
                "1080p60 (source)" to "https://use23.playlist.ttvnw.net/v1/playlist/a.m3u8",
                "720p" to "https://use23.playlist.ttvnw.net/v1/playlist/b.m3u8",
            ),
            TwitchParse.variants(master),
        )
        assertEquals("https://use23.playlist.ttvnw.net/v1/playlist/c.m3u8", TwitchParse.audioOnlyVariant(master))
    }
}
