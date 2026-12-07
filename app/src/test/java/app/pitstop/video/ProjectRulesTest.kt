package app.pitstop.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Project rules that used to be prose in CLAUDE.md, checked against the sources instead.
 * Unit tests run with the module (app/) as working directory.
 */
class ProjectRulesTest {
    private val main = File("src/main/java/app/pitstop/video")
    private fun kt(dir: File = main) = dir.walk().filter { it.isFile && it.extension == "kt" }.toList()
    private fun rel(f: File) = f.relativeTo(main).invariantSeparatorsPath

    /** PlaybackHub owns the only ExoPlayer; phone and car only attach their surface. */
    @Test fun onlyPlaybackHubBuildsAPlayer() {
        val builders = kt().filter { "ExoPlayer.Builder" in it.readText() }.map(::rel)
        assertEquals(listOf("player/PlaybackHub.kt"), builders)
    }

    /**
     * The next song is appended to ExoPlayer for gapless play; a change of the queue or the repeat mode must
     * take it out again unless it still plays next. Every such change in player/ is made inside
     * PlaybackHub.editQueue { }, which rechecks the appended song (GaplessPreload.recheck, tested in GaplessPreloadTest).
     */
    @Test fun queueEditsDropTheGaplessSong() {
        val edits = Regex("""copy\([^)]*\b(queue|repeat)\s*=""")
        val editQueue = Regex("""\beditQueue\s*\{""")
        val bad = kt(File(main, "player")).flatMap { f ->
            val src = f.readText()
            val inside = editQueue.findAll(src).map { it.range.last..closingBrace(src, it.range.last) }.toList()
            edits.findAll(src).filter { e -> inside.none { e.range.first in it } }
                .map { e -> "${rel(f)}:${src.take(e.range.first).count { it == '\n' } + 1}" }.toList()
        }
        assertTrue("Queue / repeat changed outside editQueue { } (the gapless song isn't rechecked):\n" + bad.joinToString("\n"), bad.isEmpty())
        // The whole state is never replaced, which would get around the check above.
        val replaced = kt(File(main, "player")).filter { Regex("""_state\.value\s*=[^=]""").containsMatchIn(it.readText()) }.map(::rel)
        assertTrue("HubState replaced as a whole: $replaced", replaced.isEmpty())
        val hub = File(main, "player/PlaybackHub.kt").readText()
        val body = hub.substringAfter("private fun editQueue(", "").let { it.substring(0, closingBrace(it, it.indexOf('{').coerceAtLeast(0))) }
        assertTrue("editQueue must recheck the gapless song", Regex("""\bpreload\.recheck\(\)""").containsMatchIn(body))
    }

    /** Index of the brace that closes the one at [open]. */
    private fun closingBrace(src: String, open: Int): Int {
        var depth = 0
        for (i in open until src.length) {
            when (src[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return i
            }
        }
        return src.length
    }

    /** All user-visible text lives in core/I18n.kt (English + Simplified Chinese). */
    @Test fun noHardCodedUiStrings() {
        val call = Regex(
            """\b(Text|setTitle|setText|makeText|CarText\.create|contentDescription|placeholder|label|title|text)\s*[(=]\s*(?:[^"\n(]*,\s*)?"([^"\n]*)"""",
        )
        val cjk = Regex("""[一-鿿]""")
        val allowed = setOf("A") // the small / large "A" of the chat text-size buttons
        val bad = (kt(File(main, "ui")) + kt(File(main, "car"))).flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*")) return@mapIndexedNotNull null
                val literal = call.findAll(code).map { it.groupValues[2] }
                    .firstOrNull { s -> '$' !in s && s !in allowed && (s.count(Char::isLetter) >= 2 || cjk.containsMatchIn(s)) }
                literal?.let { "${rel(f)}:${i + 1}: \"$it\"" }
            }
        }
        assertTrue("Hard-coded UI text (put it in core/I18n.kt, use S.x / I18n.s.x):\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /**
     * The parked-only lock is mandatory: no setting may let video show on a car screen while moving.
     * Audio-only (picture hidden) is the only allowed alternative to pausing.
     */
    @Test fun noSettingUnlocksVideoWhileDriving() {
        val settings = File(main, "core/Settings.kt").readText()
        val names = Regex("""\bval\s+(\w*(?i:driv|moving|motion)\w*)""").findAll(settings).map { it.groupValues[1].removePrefix("_") }.toSet()
        assertEquals(setOf("audioOnlyWhileDriving"), names)
    }

    /** What real cars accept (README "Put it on the car screen"): car API 7+, parked flavor is a "game" with CAR_LAUNCHER. */
    @Test fun carManifestFacts() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val api = Regex("""minCarApiLevel"\s*android:value="(\d+)"""").find(manifest)?.groupValues?.get(1)?.toInt()
        assertTrue("minCarApiLevel must be >= 7, was $api", (api ?: 0) >= 7)
        val gradle = File("build.gradle.kts").readText()
        val parked = gradle.substringAfter("create(\"parked\")").substringBefore("create(\"nav\")")
        assertTrue("parked flavor must declare appCategory game (video is refused on real cars)", "manifestPlaceholders[\"appCategory\"] = \"game\"" in parked)
        assertTrue("parked flavor must give CarDisplayActivity CAR_LAUNCHER", "android.intent.category.CAR_LAUNCHER" in parked)
    }
}
