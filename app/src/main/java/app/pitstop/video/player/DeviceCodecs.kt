package app.pitstop.video.player

import android.media.MediaCodecList
import app.pitstop.video.core.StreamPolicy

/** Asks the device which video codecs / sizes it can actually decode. */
object DeviceCodecs {
    private val decoders by lazy {
        runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }
            .getOrDefault(emptyList())
    }

    /** Use as StreamSelector's `supported` predicate. Unknown codecs are allowed. */
    fun canPlay(track: StreamSelector.VideoTrack): Boolean {
        // Downloads want AVC too: it merges with the AAC sound into an MP4 that plays everywhere.
        if ((StreamPolicy.safe || StreamPolicy.downloading) && !track.codec.startsWith("avc")) return false
        val mime = StreamSelector.classifyCodec(track.codec)?.mime ?: return !StreamPolicy.safe
        if (decoders.isEmpty()) return true
        val h = track.height.coerceAtLeast(1)
        val w = if (track.width > 0) track.width else h * 16 / 9
        return decoders.any { info ->
            info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && runCatching {
                val caps = info.getCapabilitiesForType(mime).videoCapabilities
                caps == null || caps.isSizeSupported(w, h) || caps.isSizeSupported(h, w)
            }.getOrDefault(false)
        }
    }
}
