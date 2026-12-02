import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin { jvmToolchain(21) }

/**
 * Google Drive sign-in on the desktop needs a "Desktop app" OAuth client and a browser API key (for
 * Google's picker) from the pitstop-video Cloud project. They come from local.properties, -P or the
 * environment and are written into a resource; without them Drive sign-in shows "not set up".
 */
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun setting(name: String, env: String): String =
    (findProperty(name) ?: localProps.getProperty(name) ?: System.getenv(env) ?: "").toString()
val googleConfig = tasks.register("googleConfig") {
    val out = layout.buildDirectory.dir("generated/google")
    val values = mapOf(
        "clientId" to setting("pitstop.desktopClientId", "PITSTOP_DESKTOP_CLIENT_ID"),
        "clientSecret" to setting("pitstop.desktopClientSecret", "PITSTOP_DESKTOP_CLIENT_SECRET"),
        "apiKey" to setting("pitstop.pickerApiKey", "PITSTOP_PICKER_API_KEY"),
        // The Cloud project number: Google's picker grants drive.file access to this app.
        "appId" to setting("pitstop.googleProjectNumber", "PITSTOP_GOOGLE_PROJECT_NUMBER").ifEmpty { "875564077132" },
    )
    inputs.properties(values)
    outputs.dir(out)
    doLast {
        val f = out.get().file("pitstop-google.properties").asFile
        f.parentFile.mkdirs()
        f.writeText(values.entries.joinToString("\n") { (k, v) -> "$k=$v" })
    }
}
sourceSets.main { resources.srcDir(googleConfig) }

/**
 * The desktop app compiles the phone app's platform code (sources, parsers, I18n, Settings) as is.
 * Only the files below are shared; Android-only parts (ExoPlayer, car screens, MediaStore, Drive,
 * downloads, updater) stay out. The few Android types the shared files touch are tiny JVM stand-ins
 * in src/main/kotlin/android.
 */
val shared = listOf(
    "bilibili/**", "importer/**", "live/**", "netease/**", "newpipe/**", "podcast/**", "radio/**", "youtube/**",
    "player/StreamSelector.kt", "player/QueueOps.kt", "player/MediaCacheKeys.kt", "player/VideoFit.kt", "download/DownloadNames.kt",
).map { "app/pitstop/video/$it" } + listOf("app/pitstop/video/core/**")

sourceSets.main {
    kotlin {
        srcDir("../app/src/main/java")
        include(
            "android/**", "app/pitstop/video/desktop/**", "app/pitstop/video/BuildConfig.kt",
            "app/pitstop/video/player/DesktopCodecs.kt", "app/pitstop/video/download/DesktopDownloadTask.kt",
        )
        include(shared)
        exclude("app/pitstop/video/core/GoogleAccount.kt", "app/pitstop/video/core/ThumbnailLoader.kt")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    implementation(libs.okhttp)
    implementation(libs.newpipe.extractor)
    implementation(libs.nanojson)
    implementation(libs.org.json)
    implementation(libs.zxing.core)
    implementation(libs.vlcj)
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "app.pitstop.video.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "Pitstop Video"
            // Installers need MAJOR > 0; the app itself reports the phone app's version.
            packageVersion = "1.0.0"
            description = "Pitstop Video for the desktop"
            modules("java.net.http", "jdk.httpserver", "java.naming")
            // Kept small: a music player shouldn't hold more memory than a browser tab. Serial GC and a
            // capped heap give memory back; class data sharing and one compiler thread cut startup cost.
            jvmArgs += listOf(
                "-Xms24m", "-Xmx320m", "-XX:+UseSerialGC", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=25",
                "-XX:MaxMetaspaceSize=160m", "-XX:ReservedCodeCacheSize=48m", "-XX:TieredStopAtLevel=1", "-Xss512k",
            )
            windows { menuGroup = "Pitstop Video"; upgradeUuid = "6f7c1a52-3d0b-4d8e-9a8f-2f6c6b1f0b7e" }
        }
    }
}

tasks.test { useJUnit() }
