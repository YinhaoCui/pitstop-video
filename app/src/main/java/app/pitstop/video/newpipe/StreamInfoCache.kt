package app.pitstop.video.newpipe

import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * The last few stream pages NewPipe loaded. Playing always fetches a fresh one (its stream links
 * expire); the related items that come with it are then read from here instead of loading the page again.
 */
object StreamInfoCache {
    private const val MAX = 6
    private const val TTL_MS = 15 * 60_000L
    private val entries = object : LinkedHashMap<String, Pair<Long, StreamInfo>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, StreamInfo>>) = size > MAX
    }

    private fun key(service: StreamingService, url: String) = "${service.serviceId}|$url"

    /** A fresh page (for playing); remembered for [cached]. Blocking. */
    fun fetch(service: StreamingService, url: String): StreamInfo =
        StreamInfo.getInfo(service, url).also { info ->
            synchronized(entries) { entries[key(service, url)] = System.currentTimeMillis() to info }
        }

    /** The page loaded a short while ago, or a new one. Blocking. */
    fun cached(service: StreamingService, url: String): StreamInfo {
        synchronized(entries) { entries[key(service, url)] }?.let { (at, info) ->
            if (System.currentTimeMillis() - at < TTL_MS) return info
        }
        return fetch(service, url)
    }
}
