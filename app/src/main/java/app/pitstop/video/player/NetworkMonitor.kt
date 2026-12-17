package app.pitstop.video.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.pitstop.video.core.QualityLadder
import app.pitstop.video.core.StreamPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Watches the active network for [PlaybackHub]: tracks online / metered state and notifies when the
 * underlying network changes (e.g., phone hotspot -> Wi-Fi) so quality caps and stall counters reset.
 */
internal class NetworkMonitor(
    context: Context,
    private val onNetworkSwitched: () -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** Mobile data / hotspot (pay-per-byte) vs. Wi-Fi: picks which quality setting applies. */
    private val _metered = MutableStateFlow(connectivity?.isActiveNetworkMetered ?: false)
        .also { StreamPolicy.metered = it.value }
    val metered: StateFlow<Boolean> = _metered.asStateFlow()

    init {
        runCatching {
            connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var current: Network? = null

                override fun onAvailable(network: Network) {
                    val switched = current != null && current != network
                    current = network
                    _online.value = true
                    if (switched) {
                        StreamPolicy.capHeight = QualityLadder.steps.first()
                        onNetworkSwitched()
                    }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    _metered.value = isMetered
                    StreamPolicy.metered = isMetered
                }

                override fun onLost(network: Network) {
                    if (network == current) _online.value = false
                }
            })
        }
    }
}
