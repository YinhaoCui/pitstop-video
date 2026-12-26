package app.pitstop.video.player

/** Pure stream-picking rules, kept free of Android / NewPipe types so they are unit-testable. */
object StreamSelector {

    data class VideoTrack(
        val url: String,
        val height: Int,
        /** "avc", "hevc", "av1", "vp9" ... */
        val codec: String,
        val bandwidth: Long = 0,
        val width: Int = 0,
    ) {
        /**
         * The "p" of the resolution: the picture's short side, so an upright 1080x1920 clip is 1080p like a
         * 1920x1080 one. By its height alone it would pass for 1920p and lose to its 480p version.
         */
        val lines: Int get() = if (width > 0 && height > 0) minOf(width, height) else height
    }

    data class AudioTrack(
        val url: String,
        val bandwidth: Long,
        val codec: String = "",
        /** BCP 47 language tag of a video with several audio tracks (dubs), when known. */
        val language: String? = null,
        /** True for the original track, false for a dubbed / described / secondary one, null when unknown. */
        val original: Boolean? = null,
    )

    /** Known video codecs in preference order: AVC plays everywhere, HEVC/AV1 are hardware-decoded on recent phones. */
    enum class VideoCodec(val rank: Int, val mime: String) {
        AVC(0, "video/avc"),
        HEVC(1, "video/hevc"),
        AV1(2, "video/av01"),
        VP9(3, "video/x-vnd.on2.vp9"),
    }

    fun classifyCodec(codec: String): VideoCodec? = when {
        codec.startsWith("avc") -> VideoCodec.AVC
        codec.startsWith("hev") || codec.startsWith("hvc") -> VideoCodec.HEVC
        codec.startsWith("av01") || codec == "av1" -> VideoCodec.AV1
        codec.startsWith("vp9") || codec.startsWith("vp09") -> VideoCodec.VP9
        else -> null
    }

    private fun codecRank(codec: String): Int = classifyCodec(codec)?.rank ?: 4

    /**
     * Highest resolution not above [maxHeight] (falls back to the smallest one), best codec within it.
     * Tracks the device can't decode ([supported] false) are dropped first, unless nothing is left.
     */
    fun pickVideo(
        tracks: List<VideoTrack>,
        maxHeight: Int = 1080,
        supported: (VideoTrack) -> Boolean = { true },
    ): VideoTrack? {
        if (tracks.isEmpty()) return null
        val playable = tracks.filter(supported)
        if (playable.isNotEmpty() && playable.size < tracks.size) return pickVideo(playable, maxHeight)
        val allowed = tracks.filter { it.lines in 1..maxHeight }
        val pool = allowed.ifEmpty { listOf(tracks.minBy { it.lines }) }
        val best = pool.maxOf { it.lines }
        return pool.filter { it.lines == best }
            .sortedWith(compareBy<VideoTrack> { codecRank(it.codec) }.thenByDescending { it.bandwidth })
            .first()
    }

    /**
     * With several audio tracks (dubs) the original one, else one in [language] (the device's), else
     * any. Among those, prefer AAC (mp4a) for compatibility, then highest bitrate. With
     * [maxBandwidth] (bits/s, data saver) the best track not above it wins; if every track is above
     * it, the smallest one.
     */
    fun pickAudio(tracks: List<AudioTrack>, maxBandwidth: Long = Long.MAX_VALUE, language: String? = null): AudioTrack? {
        val pool = preferredAudio(tracks, language)
        val allowed = pool.filter { it.bandwidth <= maxBandwidth }
        if (allowed.isEmpty()) return pool.minByOrNull { it.bandwidth }
        return allowed.sortedWith(
            compareBy<AudioTrack> { if (it.codec.startsWith("mp4a") || it.codec.isEmpty()) 0 else 1 }
                .thenByDescending { it.bandwidth }
        ).firstOrNull()
    }

    /** Of several audio tracks (dubs): the original ones, else those in [language], else all, in order. */
    fun preferredAudio(tracks: List<AudioTrack>, language: String?): List<AudioTrack> {
        val wanted = language?.let(::primaryLanguage)
        return tracks.filter { it.original == true }.ifEmpty {
            tracks.filter { wanted != null && it.language?.let(::primaryLanguage) == wanted }
        }.ifEmpty { tracks }
    }

    private fun primaryLanguage(tag: String) = tag.substringBefore('-').substringBefore('_').lowercase()

    /** Bilibili quality id -> nominal height. */
    fun biliQnHeight(qn: Int): Int = when (qn) {
        6 -> 240; 16 -> 360; 32 -> 480; 64, 74 -> 720; 80, 112, 116 -> 1080
        120 -> 2160; 125, 126, 127 -> 2160
        else -> 0
    }

    fun biliCodec(codecId: Int): String = when (codecId) {
        7 -> "avc"; 12 -> "hevc"; 13 -> "av1"; else -> "unknown"
    }
}
