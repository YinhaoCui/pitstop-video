package app.pitstop.video.core

/** One sung word (or syllable / character group) and when it starts. */
data class LyricWord(val startMs: Long, val text: String)

/**
 * One line of timed lyrics. [endMs] is when the singing ends (known from word-timed lyrics; else
 * estimated, see [Karaoke]). [words] is empty for line-timed lyrics. [translation] is shown under it.
 */
data class LyricLine(
    val startMs: Long,
    val text: String,
    val endMs: Long? = null,
    val words: List<LyricWord> = emptyList(),
    val translation: String? = null,
)

data class Lyrics(val lines: List<LyricLine>, val wordTimed: Boolean = lines.any { it.words.isNotEmpty() })

/** Parsers for the timed lyric formats the lyric services send. Pure, unit-tested. */
object LyricsParser {
    private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TIME = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val OFFSET = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    private fun ms(m: MatchResult): Long {
        val (min, sec, frac) = m.destructured
        val f = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
        return min.toLong() * 60_000 + sec.toLong() * 1_000 + f
    }

    /**
     * LRC: `[mm:ss.xx]text`, several stamps on one line, `[offset:±ms]`, and enhanced LRC word stamps
     * `<mm:ss.xx>word`. Lines without a stamp (tags, NetEase's JSON credit lines) are skipped; empty
     * lines are kept, as breaks that end the line before them.
     */
    fun lrc(text: String): List<LyricLine> {
        val offset = OFFSET.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = mutableListOf<LyricLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (!line.startsWith("[")) continue
            val stamps = mutableListOf<Long>()
            var rest = line
            while (true) {
                val m = TIME.matchAt(rest, 0) ?: break
                stamps += ms(m)
                rest = rest.substring(m.range.last + 1)
            }
            if (stamps.isEmpty()) continue
            val words = WORD_TIME.findAll(rest).toList().let { marks ->
                marks.mapIndexed { i, m ->
                    val end = if (i + 1 < marks.size) marks[i + 1].range.first else rest.length
                    LyricWord(ms(m) - offset, rest.substring(m.range.last + 1, end))
                }.filter { it.text.isNotEmpty() }
            }
            val plain = WORD_TIME.replace(rest, "").trim()
            for (t in stamps) {
                val start = (t - offset).coerceAtLeast(0)
                // Word stamps belong to the first stamp's singing; repeated choruses get line timing.
                out += LyricLine(start, plain, words = if (t == stamps.first()) words else emptyList())
            }
        }
        return out.sortedBy { it.startMs }
    }

    /**
     * LRCLIB's "lyricsfile" (a small YAML document): `lines:` of `text`, `start_ms`, `end_ms` and
     * `words:` (`text`, `start_ms`). Only that shape is read.
     */
    fun lyricsFile(text: String): List<LyricLine> {
        // Entries are flat maps; a "- " item starts a new line entry (at the line list's indent) or a
        // new word (deeper). Collected as key/value maps, then turned into lines.
        class Entry(val fields: MutableMap<String, String> = mutableMapOf(), val words: MutableList<MutableMap<String, String>> = mutableListOf())
        val entries = mutableListOf<Entry>()
        var inLines = false
        var lineIndent = -1
        for (raw in text.lineSequence()) {
            if (raw.isBlank()) continue
            val indent = raw.length - raw.trimStart().length
            val t = raw.trim()
            val item = t.startsWith("- ")
            if (!item && indent == 0) { inLines = t == "lines:"; lineIndent = -1; continue }
            if (!inLines) continue
            if (item && (lineIndent < 0 || indent == lineIndent)) {
                lineIndent = indent
                entries += Entry()
            }
            val e = entries.lastOrNull() ?: continue
            val body = if (item) t.removePrefix("- ") else t
            val key = body.substringBefore(':').trim()
            val value = yamlString(body.substringAfter(':', "").trim())
            when {
                item && indent > lineIndent -> e.words += mutableMapOf(key to value)
                indent > lineIndent + 2 && e.words.isNotEmpty() -> e.words.last()[key] = value
                key != "words" -> e.fields[key] = value
            }
        }
        return entries.mapNotNull { e ->
            val start = e.fields["start_ms"]?.toLongOrNull() ?: return@mapNotNull null
            LyricLine(
                startMs = start,
                text = e.fields["text"].orEmpty().trim(),
                endMs = e.fields["end_ms"]?.toLongOrNull(),
                words = e.words.mapNotNull { w -> w["start_ms"]?.toLongOrNull()?.let { LyricWord(it, w["text"].orEmpty()) } },
            )
        }.sortedBy { it.startMs }
    }

    private fun yamlString(v: String): String = when {
        v.length >= 2 && v.startsWith("'") && v.endsWith("'") -> v.substring(1, v.length - 1).replace("''", "'")
        v.length >= 2 && v.startsWith("\"") && v.endsWith("\"") -> v.substring(1, v.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        else -> v
    }

    /** Adds [translation] lines (same stamps, e.g. NetEase's tlyric) under the matching lines. */
    fun withTranslation(lines: List<LyricLine>, translation: List<LyricLine>): List<LyricLine> {
        val nonBlank = translation.filter { it.text.isNotBlank() }
        if (nonBlank.isEmpty()) return lines
        val byTime = nonBlank.associateBy { it.startMs }
        var j = 0
        return lines.map { l ->
            val exact = byTime[l.startMs]
            val tr = exact ?: run {
                while (j < nonBlank.size && nonBlank[j].startMs < l.startMs - 50) j++
                var k = j
                var match: LyricLine? = null
                while (k < nonBlank.size && nonBlank[k].startMs <= l.startMs + 50) {
                    match = nonBlank[k]
                    break
                }
                match
            }
            if (tr != null && tr.text != l.text) l.copy(translation = tr.text) else l
        }
    }
}

/**
 * KTV timing: which line is being sung and how much of it ([fraction] 0..1, the colour wipe). Word-
 * timed lyrics wipe word by word; line-timed ones over an estimate of how long the line takes to sing.
 */
object Karaoke {
    data class Frame(
        /** The line being sung (or about to be, before the first): -1 when there are no lines. */
        val index: Int,
        /** How much of it has been sung. */
        val fraction: Float,
    )

    /** The sung lines, without empty breaks and credit lines (作词 / 作曲 / 编曲 ...). */
    fun singable(lines: List<LyricLine>): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        lines.forEachIndexed { i, l ->
            if (l.text.isBlank()) return@forEachIndexed
            if (isCredit(l.text)) return@forEachIndexed
            // Where the singing of this line ends: its own end, else the next line (or break).
            val next = lines.getOrNull(i + 1)?.startMs
            out += l.copy(endMs = l.endMs ?: estimateEnd(l, next))
        }
        return out
    }

    private val CREDIT = Regex("""^\s*(作词|作曲|编曲|制作人|和声|混音|母带|录音|监制|出品|词|曲|lyrics?|composer|arranger|producer)\s*[:：]""", RegexOption.IGNORE_CASE)
    fun isCredit(text: String) = CREDIT.containsMatchIn(text)

    private val WHITESPACE = Regex("\\s+")

    /** A line-timed line is sung over most of the gap to the next one, but not across a long instrumental break. */
    private fun estimateEnd(l: LyricLine, next: Long?): Long {
        val cjk = l.text.count { Character.UnicodeScript.of(it.code) in CJK_SCRIPTS }
        val latinWords = l.text.split(WHITESPACE).count { w -> w.any { it.isLetterOrDigit() && Character.UnicodeScript.of(it.code) !in CJK_SCRIPTS } }
        val guess = (cjk * 420L + latinWords * 520L).coerceIn(1_200, 12_000)
        val gap = next?.let { it - l.startMs } ?: guess
        return l.startMs + minOf(guess, (gap * 0.92).toLong()).coerceAtLeast(300)
    }

    private val CJK_SCRIPTS = setOf(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL,
    )

    /** Where [positionMs] is in [lines] (from [singable]). */
    fun frame(lines: List<LyricLine>, positionMs: Long): Frame {
        if (lines.isEmpty()) return Frame(-1, 0f)
        var lo = 0
        var hi = lines.lastIndex
        var i = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                i = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (i < 0) return Frame(0, 0f)
        return Frame(i, fraction(lines[i], positionMs))
    }

    /** How much of [line] is sung at [positionMs]; by characters, so a long word takes longer. */
    fun fraction(line: LyricLine, positionMs: Long): Float {
        val end = line.endMs ?: return 0f
        if (positionMs >= end) return 1f
        if (positionMs <= line.startMs) return 0f
        val words = line.words
        if (words.isEmpty()) return ((positionMs - line.startMs).toFloat() / (end - line.startMs)).coerceIn(0f, 1f)
        val total = words.sumOf { it.text.length }.coerceAtLeast(1)
        var done = 0
        for ((k, w) in words.withIndex()) {
            val wEnd = words.getOrNull(k + 1)?.startMs ?: end
            if (positionMs < w.startMs) break
            if (positionMs >= wEnd) { done += w.text.length; continue }
            val f = (positionMs - w.startMs).toFloat() / (wEnd - w.startMs).coerceAtLeast(1)
            return ((done + f * w.text.length) / total).coerceIn(0f, 1f)
        }
        return (done.toFloat() / total).coerceIn(0f, 1f)
    }
}
