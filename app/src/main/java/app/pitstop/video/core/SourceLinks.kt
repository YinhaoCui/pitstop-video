package app.pitstop.video.core

/**
 * The page of an item on its own platform ("Open in YouTube" / "在 Bilibili 打开"): the video, song or
 * live room as the platform's site (or app, which handles the same links) shows it. Pure; unit-tested.
 * Null where there is no such page: local files, podcasts and radio (their links are the audio itself).
 */
object SourceLinks {
    fun webUrl(item: VideoItem): String? {
        val id = item.id
        if (id.isBlank()) return null
        return when (item.source) {
            SourceId.YOUTUBE -> youtube(id)
            // The same video ids; YouTube Music opens them as songs.
            SourceId.YT_MUSIC -> youtube(id)?.let { url -> videoId(url)?.let { "https://music.youtube.com/watch?v=$it" } ?: url }
            SourceId.BILIBILI, SourceId.BILI_MUSIC -> when {
                id.startsWith(COLLECTION_PREFIX) || !id.startsWith("BV") -> null
                else -> "https://www.bilibili.com/video/$id" + (item.part?.let { "?p=$it" } ?: "")
            }
            SourceId.BILI_LIVE -> id.takeIf { it.all(Char::isDigit) }?.let { "https://live.bilibili.com/$it" }
            SourceId.TWITCH -> id.takeIf { LOGIN.matches(it) }?.let { "https://www.twitch.tv/${it.lowercase()}" }
            SourceId.DOUYU -> id.takeIf { LOGIN.matches(it) }?.let { "https://www.douyu.com/$it" }
            SourceId.NETEASE -> when {
                id.startsWith(COLLECTION_PREFIX) -> id.removePrefix(COLLECTION_PREFIX).takeIf { it.all(Char::isDigit) }
                    ?.let { "https://music.163.com/playlist?id=$it" }
                id.all(Char::isDigit) -> "https://music.163.com/song?id=$id"
                else -> null
            }
            // NewPipe items carry their page URL as the id (playlists too, behind the collection prefix).
            SourceId.SOUNDCLOUD, SourceId.BANDCAMP, SourceId.PEERTUBE -> id.removePrefix(COLLECTION_PREFIX).takeIf(::isWeb)
            SourceId.GDRIVE -> id.removePrefix("gp:").takeIf { DRIVE_ID.matches(it) }?.let { "https://drive.google.com/file/d/$it/view" }
            SourceId.LOCAL, SourceId.LOCAL_MUSIC, SourceId.PODCASTS, SourceId.RADIO -> null
        }
    }

    private fun youtube(id: String): String? = when {
        isWeb(id) -> id
        // A bare video id.
        VIDEO_ID.matches(id) -> "https://www.youtube.com/watch?v=$id"
        else -> null
    }

    private fun videoId(url: String): String? = Regex("[?&]v=([\\w-]{6,})").find(url)?.groupValues?.get(1)

    private fun isWeb(s: String) = s.startsWith("https://") || s.startsWith("http://")

    private val VIDEO_ID = Regex("[\\w-]{11}")
    private val LOGIN = Regex("[A-Za-z0-9_]{1,40}")
    private val DRIVE_ID = Regex("[\\w-]{20,}")
}
