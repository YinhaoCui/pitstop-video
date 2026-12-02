package app.pitstop.video.core

/**
 * CDN servers that recently refused a stream (HTTP 401/403/410). Picking a server ([app.pitstop.video.bilibili.BiliCdn])
 * puts them last, so re-resolving the item moves to another mirror instead of hitting the same wall:
 * seen Dec 2026 on Bilibili's upos-hz-mirrorakam.akamaized.net, which passed the speed test and then
 * answered 403 a few seconds into the video. Forgotten after [TTL_MS] (servers recover).
 */
object RefusedHosts {
    const val TTL_MS = 30 * 60_000L
    private val refused = HashMap<String, Long>()

    /** Records [host]; true when it wasn't refused already (a new server to avoid, worth another resolve). */
    @Synchronized
    fun mark(host: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val fresh = !isRefused(host, nowMs)
        refused[host.lowercase()] = nowMs
        return fresh
    }

    @Synchronized
    fun isRefused(host: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val at = refused[host.lowercase()] ?: return false
        if (nowMs - at > TTL_MS) { refused.remove(host.lowercase()); return false }
        return true
    }

    @Synchronized
    fun clear() = refused.clear()
}
