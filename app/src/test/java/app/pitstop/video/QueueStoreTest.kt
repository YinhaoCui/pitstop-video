package app.pitstop.video

import app.pitstop.video.core.QueuePlace
import app.pitstop.video.core.QueueStore
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueStoreTest {
    @get:Rule val dir = TemporaryFolder()
    private val queue = listOf(VideoItem(SourceId.BILIBILI, "a", "A", extra = "7", part = 2), VideoItem(SourceId.NETEASE, "b", "B"))

    private fun store() = QueueStore(dir.root.resolve("queue.json"), dir.root.resolve("place.json"))

    @Test fun comesBackAsSaved() {
        assertNull(store().load())
        store().saveQueue(queue)
        store().savePlace(QueuePlace(1, 65_000, related = true))
        assertEquals(queue to QueuePlace(1, 65_000, related = true), store().load())
        store().clear()
        assertNull(store().load())
    }

    @Test fun placeMissingOrOutsideTheQueue() {
        store().saveQueue(queue)
        assertEquals(QueuePlace(0, 0), store().load()?.second)
        store().savePlace(QueuePlace(5, 0))
        assertNull(store().load())
    }
}
