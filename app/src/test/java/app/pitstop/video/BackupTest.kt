package app.pitstop.video

import app.pitstop.video.core.AppLanguage
import app.pitstop.video.core.BlockRules
import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.BlockedVideo
import app.pitstop.video.core.Creator
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.HistoryRules
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.PlayerStyle
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.ThemeMode
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.importer.Backup
import app.pitstop.video.importer.BackupFile
import app.pitstop.video.importer.BackupMerge
import app.pitstop.video.importer.PlaylistFiles
import app.pitstop.video.importer.RestoreMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private fun v(id: String, source: SourceId = SourceId.YOUTUBE) = VideoItem(source, id, "Title $id", "Author", durationSec = 900)

    private fun full() = Backup(
        playlists = listOf(Playlist("p1", "Road trip", listOf(v("a"), v("1", SourceId.NETEASE)))),
        settings = JSONObject().put("theme", "DARK").put("backgroundPlay", false),
        follows = listOf(Creator(SourceId.BILIBILI, "123", "UP"), Creator(SourceId.YOUTUBE, "UCx", "Channel")),
        blocklist = BlockRules(
            creators = listOf(Creator(SourceId.YOUTUBE, "", "Spammer")),
            videos = listOf(BlockedVideo(SourceId.BILIBILI, "BV1", "Bad")),
            categories = listOf(BlockedCategory(SourceId.TWITCH, "g1", "Game")),
            keywords = listOf("spoiler"),
        ),
        later = LaterItems(watch = listOf(v("w")), listen = listOf(v("2", SourceId.NETEASE))),
        history = listOf(HistoryEntry(v("h"), 1_700_000_000_000, 60_000, 900_000), HistoryEntry(v("3", SourceId.NETEASE), 1_600_000_000_000)),
    )

    @Test fun fullBackupRoundTrips() {
        val b = full()
        val back = BackupFile.decode(BackupFile.encode(b))!!
        assertEquals(b.playlists, back.playlists)
        assertEquals(b.settings.toString(), back.settings.toString())
        assertEquals(b.follows, back.follows)
        assertEquals(b.blocklist, back.blocklist)
        assertEquals(b.later, back.later)
        assertEquals(b.history, back.history)
        assertTrue(back.hasExtras)
        // The playlists-only reader still finds the playlists.
        assertEquals(b.playlists, PlaylistFiles.fromPitstop(BackupFile.encode(b)))
    }

    @Test fun version1FilesImportAsBefore() {
        val v1 = """{"format":"pitstop-playlists","version":1,"playlists":[{"id":"x","name":"Old","items":[
            {"source":"YOUTUBE","id":"a","title":"A"},{"source":"MARS","id":"b","title":"B"}]}]}"""
        val b = BackupFile.decode(v1)!!
        assertFalse(b.hasExtras)
        assertEquals(listOf(Playlist("x", "Old", listOf(VideoItem(SourceId.YOUTUBE, "a", "A")))), b.playlists)
        assertEquals(b.playlists, PlaylistFiles.fromPitstop(v1))
        assertNull(BackupFile.decode("""{"format":"something-else","playlists":[]}"""))
        assertNull(BackupFile.decode("Artist - Title"))
        // A playlists-only export stays a plain playlist file.
        assertFalse(BackupFile.decode(PlaylistFiles.toPitstop(b.playlists))!!.hasExtras)
    }

    @Test fun unknownSectionsAndNewerVersionsAreReadForWhatIsKnown() {
        val o = JSONObject(BackupFile.encode(full()))
            .put("version", 99)
            .put("wallpapers", JSONObject().put("x", 1))
            .put("follows", org.json.JSONArray("""[{"source":"YOUTUBE","id":"UCx","name":"C","stars":5},{"source":"MARS","id":"1","name":"m"}]"""))
            .put("later", "not an object")
        val b = BackupFile.decode(o.toString())!!
        assertEquals(full().playlists, b.playlists)
        assertEquals(listOf(Creator(SourceId.YOUTUBE, "UCx", "C")), b.follows)
        assertNull(b.later)
        assertEquals(full().history, b.history)
    }

    @Test fun mergeRules() {
        val have = listOf(Playlist("p1", "Mine", listOf(v("a"))))
        var n = 0
        val merged = BackupMerge.playlists(have, full().playlists, RestoreMode.MERGE) { "new${n++}" }
        assertEquals(listOf("p1", "new0"), merged.map { it.id })
        assertEquals(full().playlists, BackupMerge.playlists(have, full().playlists, RestoreMode.REPLACE))

        val mine = listOf(Creator(SourceId.YOUTUBE, "UCx", "Channel"), Creator(SourceId.SOUNDCLOUD, "p", "P"))
        assertEquals(listOf("UCx", "p", "123"), BackupMerge.follows(mine, full().follows!!, RestoreMode.MERGE).map { it.id })
        assertEquals(full().follows, BackupMerge.follows(mine, full().follows!!, RestoreMode.REPLACE))

        val myBlocks = BlockRules(creators = listOf(Creator(SourceId.YT_MUSIC, "", "spammer")), videos = listOf(BlockedVideo(SourceId.YOUTUBE, "v", "x")))
        val blocks = BackupMerge.blocklist(myBlocks, full().blocklist!!, RestoreMode.MERGE)
        assertEquals(1, blocks.creators.size) // same creator by name on the YouTube side
        assertEquals(2, blocks.videos.size)
        assertEquals(1, blocks.categories.size)
        assertEquals(listOf("spoiler"), blocks.keywords)
        assertEquals(full().blocklist, BackupMerge.blocklist(myBlocks, full().blocklist!!, RestoreMode.REPLACE))

        val myLater = LaterItems(watch = listOf(v("w"), v("mine")))
        val later = BackupMerge.later(myLater, full().later!!, RestoreMode.MERGE)
        assertEquals(listOf("w", "mine"), later.watch.map { it.id })
        assertEquals(listOf("2"), later.listen.map { it.id })
        assertEquals(full().later, BackupMerge.later(myLater, full().later!!, RestoreMode.REPLACE))

        val myHistory = listOf(HistoryEntry(v("h"), 1_800_000_000_000), HistoryEntry(v("old"), 1))
        val history = BackupMerge.history(myHistory, full().history!!, RestoreMode.MERGE)
        assertEquals(listOf("h", "3", "old"), history.map { it.item.id })
        assertNull(history.first().positionMs) // the newer entry on this phone wins
        val many = (1..HistoryRules.MAX).map { HistoryEntry(v("m$it"), 10_000L + it) }
        assertEquals(HistoryRules.MAX, BackupMerge.history(many, full().history!!, RestoreMode.MERGE).size)
        assertEquals(full().history, BackupMerge.history(myHistory, full().history!!, RestoreMode.REPLACE))
    }

    @Test fun settingsExportAndImport() {
        val before = Settings.exportJson()
        try {
            val o = Settings.exportJson()
            for (k in listOf("language", "theme", "playerStyle", "subtitles", "qualityWifi", "qualityMobile", "sourceOrder",
                "hiddenSources", "audioOnlyWhileDriving", "backgroundPlay", "carVideoOnly", "carLyrics", "carLyricsStyle", "phoneLyricsStyle", "chatTextScale",
                "chatBlockedWords", "historyEnabled")) assertTrue("missing $k", o.has(k))
            assertFalse(o.has("background"))
            assertFalse(o.has("searchHistory"))

            Settings.importJson(JSONObject("""{"language":"ZH","theme":"DARK","playerStyle":"FLOATING","qualityMobile":"P480",
                "hiddenSources":["TWITCH","MARS"],"backgroundPlay":false,"historyEnabled":false,"chatTextScale":1.5,
                "chatBlockedWords":["spoiler"],"subtitles":{"size":150,"edge":"SHADOW","textOpacity":500},"future":{"x":1}}"""))
            assertEquals(AppLanguage.ZH, I18n.language.value)
            assertEquals(ThemeMode.DARK, Settings.themeMode.value)
            assertEquals(PlayerStyle.FLOATING, Settings.playerStyle.value)
            assertEquals(VideoQuality.P480, Settings.qualityMobile.value)
            assertEquals(setOf(SourceId.TWITCH), Settings.hiddenSources.value)
            assertFalse(Settings.backgroundPlay.value)
            assertFalse(Settings.historyEnabled.value)
            assertEquals(1.5f, Settings.chatTextScale.value)
            assertEquals(listOf("spoiler"), Settings.chatBlockedWords.value)
            assertEquals(150, Settings.subtitles.value.sizePercent)
            assertEquals(before.getJSONObject("subtitles").getInt("textOpacity"), Settings.subtitles.value.textOpacity)

            // Invalid values leave the setting as it is.
            Settings.importJson(JSONObject("""{"theme":"PURPLE","backgroundPlay":"yes","chatTextScale":9,"sourceOrder":"x"}"""))
            assertEquals(ThemeMode.DARK, Settings.themeMode.value)
            assertFalse(Settings.backgroundPlay.value)
            assertEquals(1.5f, Settings.chatTextScale.value)
            assertEquals(SourceId.entries.size, Settings.sourceOrder.value.size)
        } finally {
            Settings.importJson(before)
        }
    }

    @Test fun fullBackupHoldsNoSignIns() {
        val text = BackupFile.encode(full().copy(settings = Settings.exportJson())).lowercase()
        for (word in listOf("cookie", "token", "sessdata", "password", "csrf", "authorization", "music_u", "bili_jct", "account", "oauth")) {
            assertFalse("backup contains $word", word in text)
        }
    }

    @Test
    fun damagedPitstopFileIsNotTakenForATrackList() {
        val good = BackupFile.encode(full())
        assertFalse(BackupFile.decode(good) == null)
        // Cut off half way (a failed save): it still says what it is, but can't be read.
        val cut = good.take(good.length / 2)
        assertNull(BackupFile.decode(cut))
        assertTrue(BackupFile.claimsFormat(cut))
        assertFalse(BackupFile.claimsFormat("Song A - Artist, Song B - Artist"))
    }
}
