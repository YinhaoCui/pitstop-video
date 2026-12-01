package app.pitstop.video.player

/**
 * Keys for the media disk cache. Stream links carry signatures that expire and change on every
 * resolve (and Bilibili moves between CDN hosts), so the link itself can't be the key: a song played
 * again would never be found. The key is the item plus the part of the link that names the file:
 * the path (Bilibili's path has the cid and quality, Netease's the file hash, Drive's the file id),
 * and for YouTube, whose path is always `/videoplayback`, the format params of the query.
 */
object MediaCacheKeys {
    /** googlevideo.com query params that name the file: format, audio variant, size, upload time. */
    private val YOUTUBE_FILE_PARAMS = listOf("itag", "xtags", "clen", "lmt")

    fun forUrl(itemKey: String, url: String): String {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return "$itemKey|$url"
        val path = uri.rawPath.orEmpty()
        val host = uri.host.orEmpty()
        if (!host.endsWith("googlevideo.com")) return "$itemKey|$path"
        val params = uri.rawQuery.orEmpty().split('&').mapNotNull {
            val name = it.substringBefore('=')
            if (name in YOUTUBE_FILE_PARAMS) name to it.substringAfter('=', "") else null
        }.toMap()
        return "$itemKey|$path?" + YOUTUBE_FILE_PARAMS.filter { it in params }.joinToString("&") { "$it=${params[it]}" }
    }
}
