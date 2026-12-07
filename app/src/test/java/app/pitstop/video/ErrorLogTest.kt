package app.pitstop.video

import app.pitstop.video.core.ErrorEntry
import app.pitstop.video.core.ErrorLog
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorLogTest {
    @Test fun linkParametersAndTokensAreDropped() {
        val cleaned = ErrorLog.clean("HTTP 403 for https://api.example.com/search?keyword=secret+song&token=abc\n  retry")
        assertEquals("HTTP 403 for https://api.example.com/… retry", cleaned)
        assertFalse("secret" in cleaned)
        assertFalse("A".repeat(60) in ErrorLog.clean("bad cookie " + "A".repeat(60)))
    }

    @Test fun filesAndLinkPathsAreDropped() {
        assertEquals(
            "FileNotFoundException: (file): open failed: ENOSPC (No space left on device)",
            ErrorLog.clean("FileNotFoundException: /data/user/0/app/cache/downloads/7/Some Song - An Artist.mp4: open failed: ENOSPC (No space left on device)"),
        )
        assertEquals("Can't open content://…", ErrorLog.clean("Can't open content://media/external/audio/media/42"))
        assertEquals("404 at https://soundcloud.com/…", ErrorLog.clean("404 at https://soundcloud.com/artist/a-song-title"))
        assertEquals("HTTP 502 from itunes.apple.com", ErrorLog.clean("HTTP 502 from itunes.apple.com"))
    }

    @Test fun jsonErrorsKeepOnlyTheirKind() {
        ErrorLog.clear()
        ErrorLog.record("YOUTUBE", "feed", org.json.JSONException("Value My Secret Title of type String cannot be converted"))
        assertEquals("JSONException", ErrorLog.entries.value.first().message)
        ErrorLog.clear()
    }

    @Test fun messagesAreCut() {
        assertTrue(ErrorLog.clean("word ".repeat(200)).length <= 240)
    }

    @Test fun keepsTheNewest200() {
        var list = emptyList<ErrorEntry>()
        repeat(250) { list = ErrorLog.add(list, ErrorEntry(it.toLong(), "YOUTUBE", "play", "e$it")) }
        assertEquals(ErrorLog.MAX_ENTRIES, list.size)
        assertEquals("e249", list.first().message)
        assertEquals("e50", list.last().message)
    }

    @Test fun roundTrip() {
        val list = listOf(ErrorEntry(5, "BILIBILI", "feed", "IOException: HTTP 412"), ErrorEntry(1, "app", "crash", "x"))
        assertEquals(list, ErrorLog.parse(ErrorLog.toJson(list)))
    }

    /** Sign-ins stay on the device: both backup rule files leave the cookie stores and the error log out. */
    @Test fun backupLeavesSignInsOut() {
        val needed = listOf("bilibili.xml", "netease.xml", "yt_cookies.xml", "device.xml", "app_webview", "errors.json", "history.json", "queue.json", "queue_place.json")
        for (name in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val xml = File("src/main/res/xml/$name").readText()
            needed.forEach { assertTrue("$name must exclude $it", "path=\"$it\"" in xml) }
        }
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(needed.size * 2, Regex("<exclude ").findAll(rules).count())
    }
}
