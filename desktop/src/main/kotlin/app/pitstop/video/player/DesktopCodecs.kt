package app.pitstop.video.player

import app.pitstop.video.core.StreamPolicy

/** Desktop replacement for the phone's MediaCodec query: VLC decodes every codec the sources offer. */
object DeviceCodecs {
    fun canPlay(track: StreamSelector.VideoTrack): Boolean =
        !(StreamPolicy.safe && !track.codec.startsWith("avc"))
}
