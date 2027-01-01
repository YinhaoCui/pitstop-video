package app.pitstop.video.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import app.pitstop.video.core.LengthFilter
import app.pitstop.video.core.ListSort
import app.pitstop.video.core.ListView
import app.pitstop.video.core.Picked
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a page keeps while another one is shown comes back as it was. */
class SaversTest {
    /** Through the saver and back; only what Android can put in its saved state may be saved. */
    private fun <T : Any> roundTrip(saver: Saver<T, Any>, value: T): T? {
        val saved = with(saver) { SaverScope { it is String || it is Boolean }.save(value) }
        // An empty list is saved as nothing: rememberSaveable then starts with its default, which is empty too.
        return saved?.let(saver::restore)
    }

    @Test fun sortAndFilterComeBack() {
        val all = ListView(ListSort.LONGEST, LengthFilter.MEDIUM, "雨, rain", setOf(SourceId.BILIBILI, SourceId.YOUTUBE))
        assertEquals(all, roundTrip(ListViewSaver, all))
        val none = roundTrip(ListViewSaver, ListView())!!
        assertTrue(none.isDefault)
    }

    @Test fun platformOptionsComeBack() {
        val picked: Picked = mapOf("sort" to "date", "length" to "long")
        assertEquals(picked, roundTrip(PickedSaver, picked))
        assertEquals(emptyMap<String, String>(), roundTrip(PickedSaver, emptyMap()) ?: emptyMap<String, String>())
    }

    @Test fun openedFoldersComeBackInOrder() {
        val folders = listOf(
            VideoItem(SourceId.BILIBILI, "list:fav:1", "收藏夹", author = "3 个视频", thumbnailUrl = "https://a/b.jpg", extra = "x"),
            VideoItem(SourceId.LOCAL, "list:2", "Inner"),
        )
        assertEquals(folders, roundTrip(FoldersSaver, folders))
    }

    @Test fun everyPlatformKeepsItsOwnSearch() {
        val searches = Searches(
            mutableMapOf(
                SourceId.BILIBILI to SearchState(open = false, query = "雨声", active = "雨声"),
                SourceId.YOUTUBE to SearchState(open = true, query = "ra", active = null),
            ),
        )
        val back = roundTrip(Searches.Saver, searches)!!.all
        assertEquals(setOf(SourceId.BILIBILI, SourceId.YOUTUBE), back.keys)
        assertEquals("雨声", back.getValue(SourceId.BILIBILI).active)
        assertEquals(true, back.getValue(SourceId.YOUTUBE).open)
        assertEquals("ra", back.getValue(SourceId.YOUTUBE).query)
        assertEquals(null, back.getValue(SourceId.YOUTUBE).active)
    }
}
