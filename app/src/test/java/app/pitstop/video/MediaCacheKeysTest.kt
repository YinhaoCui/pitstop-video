package app.pitstop.video

import app.pitstop.video.player.MediaCacheKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaCacheKeysTest {
    @Test
    fun youtubeKeyIgnoresSignatureAndHostButKeepsFormat() {
        val a = "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1&ei=x&itag=251&clen=3000&lmt=99&sig=AAA&n=q"
        val b = "https://rr5---sn-xyz.googlevideo.com/videoplayback?itag=251&expire=2&sig=BBB&clen=3000&lmt=99&n=r"
        assertEquals(MediaCacheKeys.forUrl("YT:v1:null", a), MediaCacheKeys.forUrl("YT:v1:null", b))
        val other = "https://rr5---sn-xyz.googlevideo.com/videoplayback?itag=140&clen=2000&lmt=99"
        assertNotEquals(MediaCacheKeys.forUrl("YT:v1:null", a), MediaCacheKeys.forUrl("YT:v1:null", other))
    }

    @Test
    fun biliKeyIsThePathOnAnyCdn() {
        val a = "https://upos-sz-mirrorcos.bilivideo.com/upgcxcode/12/34/567/567-1-30280.m4s?deadline=1&upsig=a"
        val b = "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/12/34/567/567-1-30280.m4s?deadline=2&upsig=b"
        assertEquals(MediaCacheKeys.forUrl("BILI:BV1:1", a), MediaCacheKeys.forUrl("BILI:BV1:1", b))
        val lowerQuality = "https://upos-sz-mirrorcos.bilivideo.com/upgcxcode/12/34/567/567-1-30232.m4s?deadline=1"
        assertNotEquals(MediaCacheKeys.forUrl("BILI:BV1:1", a), MediaCacheKeys.forUrl("BILI:BV1:1", lowerQuality))
    }

    @Test
    fun itemIsPartOfTheKey() {
        val url = "https://example.com/stream.mp3"
        assertNotEquals(MediaCacheKeys.forUrl("A:1:null", url), MediaCacheKeys.forUrl("A:2:null", url))
    }
}
