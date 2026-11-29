package app.pitstop.video.desktop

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
    private val proxy = StreamProxy(graph.http)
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
                    scope.launch { _state.value = _state.value.copy(loading = false, playing = false, error = I18n.s.noVideoStream) }
                }
                override fun playing(mediaPlayer: MediaPlayer) { scope.launch { started = true; _state.value = _state.value.copy(playing = true, loading = false) } }
                override fun paused(mediaPlayer: MediaPlayer) { scope.launch { _state.value = _state.value.copy(playing = false) } }
            })
            factory = f
            player = p
            scope.launch {
                while (isActive) {
                    player?.let { mp ->
                        val s = _state.value
                        if (s.index >= 0) _state.value = s.copy(
                            positionMs = shownPosition(mp.status().time().coerceAtLeast(0)),
                            lengthMs = mp.status().length().coerceAtLeast(0),
                            videoHeight = if (s.audioOnly) 0 else mp.video().videoDimension()?.height ?: 0,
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
        val playable = items.filter { !graph.source(it.source).isFolder(it) && !it.id.startsWith(COLLECTION_PREFIX) }
        val index = playable.indexOf(target).coerceAtLeast(0)
        _state.value = _state.value.copy(queue = playable, index = index)
        load(index)
    }

    fun playNext(item: VideoItem) {
        val s = _state.value
        if (s.index < 0) return play(listOf(item), 0)
        _state.value = s.copy(queue = s.queue.toMutableList().apply { add(s.index + 1, item) })
    }

    fun addToQueue(items: List<VideoItem>) {
        val s = _state.value
        if (s.index < 0) return play(items, 0)
        _state.value = s.copy(queue = s.queue + items)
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
    }

    fun removeAt(index: Int) {
        val s = _state.value
        if (index == s.index || index !in s.queue.indices) return
        _state.value = s.copy(queue = s.queue.toMutableList().apply { removeAt(index) }, index = if (index < s.index) s.index - 1 else s.index)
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
        player?.controls()?.stop()
        proxy.forgetAll()
        _state.value = PlayerState(volume = _state.value.volume, repeat = _state.value.repeat)
    }

    private fun onFinished() {
        val s = _state.value
        if (!started) {
            // VLC ends a stream it couldn't open with "finished": show it rather than skipping on silently.
            System.err.println("Pitstop: could not open ${s.current?.source} ${s.current?.id}")
            _state.value = s.copy(loading = false, playing = false, error = I18n.s.noVideoStream)
            return
        }
        LaterLists.completes(s.queue, s.index)?.let(graph.later::finished)
        if (s.repeat == RepeatMode.ONE) load(s.index) else next()
    }

    /**
     * Picks another quality (清晰度) and reopens the playing item at the same moment. It is also the
     * default for what plays next, like Settings → Video quality.
     */
    fun changeQuality(quality: VideoQuality) {
        Settings.setQuality(false, quality)
        val s = _state.value
        if (s.index >= 0) load(s.index, resumeAtMs = if (s.live) 0 else s.positionMs)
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
        _state.value = _state.value.copy(index = index, loading = true, playing = false, error = null, positionMs = resumeAtMs, lengthMs = 0, videoHeight = 0)
        val mp = player
        if (mp == null) {
            _state.value = _state.value.copy(loading = false, error = I18n.s.vlcMissing)
            return
        }
        loadJob = scope.launch {
            try {
                StreamPolicy.quality = Settings.quality(false)
                val stream = withContext(Dispatchers.IO) { graph.source(item.source).resolve(item) }
                start(mp, item, stream, resumeAtMs)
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
        fun url(u: String) = if (stream.kind == PlayableStream.Kind.HLS || !u.startsWith("http")) u else proxy.register(u, stream.headers)
        val options = buildList {
            if (stream.kind == PlayableStream.Kind.HLS) {
                stream.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { add(":http-user-agent=${it.value}") }
                stream.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.let { add(":http-referrer=${it.value}") }
            }
            stream.audioUri?.let { add(":input-slave=${url(it)}") }
            if (audioOnly) add(":no-video")
            if (resumeAtMs > 0 && !stream.live) add(":start-time=${resumeAtMs / 1000.0}")
        }
        started = false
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
}
