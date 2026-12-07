package app.pitstop.video

import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.player.GaplessPreload
import app.pitstop.video.player.HubState
import app.pitstop.video.player.Prefetched
import app.pitstop.video.player.RepeatMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GaplessPreloadTest {
    private fun v(id: String) = VideoItem(SourceId.NETEASE, id, id)
    private fun key(item: VideoItem) = "${item.source}:${item.id}:${item.part}"
    private val queue = listOf(v("a"), v("b"), v("c"))

    @Test fun appendedSongStaysWhileItPlaysNext() {
        val s = HubState(queue = queue, index = 0)
        assertTrue(GaplessPreload.keeps(key(v("b")), s))
        assertTrue(GaplessPreload.keeps(null, HubState(queue = queue, index = 2)))
    }

    @Test fun queueEditsThatChangeTheNextSongDropIt() {
        // Moved, removed, shuffled ...: another song comes next.
        assertFalse(GaplessPreload.keeps(key(v("b")), HubState(queue = listOf(v("a"), v("c"), v("b")), index = 0)))
        // Nothing comes next any more.
        assertFalse(GaplessPreload.keeps(key(v("b")), HubState(queue = listOf(v("a")), index = 0)))
        // The same id on another platform is another song.
        val other = VideoItem(SourceId.YOUTUBE, "b", "b")
        assertFalse(GaplessPreload.keeps(key(v("b")), HubState(queue = listOf(v("a"), other), index = 0)))
    }

    @Test fun repeatOneDropsIt() {
        assertFalse(GaplessPreload.keeps(key(v("b")), HubState(queue = queue, index = 0, repeat = RepeatMode.ONE)))
        assertTrue(GaplessPreload.keeps(key(v("b")), HubState(queue = queue, index = 0, repeat = RepeatMode.ALL)))
    }

    @Test fun prefetchedStreamIsReusedOnlyWithTheSameRulesAndWhileFresh() {
        val p = Prefetched("k", at = 1_000, stream = PlayableStream("https://example.com/a.mp3"))
        assertTrue(p.fresh("k", now = 1_000 + Prefetched.MAX_AGE_MS - 1))
        assertFalse(p.fresh("k", now = 1_000 + Prefetched.MAX_AGE_MS))
        assertFalse(p.fresh("other quality", now = 1_000))
    }
}
