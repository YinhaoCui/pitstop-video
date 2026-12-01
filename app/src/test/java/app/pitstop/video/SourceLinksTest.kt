package app.pitstop.video

import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.SourceLinks
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceLinksTest {
    private fun url(source: SourceId, id: String, part: Int? = null) = SourceLinks.webUrl(VideoItem(source, id, "t", part = part))

    @Test
    fun videoPlatforms() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", url(SourceId.YOUTUBE, "https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", url(SourceId.YT_MUSIC, "https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("https://www.bilibili.com/video/BV1GJ411x7h7", url(SourceId.BILIBILI, "BV1GJ411x7h7"))
        assertEquals("https://www.bilibili.com/video/BV1GJ411x7h7?p=3", url(SourceId.BILI_MUSIC, "BV1GJ411x7h7", part = 3))
        assertEquals("https://soundcloud.com/a/b", url(SourceId.SOUNDCLOUD, "https://soundcloud.com/a/b"))
    }

    @Test
    fun liveAndMusic() {
        assertEquals("https://live.bilibili.com/5050", url(SourceId.BILI_LIVE, "5050"))
        assertEquals("https://www.twitch.tv/somestreamer", url(SourceId.TWITCH, "SomeStreamer"))
        assertEquals("https://www.douyu.com/9999", url(SourceId.DOUYU, "9999"))
        assertEquals("https://music.163.com/song?id=123", url(SourceId.NETEASE, "123"))
        assertEquals("https://music.163.com/playlist?id=456", url(SourceId.NETEASE, COLLECTION_PREFIX + "456"))
    }

    @Test
    fun noPageForOwnFilesPodcastsAndRadio() {
        assertNull(url(SourceId.LOCAL, "content://media/external/video/1"))
        assertNull(url(SourceId.PODCASTS, "https://cdn.example.com/ep1.mp3"))
        assertNull(url(SourceId.RADIO, "9617a958-0601-11e8-ae97-52543be04c81"))
        assertNull(url(SourceId.GDRIVE, "content://com.android.externalstorage/x"))
        assertNull(url(SourceId.BILIBILI, "fav:123"))
    }
}
