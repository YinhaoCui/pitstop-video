package app.pitstop.video

import app.pitstop.video.core.PlaylistOps
import app.pitstop.video.core.PlaylistStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class P1PersistenceTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun corruptPlaylistFileIsBackedUpInsteadOfSilentlyDestroyed() {
        val f = dir.newFile("playlists.json")
        f.writeText("{not valid json")
        val store = PlaylistStore(f)
        assertEquals(emptyList<Any>(), store.playlists.value)
        val backup = dir.root.resolve("playlists.json.corrupt")
        assertTrue("Expected corrupt backup to exist", backup.exists())
        assertEquals("{not valid json", backup.readText())
    }

    @Test fun playlistFromJsonSkipsSingleBrokenEntry() {
        val raw = """[
            {"id":"ok","name":"Good","items":[]},
            {"id":123,"broken":true}
        ]"""
        val parsed = PlaylistOps.fromJson(raw)
        assertEquals(1, parsed.size)
        assertEquals("Good", parsed.single().name)
    }
}
