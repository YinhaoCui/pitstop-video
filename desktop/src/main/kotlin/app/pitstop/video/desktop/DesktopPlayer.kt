package app.pitstop.video.desktop

import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.BlockedVideo
import app.pitstop.video.player.VideoFit
import app.pitstop.video.core.RefusedHosts
import app.pitstop.video.core.Reorder
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.Settings
import app.pitstop.video.core.StreamPolicy
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.pickRelated
import app.pitstop.video.core.withoutBlocked
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.Creator
import app.pitstop.video.player.MediaCacheKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.media.MediaSlaveType
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import java.awt.Canvas
import java.awt.Color

enum class RepeatMode { OFF, ALL, ONE }

/** What the player panel shows. [index] is the playing item in [queue]; -1 when nothing is queued. */
data class PlayerState(
    val queue: List<VideoItem> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val positionMs: Long = 0,
    val lengthMs: Long = 0,
    val live: Boolean = false,
    /** Sound only (music, radio, data saver): the panel shows the cover instead of the picture. */
    val audioOnly: Boolean = false,
    val error: String? = null,
    val volume: Int = 100,
    val muted: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    /** The picture height VLC is showing now (0 while unknown or sound only). */
    val videoHeight: Int = 0,
    /** The picture's shape (width / height); the last video's until the new one is known. */
    val videoAspect: Float? = null,
    /** Full screen fills the screen (edges cropped) instead of fitting the whole picture. */
    val zoomed: Boolean = false,
    /** A recommendation queue: scrolling Up next to its end loads more ([DesktopPlayer.exploreMore]). */
    val endless: Boolean = false,
    /** More recommendations are being fetched. */
    val loadingMore: Boolean = false,
    /** The playing live room's own qualities and lines (its platform's menu); null when it has none. */
    val liveOptions: app.pitstop.video.core.LiveOptions? = null,
) {
    val current: VideoItem? get() = queue.getOrNull(index)
}

/**
 * The desktop's one media player: VLC through vlcj, drawing into [canvas] (a heavyweight AWT
 * surface placed in the window with SwingPanel). Items are resolved with the same VideoSource code
 * as the phone; streams that need headers go through [StreamProxy].
 */
class DesktopPlayer(private val graph: DesktopGraph) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** False when no VLC 3 install was found; browsing still works, playing shows how to fix it. */
    val available: Boolean = runCatching { NativeDiscovery().discover() }.getOrDefault(false)

    val canvas = Canvas().apply { background = Color.BLACK }
    private val proxy = StreamProxy(graph.http, runCatching { MediaDiskCache(DataDirs.mediaCache, CACHE_BYTES) }.getOrNull()) { host ->
        scope.launch { onRefused(host) }
    }
    /** When the playing item was last reopened because its server refused: VLC's error for the old link is stale. */
    private var refusedReloadAt = 0L
    private var factory: MediaPlayerFactory? = null
    private var player: EmbeddedMediaPlayer? = null
    private var loadJob: Job? = null
    /** Set once VLC reports the current item playing; an item that "finishes" before that failed to open. */
    private var started = false

    init {
        if (available) {
            val f = MediaPlayerFactory("--no-video-title-show", "--quiet", "--network-caching=1500")
            val p = f.mediaPlayers().newEmbeddedMediaPlayer()
            p.videoSurface().set(f.videoSurfaces().newVideoSurface(canvas))
            p.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                // vlcj forbids calling the player from its own event thread: hop to the UI thread.
                override fun finished(mediaPlayer: MediaPlayer) { scope.launch { onFinished() } }
                override fun error(mediaPlayer: MediaPlayer) {
                    scope.launch {
                        if (reloadingAfterRefusal()) return@launch
                        _state.value = _state.value.copy(loading = false, playing = false, error = I18n.s.noVideoStream)
                    }
                }
                override fun playing(mediaPlayer: MediaPlayer) {
                    scope.launch {
                        started = true
                        _state.value = _state.value.copy(playing = true, loading = false)
                        applyZoom()
                        prefetchNext()
                    }
                }
                override fun paused(mediaPlayer: MediaPlayer) { scope.launch { _state.value = _state.value.copy(playing = false) } }
            })
            factory = f
            player = p
            // The window's shape changed (resized, full screen on another monitor): crop to the new one.
            canvas.addComponentListener(object : java.awt.event.ComponentAdapter() {
                override fun componentResized(e: java.awt.event.ComponentEvent) { scope.launch { applyZoom() } }
            })
            scope.launch {
                while (isActive) {
                    player?.let { mp ->
                        val s = _state.value
                        if (s.index >= 0) _state.value = s.copy(
                            positionMs = shownPosition(mp.status().time().coerceAtLeast(0)),
                            lengthMs = mp.status().length().coerceAtLeast(0),
                            videoHeight = if (s.audioOnly) 0 else mp.video().videoDimension()?.height ?: 0,
                            videoAspect = mp.video().videoDimension()?.takeIf { !s.audioOnly }
                                ?.let { d -> VideoFit.aspect(d.width, d.height) } ?: s.videoAspect,
                        )
                    }
                    delay(250)
                }
            }
        }
    }

    /** Plays [items] from [start]; folders and collections are skipped (they are opened, not played). */
    fun play(items: List<VideoItem>, start: Int) {
        val target = items.getOrNull(start) ?: return
        relatedMode = false
        browsedFrom = null
        relatedJob?.cancel()
        val playable = items.filter { !graph.source(it.source).isFolder(it) && !it.id.startsWith(COLLECTION_PREFIX) }
        val index = playable.indexOf(target).coerceAtLeast(0)
        _state.value = _state.value.copy(queue = playable, index = index)
        load(index)
    }

    /**
     * Plays the item picked from a discovery list (recommended, popular, a search, a creator's page).
     * Where the platform recommends what comes next ([VideoSource.related]), the queue is the item plus
     * [RELATED_COUNT] of those, topped up again when the last one starts; otherwise the list is the queue.
     */
    fun playBrowsed(items: List<VideoItem>, start: Int) {
        val item = items.getOrNull(start) ?: return
        if (item.source.live || !graph.source(item.source).supportsRelated) return play(items, start)
        play(listOf(item), 0)
        relatedMode = true
        browsedFrom = items to start
    }

    /** The queue is topped up with the platform's recommendations ([playBrowsed]), endlessly. */
    private var relatedMode = false
        set(value) {
            field = value
            if (!value) usedSeeds.clear()
            _state.value = _state.value.copy(endless = value)
        }
    /** The list a related queue was started from: played as before if the platform recommends nothing. */
    private var browsedFrom: Pair<List<VideoItem>, Int>? = null
    private var relatedJob: Job? = null
    /** Queue items whose recommendations were already added. */
    private val usedSeeds = HashSet<Pair<SourceId, String>>()

    /**
     * More recommendations for a related queue: the last one started, or Up next scrolled to its end.
     * They come from the newest item not asked yet, so each batch leads further from the first pick
     * (an item with nothing new hands over to the one before it).
     */
    fun exploreMore() {
        if (!relatedMode || relatedJob?.isActive == true) return
        relatedJob = scope.launch {
            _state.value = _state.value.copy(loadingMore = true)
            try {
                repeat(MAX_SEEDS_PER_LOAD) {
                    val seed = _state.value.queue.asReversed()
                        .firstOrNull { (it.source to it.id) !in usedSeeds && graph.source(it.source).supportsRelated } ?: return@launch
                    val source = graph.source(seed.source)
                    usedSeeds += seed.source to seed.id
                    val found = runCatching { withContext(Dispatchers.IO) { source.related(seed) } }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                    val s = _state.value
                    if (!relatedMode) return@launch
                    val from = browsedFrom
                    browsedFrom = null
                    val picked = pickRelated(source.withoutBlocked(found), s.queue, RELATED_COUNT, source::isFolder)
                    if (picked.isNotEmpty()) {
                        _state.value = s.copy(queue = s.queue + picked)
                        prefetchNext()
                        return@launch
                    }
                    if (from != null && s.queue.size == 1 && from.first.getOrNull(from.second) == seed) {
                        // Nothing recommended for the first pick: the list it came from plays on, as before.
                        relatedMode = false
                        val playable = from.first.filter { !source.isFolder(it) && !it.id.startsWith(COLLECTION_PREFIX) }
                        _state.value = _state.value.copy(queue = playable, index = playable.indexOf(seed).coerceAtLeast(0))
                        prefetchNext()
                        return@launch
                    }
                }
            } finally {
                _state.value = _state.value.copy(loadingMore = false)
            }
        }
    }

    fun playNext(item: VideoItem) {
        val s = _state.value
        if (s.index < 0) return play(listOf(item), 0)
        _state.value = s.copy(queue = s.queue.toMutableList().apply { add(s.index + 1, item) })
        prefetchNext()
    }

    fun addToQueue(items: List<VideoItem>) {
        val s = _state.value
        if (s.index < 0) return play(items, 0)
        _state.value = s.copy(queue = s.queue + items)
        prefetchNext()
    }

    /** The next item's stream, looked up while this one plays: (key, when, stream). */
    private var prefetched: Triple<String, Long, PlayableStream>? = null
    private var prefetchJob: Job? = null
    private var precacheJob: Job? = null

    /**
     * Blocks [creator] ([Blocklist]): their items waiting in the queue go, and if one of theirs is
     * playing, the next item starts. What already played stays.
     */
    fun blockCreator(creator: Creator) {
        Blocklist.block(creator)
        dropBlocked()
    }

    /** Blocks one video; like [blockCreator] it leaves the waiting queue. */
    fun blockVideo(video: BlockedVideo) {
        Blocklist.block(video)
        dropBlocked()
    }

    /** Blocks a category; its items waiting in the queue go. */
    fun blockCategory(category: BlockedCategory) {
        Blocklist.block(category)
        dropBlocked()
    }

    /** Removes blocked items from the playing one onwards (the playing one too: the next starts). */
    fun dropBlocked() {
        val s = _state.value
        val blocked = { i: VideoItem -> graph.source(i.source).isBlocked(i) }
        val currentBlocked = s.current?.let(blocked) == true
        val queue = s.queue.filterIndexed { i, it -> i <= s.index || !blocked(it) }
        _state.value = s.copy(queue = queue)
        if (currentBlocked) {
            if (s.index + 1 < queue.size) load(s.index + 1) else stop()
        } else prefetchNext()
    }

    private fun prefetchKey(item: VideoItem) = "${cacheItemKey(item)}:${Settings.quality(false)}"
    private fun cacheItemKey(item: VideoItem) = "${item.source}:${item.id}:${item.part}"

    /**
     * While this item plays, get the next one ready so "next" starts almost at once: look its stream up
     * and preload its first seconds into the disk cache. Not for live streams, radio or local files.
     */
    private fun prefetchNext() {
        val s = _state.value
        val next = s.queue.getOrNull(s.index + 1) ?: return
        if (next.source.live || next.source == SourceId.RADIO || next.id.startsWith(FolderBrowse.FILE)) return
        val key = prefetchKey(next)
        if (prefetched?.first == key || prefetchJob?.isActive == true) return
        prefetchJob = scope.launch {
            // Bilibili videos with several parts are split into their parts when played.
            if ((next.source == SourceId.BILIBILI || next.source == SourceId.BILI_MUSIC) && next.part == null) return@launch
            StreamPolicy.quality = Settings.quality(false)
            val stream = runCatching { withContext(Dispatchers.IO) { graph.source(next.source).resolve(next) } }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return@launch
            prefetched = Triple(key, System.currentTimeMillis(), stream)
            precache(next, stream)
        }
    }

    /** Preloads the start of [item]'s stream (single files only; HLS lists its own expiring links). */
    private fun precache(item: VideoItem, stream: PlayableStream) {
        if (stream.live || stream.kind != PlayableStream.Kind.PROGRESSIVE) return
        val song = stream.audioOnly || item.source.music
        precacheJob?.cancel()
        precacheJob = scope.launch(Dispatchers.IO) {
            runCatching {
                if (stream.videoUri.startsWith("http")) {
                    proxy.precache(stream.videoUri, stream.headers, MediaCacheKeys.forUrl(cacheItemKey(item), stream.videoUri), if (song) SONG_HEAD_BYTES else VIDEO_HEAD_BYTES)
                }
                stream.audioUri?.takeIf { it.startsWith("http") }?.let {
                    proxy.precache(it, stream.headers, MediaCacheKeys.forUrl(cacheItemKey(item), it), if (song) SONG_HEAD_BYTES else VIDEO_AUDIO_HEAD_BYTES)
                }
            }
        }
    }

    fun jumpTo(index: Int) {
        if (index in _state.value.queue.indices) load(index)
    }

    /** Drag to reorder in Up next; the playing item keeps playing wherever it lands. */
    fun move(from: Int, to: Int) {
        val s = _state.value
        val queue = Reorder.move(s.queue, from, to)
        if (queue === s.queue) return
        _state.value = s.copy(queue = queue, index = Reorder.follow(s.index, from, to))
        prefetchNext()
    }

    fun removeAt(index: Int) {
        val s = _state.value
        if (index == s.index || index !in s.queue.indices) return
        _state.value = s.copy(queue = s.queue.toMutableList().apply { removeAt(index) }, index = if (index < s.index) s.index - 1 else s.index)
        prefetchNext()
    }

    fun next() {
        val s = _state.value
        when {
            s.index + 1 < s.queue.size -> load(s.index + 1)
            s.repeat == RepeatMode.ALL && s.queue.isNotEmpty() -> load(0)
        }
    }

    fun previous() {
        val s = _state.value
        // Like most players: back to the start first, the previous item on a second press.
        if (s.positionMs > 5_000 && !s.live) seekTo(0) else if (s.index > 0) load(s.index - 1)
    }

    fun togglePause() {
        val mp = player ?: return
        if (_state.value.error != null) return load(_state.value.index)
        // The next item is still being looked up: VLC would resume the one before it.
        if (_state.value.loading) return
        if (mp.status().isPlaying) mp.controls().pause() else mp.controls().play()
    }

    fun seekTo(ms: Long) {
        val s = _state.value
        if (s.live) return
        val target = if (s.lengthMs > 0) ms.coerceIn(0, s.lengthMs) else ms.coerceAtLeast(0)
        seekTarget = target
        seekAt = System.currentTimeMillis()
        player?.controls()?.setTime(target)
        _state.value = s.copy(positionMs = target)
    }

    /** Seeks [deltaMs] forward (or back, when negative) from the current position. */
    fun seekBy(deltaMs: Long) {
        val s = _state.value
        if (s.index >= 0 && !s.loading) seekTo(s.positionMs + deltaMs)
    }

    /** Where a seek went; VLC keeps reporting the old time until it has data there (over the network, a second or more). */
    private var seekTarget: Long? = null
    private var seekAt = 0L

    /** The bar shows the seek target, not the old time, until VLC gets there (or gives up after a while). */
    private fun shownPosition(vlcTime: Long): Long {
        val target = seekTarget ?: return vlcTime
        val arrived = kotlin.math.abs(vlcTime - target) < 1_500
        if (arrived || System.currentTimeMillis() - seekAt > 8_000) {
            seekTarget = null
            return vlcTime
        }
        return target
    }

    fun setVolume(volume: Int) {
        player?.audio()?.setVolume(volume)
        _state.value = _state.value.copy(volume = volume, muted = false)
        player?.audio()?.isMute = false
    }

    fun toggleMute() {
        val muted = !_state.value.muted
        player?.audio()?.isMute = muted
        _state.value = _state.value.copy(muted = muted)
    }

    fun cycleRepeat() {
        val next = RepeatMode.entries[(_state.value.repeat.ordinal + 1) % RepeatMode.entries.size]
        _state.value = _state.value.copy(repeat = next)
    }

    fun stop() {
        loadJob?.cancel()
        relatedJob?.cancel()
        relatedMode = false
        prefetched = null
        player?.controls()?.stop()
        proxy.forgetAll()
        _state.value = PlayerState(volume = _state.value.volume, repeat = _state.value.repeat)
    }

    private fun onFinished() {
        val s = _state.value
        if (!started) {
            if (reloadingAfterRefusal()) return
            // VLC ends a stream it couldn't open with "finished": show it rather than skipping on silently.
            System.err.println("Pitstop: could not open ${s.current?.source} ${s.current?.id}")
            _state.value = s.copy(loading = false, playing = false, error = I18n.s.noVideoStream)
            return
        }
        LaterLists.completes(s.queue, s.index)?.let(graph.later::finished)
        if (s.repeat == RepeatMode.ONE) load(s.index) else next()
    }

    /**
     * A server refused the playing item's link (a Bilibili mirror answering 403 mid-video): it is avoided
     * from now on ([RefusedHosts]) and the item reopens at the same moment from another server. Each newly
     * refused server earns one reopen, so this ends when every mirror has been tried.
     */
    private fun onRefused(host: String) {
        val s = _state.value
        val cur = s.current ?: return
        val key = "${cur.source}:${cur.id}:${cur.part}"
        if (key != refusalKey) { refusalKey = key; refusalRetries = 0 }
        // Only sources with several mirrors per file, only a link fetched minutes ago (an old one may just
        // have expired), and at most three moves per item.
        if (cur.source !in FAILOVER_SOURCES || System.currentTimeMillis() - resolvedAt > 10 * 60_000 ||
            refusalRetries >= 3 || !RefusedHosts.mark(host)
        ) return
        refusalRetries++
        System.err.println("Pitstop: $host refused ${s.current?.source} ${s.current?.id}; trying another server")
        refusedReloadAt = System.currentTimeMillis()
        prefetched = null
        load(s.index, resumeAtMs = if (s.live) 0 else s.positionMs)
    }

    private var refusalKey: String? = null
    private var refusalRetries = 0
    /** When the playing item's link was fetched. */
    private var resolvedAt = 0L

    private fun reloadingAfterRefusal() = System.currentTimeMillis() - refusedReloadAt < 3_000

    /** Full screen: fill the screen (crop the picture's edges) or fit the whole picture. */
    fun toggleZoom() {
        val zoomed = !_state.value.zoomed
        _state.value = _state.value.copy(zoomed = zoomed)
        applyZoom()
    }

    /** Called when full screen starts or ends, and when the window changes size, to keep the crop right. */
    fun applyZoom(fullScreen: Boolean = lastFullScreen) {
        lastFullScreen = fullScreen
        val mp = player ?: return
        val w = canvas.width
        val h = canvas.height
        // VLC crops the picture to the window's shape, so it fills it without black bars.
        val crop = if (fullScreen && _state.value.zoomed && w > 0 && h > 0) "$w:$h" else null
        runCatching { mp.video().setCropGeometry(crop) }
    }
    private var lastFullScreen = false

    /**
     * Picks another quality (清晰度) and reopens the playing item at the same moment. It is also the
     * default for what plays next, like Settings → Video quality.
     */
    fun changeQuality(quality: VideoQuality) {
        Settings.setQuality(false, quality)
        val s = _state.value
        if (s.index >= 0) load(s.index, resumeAtMs = if (s.live) 0 else s.positionMs)
    }

    /** A quality and line picked in a live room's menu, per platform: (quality key, line key). */
    private val liveChoice = HashMap<SourceId, Pair<String?, String?>>()

    /** Plays the live room at the quality [key] from its menu ([PlayerState.liveOptions]). */
    fun setLiveQuality(key: String) = pickLive { it.copy(first = key) }

    /** Plays the live room from the line (CDN server) [key] from its menu. */
    fun setLiveLine(key: String) = pickLive { it.copy(second = key) }

    private fun pickLive(change: (Pair<String?, String?>) -> Pair<String?, String?>) {
        val s = _state.value
        val cur = s.current?.takeIf { it.source.live } ?: return
        liveChoice[cur.source] = change(liveChoice[cur.source] ?: (null to null))
        load(s.index)
    }

    private fun load(index: Int, resumeAtMs: Long = 0) {
        val item = _state.value.queue.getOrNull(index) ?: return
        val leaving = _state.value
        // Leaving another item played past 90% counts as finishing it.
        if (index != leaving.index && started && LaterLists.finished(leaving.positionMs, leaving.lengthMs)) {
            LaterLists.completes(leaving.queue, leaving.index)?.let(graph.later::finished)
        }
        loadJob?.cancel()
        seekTarget = null
        val sameItem = index == leaving.index && leaving.current == item
        _state.value = _state.value.copy(
            index = index, loading = true, playing = false, error = null, positionMs = resumeAtMs, lengthMs = 0, videoHeight = 0,
            // The same room keeps its menu while it reloads at another quality or line.
            liveOptions = if (sameItem) leaving.liveOptions else null,
        )
        val mp = player
        if (mp == null) {
            _state.value = _state.value.copy(loading = false, error = I18n.s.vlcMissing)
            return
        }
        // The previous item stops now, not when the next one is ready: no more of it playing (or a
        // frozen frame) while the next stream is looked up.
        if (mp.status().isPlayable) mp.controls().stop()
        val ready = prefetched?.takeIf { (k, at, _) -> k == prefetchKey(item) && System.currentTimeMillis() - at < 20 * 60_000 }?.third
        prefetched = null
        loadJob = scope.launch {
            try {
                StreamPolicy.quality = Settings.quality(false)
                // A live room: the quality / line last picked on this platform's menu.
                val picked = if (item.source.live) liveChoice[item.source] else null
                // The data saver's audio only beats a quality picked in the room's menu.
                StreamPolicy.liveQuality = picked?.first?.takeIf { !StreamPolicy.audioOnly }
                StreamPolicy.liveLine = picked?.second
                val stream = try {
                    ready ?: withContext(Dispatchers.IO) { graph.source(item.source).resolve(item) }
                } finally {
                    StreamPolicy.liveQuality = null
                    StreamPolicy.liveLine = null
                }
                start(mp, item, stream, resumeAtMs)
                _state.value = _state.value.copy(liveOptions = stream.liveOptions?.takeIf { it.hasChoice })
                if (relatedMode && index == _state.value.queue.lastIndex) exploreMore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = (e as? UserFacingException)?.message ?: e.message ?: I18n.s.noVideoStream
                _state.value = _state.value.copy(loading = false, error = msg)
            }
        }
    }

    private fun start(mp: EmbeddedMediaPlayer, item: VideoItem, stream: PlayableStream, resumeAtMs: Long = 0) {
        proxy.forgetAll()
        // A file on this computer decides by itself (a video file dropped on the window has a picture).
        val audioOnly = stream.audioOnly || (item.source.music && !item.id.startsWith(FolderBrowse.FILE))
        // HLS playlists list their own segment links, so they can't go through the relay; VLC gets
        // the two headers it can send itself. Plain files go through the relay with every header.
        // Single files (not live) also go through the disk cache, keyed by item and file.
        val cacheable = !stream.live && !item.source.live && item.source != SourceId.RADIO && stream.kind == PlayableStream.Kind.PROGRESSIVE
        fun url(u: String) = if (stream.kind == PlayableStream.Kind.HLS || !u.startsWith("http")) u
        else proxy.register(u, stream.headers, if (cacheable) MediaCacheKeys.forUrl(cacheItemKey(item), u) else null)
        val options = buildList {
            if (stream.kind == PlayableStream.Kind.HLS) {
                stream.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { add(":http-user-agent=${it.value}") }
                stream.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.let { add(":http-referrer=${it.value}") }
            }
            stream.audioUri?.let { add(":input-slave=${url(it)}") }
            if (audioOnly) {
                add(":no-video")
                // Songs start after 0.5 s of data instead of 1.5 s: audio needs little to play smoothly.
                if (!stream.live) add(":network-caching=500")
            }
            if (resumeAtMs > 0 && !stream.live) add(":start-time=${resumeAtMs / 1000.0}")
        }
        started = false
        resolvedAt = System.currentTimeMillis()
        _state.value = _state.value.copy(live = stream.live, audioOnly = audioOnly)
        mp.media().play(url(stream.videoUri), *options.toTypedArray())
        mp.audio().setVolume(_state.value.volume)
        val subs = Settings.subtitles.value
        if (subs.showByDefault && stream.subtitles.isNotEmpty()) {
            val pick = stream.subtitles.firstOrNull { subs.language.isNotEmpty() && it.language.startsWith(subs.language) }
                ?: stream.subtitles.first()
            mp.media().addSlave(MediaSlaveType.SUBTITLE, pick.uri, true)
        }
    }

    fun release() {
        runCatching { player?.controls()?.stop() }
        runCatching { player?.release() }
        runCatching { factory?.release() }
    }

    private companion object {
        /** Sources whose items list several mirrors per file, so a refusing one can be left ([RefusedHosts]). */
        val FAILOVER_SOURCES = setOf(SourceId.BILIBILI, SourceId.BILI_MUSIC, SourceId.BILI_LIVE)
        /** Recommendations added to a related queue at a time. */
        const val RELATED_COUNT = 10
        /** Items asked for recommendations, at most, before a load gives up (none had anything new). */
        const val MAX_SEEDS_PER_LOAD = 3
        const val CACHE_BYTES = 512L * 1024 * 1024
        /** Start of the next song (~25-60 s) / of the next video's picture and its sound. */
        const val SONG_HEAD_BYTES = 1L * 1024 * 1024
        const val VIDEO_HEAD_BYTES = 3L * 1024 * 1024
        const val VIDEO_AUDIO_HEAD_BYTES = 512L * 1024
    }
}
