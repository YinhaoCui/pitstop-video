package app.pitstop.video

import app.pitstop.video.bilibili.BiliSubtitles
import app.pitstop.video.core.Chapter
import app.pitstop.video.core.chapterAt
import app.pitstop.video.core.cleanChapters
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ChaptersTest {
    // Shape of x/player/v2 `data` for BV1wFkXzGEsa (Dec 2026), trimmed, plus a highlight (type 1) and a broken entry.
    private val playerData = """{
        "bvid":"BV1wFkXzGEsa","cid":44255609889,
        "subtitle":{"subtitles":[]},
        "view_points":[
            {"type":2,"from":0,"to":1592,"content":"华晨宇","imgUrl":"http://i0.hdslb.com/bfs/vchapter/44255609889_0.jpg"},
            {"type":2,"from":1592,"to":2943,"content":"那英&蔡健雅","imgUrl":""},
            {"type":1,"from":2000,"to":2010,"content":"highlight"},
            {"type":2,"to":3000,"content":"no start"},
            {"type":2,"from":2943,"to":3877,"content":"林俊杰&胡彦斌"},
            {"type":2,"from":3877.5,"to":5650,"content":"单依纯"}
        ]}"""

    @Test fun parsesBiliViewPoints() {
        assertEquals(
            listOf(
                Chapter(0, "华晨宇"),
                Chapter(1_592_000, "那英&蔡健雅"),
                Chapter(2_943_000, "林俊杰&胡彦斌"),
                Chapter(3_877_500, "单依纯"),
            ),
            BiliSubtitles.chapters(JSONObject(playerData)),
        )
    }

    @Test fun biliWithoutViewPointsHasNoChapters() {
        assertEquals(emptyList<Chapter>(), BiliSubtitles.chapters(JSONObject("""{"subtitle":{}}""")))
        assertEquals(emptyList<Chapter>(), BiliSubtitles.chapters(JSONObject("""{"view_points":null}""")))
        assertEquals(emptyList<Chapter>(), BiliSubtitles.chapters(null))
    }

    @Test fun cleanSortsAndDropsBadChapters() {
        val raw = listOf(
            Chapter(60_000, " Middle "),
            Chapter(0, "Intro"),
            Chapter(60_000, "Same start"),
            Chapter(30_000, "   "),
            Chapter(120_000, "At the end"),
            Chapter(500_000, "Past the end"),
        )
        assertEquals(listOf(Chapter(0, "Intro"), Chapter(60_000, "Middle")), cleanChapters(raw, 120_000))
    }

    @Test fun cleanKeepsAllWhenDurationUnknown() {
        val raw = listOf(Chapter(500_000, "B"), Chapter(0, "A"))
        assertEquals(listOf(Chapter(0, "A"), Chapter(500_000, "B")), cleanChapters(raw, 0))
    }

    @Test fun oneChapterIsNoChapters() {
        assertEquals(emptyList<Chapter>(), cleanChapters(listOf(Chapter(0, "Only")), 100_000))
        assertEquals(emptyList<Chapter>(), cleanChapters(listOf(Chapter(0, "A"), Chapter(0, "B")), 100_000))
        assertEquals(emptyList<Chapter>(), cleanChapters(emptyList(), 100_000))
    }

    @Test fun chapterAtBoundaries() {
        val chapters = listOf(Chapter(10_000, "A"), Chapter(60_000, "B"), Chapter(120_000, "C"))
        assertEquals(-1, chapterAt(chapters, 0))
        assertEquals(-1, chapterAt(chapters, 9_999))
        assertEquals(0, chapterAt(chapters, 10_000))
        assertEquals(0, chapterAt(chapters, 59_999))
        assertEquals(1, chapterAt(chapters, 60_000))
        assertEquals(2, chapterAt(chapters, 120_000))
        assertEquals(2, chapterAt(chapters, 10_000_000))
        assertEquals(-1, chapterAt(emptyList(), 5_000))
    }
}
