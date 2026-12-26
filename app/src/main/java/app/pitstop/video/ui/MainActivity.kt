package app.pitstop.video.ui

import app.pitstop.video.player.VideoFit
import kotlinx.coroutines.flow.first
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import android.Manifest
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import app.pitstop.video.core.Settings
import app.pitstop.video.player.PlaybackService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LocalStrings
import app.pitstop.video.core.Strings
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.pitstop.video.AppGraph
import app.pitstop.video.graph

val LocalAppGraph = androidx.compose.runtime.staticCompositionLocalOf<AppGraph> { error("LocalAppGraph not provided") }

/**
 * The app's screen. The phone opens [MainActivity]; Android Auto opens [CarDisplayActivity] on the car
 * screen (parked app). Both can be open at once: they share the player, queue and playlists, the car
 * one shows the video and the phone one acts as a remote.
 */
open class MainActivity : ComponentActivity() {
    /** True for the instance Android Auto shows on the car display. */
    protected open val carInstance = false
    private val inPip = mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val fullscreen = mutableStateOf(false)

    /**
     * Everything sized in dp / sp scales with the screen ([UiScale]): same proportions on every phone.
     * Done through the configuration's density, so dialogs, menus and the player's own (View) controls
     * scale too, not only the Compose pages.
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        val config = newBase.resources.configuration
        val k = UiScale.factor(config.smallestScreenWidthDp)
        if (k != 1f) applyOverrideConfiguration(
            android.content.res.Configuration().apply {
                // Only the density: sizes in dp follow from it, and rotating (handled here, not by
                // recreating the activity) keeps updating the screen's width and height.
                densityDpi = (newBase.resources.displayMetrics.densityDpi * k).toInt()
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The app was still running without a screen: straight back to where the user was.
        val returning = UiMemory.state != null
        setContent {
            val language by I18n.language.collectAsState()
            CompositionLocalProvider(LocalStrings provides I18n.forLanguage(language), LocalCarInstance provides carInstance, LocalAppGraph provides graph) {
            PitstopTheme {
                androidx.compose.foundation.layout.Box {
                    AppRoot(
                        graph = graph,
                        inPip = inPip.value,
                        fullscreen = fullscreen.value,
                        onFullscreenChange = ::setFullscreen,
                    )
                    // Cold start only (not on rotation / return from background / car display).
                    if (savedInstanceState == null && !returning && !inPip.value && !carInstance) OpeningScreen()
                }
            }
            }
        }
        // Android 13+: without notification permission the playback notification never shows, and then the
        // system doesn't keep the app as a foreground media service: in the background it is treated as a
        // cached app and frozen within seconds, so music stopped. Ask once, the first time something plays.
        if (Build.VERSION.SDK_INT >= 33 && !carInstance) {
            lifecycleScope.launch {
                graph.hub.state.map { it.isPlaying }.first { it }
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                    Settings.takeNotificationAsk()
                ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Full screen moving on to a video of the other shape (a Short after a film) turns with it.
        if (!carInstance) lifecycleScope.launch {
            graph.hub.state.map { VideoFit.isPortrait(it.videoAspect) }.distinctUntilChanged().collect {
                if (fullscreen.value) requestedOrientation = fullscreenOrientation(graph.hub.state.value.videoAspect)
            }
        }
        // Android 12+: swipe home while a video plays -> smooth automatic picture-in-picture.
        if (Build.VERSION.SDK_INT >= 31) {
            lifecycleScope.launch {
                // Songs keep playing in the background: a picture-in-picture window would only show a cover.
                graph.hub.state.map { (it.isPlaying && !it.isMusic && !it.carActive && !it.onCarDisplay && !carInstance) to it.videoAspect }
                    .distinctUntilChanged().collect { (auto, aspect) ->
                        runCatching {
                            // The window takes the video's shape (an upright clip gets an upright window).
                            setPictureInPictureParams(
                                PictureInPictureParams.Builder().setAspectRatio(pipRatio(aspect))
                                    .setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true).build()
                            )
                        }
                    }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (graph.inCarDevice) graph.driving.startPhoneGps("device")
        if (carInstance) {
            // The parked-only lock applies here too, on top of Android Auto's own block while driving.
            carStarted++
            graph.hub.setOnCarDisplay(true)
            graph.driving.startPhoneGps("parked")
        } else phoneStarted++
        graph.hub.setPhoneOpen(phoneStarted > 0 && !graph.inCarDevice)
        // The media session service gives background playback, notification and lock-screen controls.
        PlaybackService.start(this)
        graph.hub.setPhoneBackground(false)
    }

    override fun onStop() {
        // Counted, not flagged: when Android replaces a window (task cleared, activity recreated), the old
        // one stops after the new one started, and must not mark the app as hidden.
        if (carInstance) {
            graph.driving.stopPhoneGps("parked")
            carStarted = (carStarted - 1).coerceAtLeast(0)
            if (carStarted == 0) graph.hub.setOnCarDisplay(false)
        } else phoneStarted = (phoneStarted - 1).coerceAtLeast(0)
        if (!isChangingConfigurations) graph.hub.setPhoneOpen(phoneStarted > 0 && !graph.inCarDevice)
        // Another window of the app (car or phone, or this one's replacement) still shows: leave playback alone.
        val otherVisible = phoneStarted > 0 || graph.hub.state.value.onCarDisplay
        if (!otherVisible) {
            graph.driving.stopPhoneGps("device")
            graph.flushStores()
        }
        if (!isChangingConfigurations && !graph.hub.state.value.carActive && !otherVisible) {
            // Screen off / another app: keep the sound (picture paused to save data) or pause.
            if (Settings.backgroundPlay.value) graph.hub.setPhoneBackground(true) else graph.hub.player.pause()
        }
        super.onStop()
    }

    private fun pipRatio(aspect: Float?): Rational = VideoFit.pip(aspect).let { (w, h) -> Rational(w, h) }

    /** Full screen turns sideways for a wide picture and stays upright for a tall one (Shorts, phone clips). */
    private fun fullscreenOrientation(aspect: Float?): Int =
        if (VideoFit.isPortrait(aspect)) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    /** Phone full-screen: the video's orientation + hidden system bars. */
    private fun setFullscreen(on: Boolean) {
        fullscreen.value = on
        requestedOrientation = if (on) fullscreenOrientation(graph.hub.state.value.videoAspect) else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Leaving the app while a video plays on the phone shrinks it into picture-in-picture. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val s = graph.hub.state.value
        if (Build.VERSION.SDK_INT < 31 && graph.hub.player.isPlaying && !s.isMusic && !s.carActive && !s.onCarDisplay && !carInstance) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(pipRatio(s.videoAspect)).build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        if (isInPictureInPictureMode && fullscreen.value) setFullscreen(false)
    }

    private companion object {
        /** Phone / car instances between onStart and onStop (two briefly while one replaces the other). */
        var phoneStarted = 0
        var carStarted = 0
    }
}

/** The instance Android Auto shows on the car screen while parked (see the manifest). */
class CarDisplayActivity : MainActivity() {
    override val carInstance = true
}
