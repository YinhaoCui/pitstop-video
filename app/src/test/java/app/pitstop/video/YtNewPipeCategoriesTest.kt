package app.pitstop.video

import app.pitstop.video.core.AppLanguage
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.Category
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.Strings
import app.pitstop.video.core.asFeed
import app.pitstop.video.core.categoryKey
import app.pitstop.video.newpipe.CategoryKeys
import app.pitstop.video.newpipe.PageStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtNewPipeCategoriesTest {
    private val en = Strings(AppLanguage.EN)
    private val zh = Strings(AppLanguage.ZH)

    @Test fun pageStoreKeepsAndBounds() {
        val store = PageStore<Int>(max = 3)
        val a = store.keep(1)
        val b = store.keep(2)
        assertNotEquals(a, b)
        assertEquals(1, store[a])
        assertEquals(1, store[a]) // re-reading a cursor works (retry after a failed page)
        store.keep(3); store.keep(4) // b is the least recently used now
        assertEquals(3, store.size)
        assertNull(store[b])
        assertEquals(1, store[a])
        assertNull(store["unknown"])
    }

    @Test fun popularLeavesOutLive() = assertEquals(
        listOf("Trending", "trending_music"),
        CategoryKeys.popularKiosks(listOf("live", "Trending", "trending_music")),
    )

    @Test fun kioskOrderPutsDefaultFirst() {
        assertEquals(
            listOf("Trending", "live", "trending_gaming", "trending_music"),
            CategoryKeys.kioskOrder(setOf("trending_music", "live", "Trending", "trending_gaming"), "Trending"),
        )
    }

    @Test fun youtubeKiosksAndTopicsHaveTitlesAndQueries() {
        val kiosks = listOf("Trending", "live", "trending_gaming", "trending_movies_and_shows", "trending_music", "trending_podcasts_episodes")
        for (k in kiosks) {
            assertNotNull(k, en.ytCategory(k)); assertNotNull(k, zh.ytCategory(k))
            val follow = CategoryKeys.ytKioskFollowUp(k)
            assertTrue(en.ytTopicQuery(follow).isNotBlank())
            assertNotEquals(follow, zh.ytTopicQuery(follow)) // a real query, not the raw key
        }
        val topics = CategoryKeys.named(CategoryKeys.YT_TOPICS, zh::ytCategory, zh.catTopics) { CategoryKeys.TOPIC + it }
        assertEquals(CategoryKeys.YT_TOPICS.size, topics.size)
        assertTrue(topics.all { it.key.startsWith(CategoryKeys.TOPIC) && it.group == "主题" })
        for (t in CategoryKeys.YT_TOPICS) {
            assertTrue(en.ytTopicQuery(t).isNotBlank()) // the English query may equal the key ("comedy")
            assertNotEquals(en.ytTopicQuery(t), zh.ytTopicQuery(t))
        }
        // A picked category round-trips through its feed key.
        val c = topics.first()
        assertEquals(c.key, c.asFeed().categoryKey())
        assertEquals("news", c.asFeed().categoryKey()!!.removePrefix(CategoryKeys.TOPIC))
    }

    @Test fun everyGenreListIsFullyNamed() {
        val keys = CategoryKeys.MUSIC_GENRES + CategoryKeys.MUSIC_MOODS + CategoryKeys.SOUNDCLOUD_GENRES
        for (k in keys) {
            assertNotNull(k, en.musicGenre(k)); assertNotNull(k, zh.musicGenre(k))
            assertTrue(k, en.musicGenreQuery(k).isNotBlank())
        }
        for (list in listOf(CategoryKeys.MUSIC_GENRES, CategoryKeys.MUSIC_MOODS, CategoryKeys.SOUNDCLOUD_GENRES)) {
            assertEquals("duplicate keys", list.size, list.toSet().size)
        }
        val named = CategoryKeys.named(listOf("pop", "nope"), en::musicGenre, en.catGenres)
        assertEquals(listOf(Category("pop", "Pop", "Genres")), named)
    }
}
