package app.pitstop.video

import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.pickRelated
import org.junit.Assert.assertEquals
import org.junit.Test

class RelatedQueueTest {
    private fun v(id: String, source: SourceId = SourceId.YOUTUBE) = VideoItem(source, id, id)

    @Test
    fun takesTheFirstNewOnesInOrder() {
        val queue = listOf(v("a"), v("b"))
        val found = listOf(v("a"), v("c"), v("b"), v("d"), v("c"), v("e"))
        assertEquals(listOf("c", "d"), pickRelated(found, queue, 2).map { it.id })
    }

    @Test
    fun skipsFoldersCollectionsAndLive() {
        val found = listOf(
            v(COLLECTION_PREFIX + "mix"), v("live", SourceId.TWITCH), v("folder"), v("ok"),
        )
        assertEquals(listOf("ok"), pickRelated(found, emptyList(), 10) { it.id == "folder" }.map { it.id })
    }

    @Test
    fun sameIdOnAnotherPlatformIsDifferent() {
        val picked = pickRelated(listOf(v("1", SourceId.NETEASE)), listOf(v("1", SourceId.BILIBILI)), 10)
        assertEquals(1, picked.size)
    }
}
