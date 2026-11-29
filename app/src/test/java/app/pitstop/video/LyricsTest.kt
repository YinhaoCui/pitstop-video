package app.pitstop.video

import app.pitstop.video.core.Karaoke
import app.pitstop.video.core.LyricLine
import app.pitstop.video.core.LyricWord
import app.pitstop.video.core.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test fun lrcReadsStampsRepeatsOffsetAndSkipsJsonCredits() {
        val lrc = """
            {"t":0,"c":[{"tx":"作词: "},{"tx":"周杰伦"}]}
            [ti:晴天]
            [offset:500]
            [00:29.95]故事的小黄花
            [00:33.38][01:40.00]从出生那年就飘着
            [00:36.87]
        """.trimIndent()
        val lines = LyricsParser.lrc(lrc)
        assertEquals(listOf(29_450L, 32_880L, 36_370L, 99_500L), lines.map { it.startMs })
        assertEquals("故事的小黄花", lines[0].text)
        assertEquals("", lines[2].text)
        assertEquals("从出生那年就飘着", lines[3].text)
    }

    @Test fun enhancedLrcHasWords() {
        val l = LyricsParser.lrc("[00:01.00]<00:01.00>Hello <00:01.50>world")[0]
        assertEquals("Hello world", l.text)
        assertEquals(listOf(LyricWord(1_000, "Hello "), LyricWord(1_500, "world")), l.words)
    }

    @Test fun lyricsFileReadsLinesAndWords() {
        val yaml = """
            version: '1.0'
            metadata:
              title: Yesterday
            lines:
            - text: Yesterday, all my troubles
              start_ms: 4620
              end_ms: 11266
              words:
              - text: 'Yesterday, '
                start_ms: 4620
              - text: 'all '
                start_ms: 7895
              - text: troubles
                start_ms: 8478
            - text: Now it's here
              start_ms: 13470
              end_ms: 16466
              words:
              - text: 'it''s '
                start_ms: 13717
        """.trimIndent()
        val lines = LyricsParser.lyricsFile(yaml)
        assertEquals(2, lines.size)
        assertEquals(LyricLine(4620, "Yesterday, all my troubles", 11266, listOf(
            LyricWord(4620, "Yesterday, "), LyricWord(7895, "all "), LyricWord(8478, "troubles"),
        )), lines[0])
        assertEquals("it's ", lines[1].words.single().text)
    }

    @Test fun translationJoinsByStamp() {
        val lines = LyricsParser.withTranslation(
            LyricsParser.lrc("[00:01.00]Hello\n[00:03.00]World"),
            LyricsParser.lrc("[00:01.00]你好\n[00:03.00]"),
        )
        assertEquals(listOf("你好", null), lines.map { it.translation })
    }

    @Test fun singableDropsCreditsAndBreaksAndEndsBeforeTheNextLine() {
        val lines = Karaoke.singable(LyricsParser.lrc("[00:00.00]作词：周杰伦\n[00:10.00]你好\n[00:12.00]\n[00:30.00]再见"))
        assertEquals(listOf("你好", "再见"), lines.map { it.text })
        // Two CJK characters fit well inside the 2 s before the break.
        assertTrue(lines[0].endMs!! in 10_300..11_840)
    }

    @Test fun queryGuessesSongAndSingerFromVideoTitles() {
        fun g(t: String, a: String?) = app.pitstop.video.lyrics.LyricsQuery.guess(t, a, null).let { it.title to it.artists }
        assertEquals("稻香" to listOf("周杰伦"), g("【MV】周杰伦 - 稻香 官方高清", "周杰伦"))
        assertEquals("稻香" to listOf("周杰伦", "某UP主"), g("周杰伦《稻香》完整版", "某UP主"))
        assertEquals("Shape of You" to listOf("Ed Sheeran"), g("Ed Sheeran - Shape of You [Official Video]", "Ed Sheeran"))
        assertEquals("晴天" to listOf("周杰伦"), g("晴天 - 周杰伦", "周杰伦"))
        assertEquals("Yesterday" to listOf("The Beatles"), g("Yesterday (Remastered 2009)", "The Beatles"))
    }

    @Test fun frameWipesLineTimedAndWordTimedLines() {
        val lines = listOf(LyricLine(1_000, "abcd", endMs = 3_000), LyricLine(5_000, "xy", endMs = 6_000))
        assertEquals(Karaoke.Frame(0, 0f), Karaoke.frame(lines, 0))
        assertEquals(0.5f, Karaoke.frame(lines, 2_000).fraction, 0.001f)
        assertEquals(Karaoke.Frame(0, 1f), Karaoke.frame(lines, 4_000))
        assertEquals(1, Karaoke.frame(lines, 5_100).index)

        val worded = LyricLine(0, "aa bbbbbb", endMs = 4_000, words = listOf(LyricWord(0, "aa "), LyricWord(1_000, "bbbbbb")))
        // First word (3 of 9 characters) done at 1 s; half of the second at 2.5 s.
        assertEquals(3f / 9, Karaoke.fraction(worded, 1_000), 0.001f)
        assertEquals((3 + 3f) / 9, Karaoke.fraction(worded, 2_500), 0.001f)
    }
}
