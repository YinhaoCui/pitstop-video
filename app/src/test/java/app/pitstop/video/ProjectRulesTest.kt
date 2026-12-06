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
     * The next song is appended to ExoPlayer for gapless play; any function that changes the queue or the
     * repeat mode must take it out again (dropQueued / dropQueuedUnlessNext, or go through applyQueue / playAt).
     */
    @Test fun queueEditsDropTheGaplessSong() {
        val src = File(main, "player/PlaybackHub.kt").readText()
        val funStart = Regex("""(?m)^\s*(?:(?:private|internal|override|suspend)\s+)*fun\s+(\w+)""")
        val starts = funStart.findAll(src).toList()
        val edits = Regex("""copy\([^)]*\b(queue|repeat)\s*=""")
        val handled = Regex("""\b(dropQueued|dropQueuedUnlessNext|applyQueue|playAt|stopAll)\s*\(""")
        // A function that returns when something is playing never has a gapless song to drop (e.g. restore).
        val onlyWhenIdle = Regex("""current\s*!=\s*null[^\n]*\breturn\b""")
        val bad = starts.mapIndexedNotNull { i, m ->
            val body = src.substring(m.range.last + 1, starts.getOrNull(i + 1)?.range?.first ?: src.length)
            val name = m.groupValues[1]
            name.takeIf { edits.containsMatchIn(body) && !handled.containsMatchIn(body) && !onlyWhenIdle.containsMatchIn(body) }
        }
        assertTrue("PlaybackHub functions edit queue/repeat without dropping the gapless song: $bad", bad.isEmpty())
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
