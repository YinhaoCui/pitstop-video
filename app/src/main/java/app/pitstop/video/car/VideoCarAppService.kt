package app.pitstop.video.car

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.CarToast
import app.pitstop.video.core.I18n
import app.pitstop.video.core.Settings
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.AppManager
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.Speed
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.pitstop.video.graph

class VideoCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }

    override fun onCreateSession(): Session = VideoSession()
}

/** Counts car sessions (one per connection to the car), so the phone can show its safety reminder once each time. */
object CarConnections {
    val count = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Car sessions open right now; while one is, the media service stays in the foreground. */
    val open = kotlinx.coroutines.flow.MutableStateFlow(0)
}

class VideoSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val graph = carContext.graph
        val hub = graph.hub
        val renderer = CarVideoRenderer(carContext, hub)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)

        val speedListener = OnCarDataAvailableListener<Speed> { speed ->
            val v = speed.rawSpeedMetersPerSecond
            if (v.status == CarValue.STATUS_SUCCESS) v.value?.let { graph.driving.onCarSpeed(Math.abs(it)) }
        }
        val carInfo = runCatching { carContext.getCarService(CarHardwareManager::class.java).carInfo }.getOrNull()

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                runCatching { carInfo?.addSpeedListener(ContextCompat.getMainExecutor(carContext), speedListener) }
                graph.driving.startPhoneGps("car")
                // Media session: steering-wheel / Bluetooth buttons and keeping the process alive.
                app.pitstop.video.player.PlaybackService.start(carContext)
                // Safety reminder on connecting: on the car screen here, and on the phone if the app is open.
                CarToast.makeText(carContext, I18n.s.driveSafely, CarToast.LENGTH_LONG).show()
                CarConnections.count.value++
                CarConnections.open.value++
            }

            override fun onStart(owner: LifecycleOwner) {
                hub.setCarBackground(false)
                // While the app is in front on the car screen Android lets it start the foreground service;
                // once another app is in front it may not, so make sure the service runs now.
                app.pitstop.video.player.PlaybackService.start(carContext)
            }

            // Leaving the app on the car screen (opening Maps, Phone, ...) keeps the sound playing (the
            // picture stops, nothing shows it) and it is controlled from the car's media card. With
            // background playback off, a video pauses instead; music always keeps playing.
            override fun onStop(owner: LifecycleOwner) {
                if (Settings.backgroundPlay.value || hub.state.value.isMusic) hub.setCarBackground(true)
                else hub.player.pause()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                CarConnections.open.value = (CarConnections.open.value - 1).coerceAtLeast(0)
                hub.player.pause()
                runCatching { carInfo?.removeSpeedListener(speedListener) }
                graph.driving.stopPhoneGps("car")
                renderer.release()
            }
        })
        return PlayerScreen(carContext, hub)
    }
}
