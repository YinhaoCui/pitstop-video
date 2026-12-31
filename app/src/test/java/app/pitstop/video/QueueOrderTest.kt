package app.pitstop.video

import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.player.QueueOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueOrderTest {
    private fun q(vararg ids: String) = ids.map { VideoItem(SourceId.YOUTUBE, it, it) }
    private fun ids(items: List<VideoItem>) = items.joinToString("") { it.id }
    // "Random" order that tests can predict.
    private fun order() = QueueOrder { it.reversed() }

    @Test fun startKeepsOrPutsThePickFirst() {
        val o = order()
        o.start(q("a", "b", "c", "d"), 2, shuffled = false).let { assertEquals("abcd", ids(it.queue)); assertEquals(2, it.index) }
        // Shuffled: the picked item plays first, the rest follow in random order.
        o.start(q("a", "b", "c", "d"), 2, shuffled = true).let { assertEquals("cdba", ids(it.queue)); assertEquals(0, it.index) }
        assertEquals("abcd", ids(o.unshuffled))
    }

    @Test fun shuffleOnAndOffRestoresTheOrderAtThePlayingItem() {
        val o = order()
        val queue = q("a", "b", "c", "d", "e")
        val shuffled = o.shuffleOn(queue, 1)
        // Played and playing items stay; only the upcoming ones move.
        assertEquals("abedc", ids(shuffled))
        val back = o.shuffleOff(shuffled, shuffled[3])!!
        assertEquals("abcde", ids(back.queue))
        assertEquals(3, back.index)
    }

    @Test fun shuffleOffWithoutARememberedOrderKeepsTheQueue() {
        val o = order()
        val queue = q("c", "a", "b")
        o.shuffleOff(queue, queue[1])!!.let { assertEquals("cab", ids(it.queue)); assertEquals(1, it.index) }
        // An item that isn't in the remembered order: nothing to restore.
        o.reset(q("x", "y"))
        assertNull(o.shuffleOff(queue, queue[0]))
    }

    @Test fun putBackReturnsItemsToTheirPlaces() {
        val o = order()
        val queue = q("a", "b", "c", "d")
        o.start(queue, 0, shuffled = true)
        val before = o.removed(listOf(queue[1], queue[3]))
        assertEquals("ac", ids(o.unshuffled))
        // More was added meanwhile: it stays.
        o.added(q("e"))
        o.putBack(listOf(queue[3], queue[1]), before)
        assertEquals("abcde", ids(o.unshuffled))
    }

    @Test fun queueEditsKeepTheGivenOrderInStep() {
        val o = order()
        o.reset(q("a", "b", "c"))
        o.added(q("d"))
        assertEquals("abcd", ids(o.unshuffled))
        o.removed(q("b", "d"))
        assertEquals("ac", ids(o.unshuffled))
        o.reset(q("a", "b", "c", "d"))
        o.keepOnly(q("a", "c"))
        assertEquals("ac", ids(o.unshuffled))
    }

    @Test fun removingADuplicateTakesOneCopy() {
        val o = order()
        o.reset(q("a", "b", "a"))
        o.removed(q("a"))
        assertEquals("ba", ids(o.unshuffled))
    }

    @Test fun moreItemsAreShuffledOnlyInShuffleMode() {
        val o = order()
        o.reset(q("a"))
        assertEquals("bc", ids(o.more(q("b", "c"), shuffled = false)))
        assertEquals("ed", ids(o.more(q("d", "e"), shuffled = true)))
        // The given order keeps them as they came.
        assertEquals("abcde", ids(o.unshuffled))
    }
}
