package app.pitstop.video

import app.pitstop.video.core.Published
import app.pitstop.video.core.QualityLadder
import app.pitstop.video.core.StallTracker
import app.pitstop.video.core.SkipLimit
import app.pitstop.video.core.HttpFailure
import app.pitstop.video.core.httpFailure
import app.pitstop.video.core.isNetworkErrorCode
import app.pitstop.video.core.retryDelayMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResilienceTest {
    @Test
    fun threeStallsInWindowStepDownThenStartOver() {
        val t = StallTracker(windowMs = 90_000, limit = 3)
        assertFalse(t.onStall(0))
        assertFalse(t.onStall(30_000))
        assertTrue(t.onStall(60_000))
        assertFalse(t.onStall(61_000)) // history cleared after a step down
    }

    @Test
    fun stallsSpreadOutDoNotCount() {
        val t = StallTracker(windowMs = 90_000, limit = 3)
        assertFalse(t.onStall(0))
        assertFalse(t.onStall(100_000))
        assertFalse(t.onStall(200_000))
    }

    @Test
    fun threeUnplayableItemsInARowAreSkipped() {
        val t = SkipLimit(limit = 3, windowMs = 60_000)
        repeat(3) { assertTrue(t.allow(100_000L + it * 1_000)) }
        assertFalse(t.allow(104_000))
        assertTrue(t.allow(200_000)) // something played in between
        t.reset()
        repeat(3) { assertTrue(t.allow(201_000)) }
    }

    @Test
    fun qualityLadderSteps() {
        assertEquals(1440, QualityLadder.lower(2160))
        assertEquals(720, QualityLadder.lower(1080))
        assertEquals(480, QualityLadder.lower(720))
        assertEquals(360, QualityLadder.lower(480))
        assertNull(QualityLadder.lower(360))
    }

    @Test
    fun loweredQualityComesBackAfterAWhile() {
        assertFalse(QualityLadder.recovered(1_000, 1_000 + 9 * 60_000))
        assertTrue(QualityLadder.recovered(1_000, 1_000 + 10 * 60_000))
    }

    @Test
    fun publishedTimeInBothLanguages() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val ms = 1_798_275_600_000L // 2026-12-26 09:00 UTC
        assertEquals("2026年12月26日", app.pitstop.video.core.Strings(app.pitstop.video.core.AppLanguage.ZH).published(Published(ms), utc))
        assertEquals("Dec 26, 2026", app.pitstop.video.core.Strings(app.pitstop.video.core.AppLanguage.EN).published(Published(ms), utc))
        // Only the day is known (YouTube): the same day in every time zone.
        val day = app.pitstop.video.newpipe.publishedAt(java.time.OffsetDateTime.parse("2026-12-26T00:00:00Z"))
        val toronto = java.util.TimeZone.getTimeZone("America/Toronto")
        assertEquals("2026年12月26日", app.pitstop.video.core.Strings(app.pitstop.video.core.AppLanguage.ZH).published(day, toronto))
    }

    @Test
    fun backoffDoublesAndCaps() {
        assertEquals(1_000, retryDelayMs(0))
        assertEquals(8_000, retryDelayMs(3))
        assertEquals(16_000, retryDelayMs(9))
    }

    @Test
    fun networkCodes() {
        assertTrue(isNetworkErrorCode(2001)) // IO_NETWORK_CONNECTION_FAILED
        assertTrue(isNetworkErrorCode(2004)) // IO_BAD_HTTP_STATUS (expired link)
        assertFalse(isNetworkErrorCode(4001)) // decoder init
    }

    @Test fun httpErrorsAreNotAllConnectionLoss() {
        // Expired Google token / signed CDN link: fetch the item again.
        assertEquals(HttpFailure.REFRESH, httpFailure(401))
        assertEquals(HttpFailure.REFRESH, httpFailure(403))
        assertEquals(HttpFailure.REFRESH, httpFailure(410))
        // Busy servers: retry.
        assertEquals(HttpFailure.RETRY, httpFailure(429))
        assertEquals(HttpFailure.RETRY, httpFailure(503))
        // Not found (e.g. a shared-drive file fetched without supportsAllDrives): a real error.
        assertEquals(HttpFailure.FAIL, httpFailure(404))
        assertEquals(HttpFailure.FAIL, httpFailure(400))
    }
}
