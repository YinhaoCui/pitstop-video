package app.pitstop.video.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.DESKTOP_UA
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.StreamPolicy
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** A stream looked up ahead of time: [key] is [GaplessPreload.prefetchKey] of its item, [at] when it was fetched. */
internal data class Prefetched(val key: String, val at: Long, val stream: PlayableStream) {
    /** Still usable for an item with [key] at [now]: same quality rules, and its link hasn't expired yet. */
    fun fresh(key: String, now: Long) = this.key == key && now - at < MAX_AGE_MS

    companion object {
        const val MAX_AGE_MS = 20 * 60_000L
    }
}

/**
 * The next item of the queue, made ready while the current one plays: its stream looked up, its first
 * seconds in the disk cache, and (songs) appended to [player] for gapless playback. Runs on the hub's
 * main-thread [scope]; [state] is the hub's.
 */
@OptIn(UnstableApi::class)
internal class GaplessPreload(
    private val scope: CoroutineScope,
    private val player: ExoPlayer,
    private val sources: Map<SourceId, VideoSource>,
    private val http: OkHttpClient,
    private val mediaCache: MediaCache,
    private val state: () -> HubState,
    private val applyNetworkPolicy: () -> Unit,
    private val httpFactory: (PlayableStream) -> DataSource.Factory,
    private val buildMediaSource: (PlayableStream, VideoItem) -> MediaSource,
) {
    private var prefetched: Prefetched? = null
    private var prefetchJob: Job? = null
    private var precacheJob: Job? = null

    /** The song appended to the player for gapless playback ([keyOf]), and its stream. */
    private var queued: String? = null
    private var queuedStream: PlayableStream? = null

    /** A song is appended to the player for gapless playback. */
    val hasQueued: Boolean get() = queued != null

    /** The prefetched stream is not used (the next item changed, or its link must be fetched again). */
    fun forget() {
        prefetched = null
        cancelPrefetch()
        cancelPrecache()
    }

    fun cancelPrefetch() {
        prefetchJob?.cancel()
    }

    fun cancelPrecache() {
        precacheJob?.cancel()
    }

    /**
     * The prefetched stream for [item], if it was fetched with the same quality rules and not too long ago;
     * none when [useSafe] (a safe-quality retry fetches again). The prefetched stream is used up either way.
     */
    fun take(item: VideoItem, useSafe: Boolean): Prefetched? {
        val entry = prefetched?.takeIf { !useSafe && it.fresh(prefetchKey(item), android.os.SystemClock.elapsedRealtime()) }
        prefetched = null
        return entry
    }

    /** A prefetched stream is only reused when it was resolved with the same quality rules. */
    private fun prefetchKey(item: VideoItem) = "${keyOf(item)}:${StreamPolicy.maxHeight}:${StreamPolicy.audioOnly}"

    /**
     * While this item plays, get the next one ready so "next" starts almost instantly: look its stream
     * up, write its first seconds into the disk cache, and (songs) append it to the player so it follows
     * without a gap.
     */
    fun prefetchNext() {
        val s = state()
        val next = s.queue.getOrNull(s.index + 1) ?: return
        if (s.restored) return
        if (next.id.startsWith(COLLECTION_PREFIX) || next.source == SourceId.LOCAL) return
        // Live links expire quickly and radio streams never end: nothing useful to prefetch.
        if (next.source.live || next.source == SourceId.RADIO) return
        applyNetworkPolicy()
        // Data saver: on mobile data, look the next stream up only when it is actually played.
        // Songs on the phone cost no data: they are still lined up for gapless playback.
        if (StreamPolicy.metered && next.source != SourceId.LOCAL_MUSIC) return
        val key = prefetchKey(next)
        prefetched?.takeIf { it.key == key }?.let { queueGapless(next, it.stream); return }
        if (prefetchJob?.isActive == true) return
        prefetchJob = scope.launch {
            val source = sources[next.source] ?: return@launch
            // Multi-part videos get expanded at play time; only single items are prefetched.
            if (next.source == SourceId.BILIBILI || next.source == SourceId.BILI_MUSIC) {
                if (next.part == null) return@launch
            }
            val stream = runCatching { withContext(Dispatchers.IO) { source.resolve(next) } }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return@launch
            if (state().queue.getOrNull(state().index + 1)?.let(::keyOf) != keyOf(next)) return@launch
            prefetched = Prefetched(key, android.os.SystemClock.elapsedRealtime(), stream)
            precache(next, stream)
            queueGapless(next, stream)
        }
    }

    /**
     * Writes the start of [item]'s stream into the disk cache, so it plays from storage at once and the
     * rest streams in behind it. Adaptive streams (HLS / DASH) carry expiring links inside their
     * manifests, so they aren't cached: their server is only contacted, to have the connection ready.
     */
    private fun precache(item: VideoItem, stream: PlayableStream) {
        if (stream.live || !stream.videoUri.startsWith("http")) return
        precacheJob?.cancel()
        precacheJob = scope.launch {
            runCatching {
                if (stream.kind != PlayableStream.Kind.PROGRESSIVE) {
                    warmUp(stream)
                    return@runCatching
                }
                val factory = mediaCache.factory(httpFactory(stream), keyOf(item))
                val song = item.source.music || stream.audioOnly
                mediaCache.precache(factory, stream.videoUri, if (song) MediaCache.SONG_HEAD_BYTES else MediaCache.VIDEO_HEAD_BYTES)
                stream.audioUri?.let {
                    mediaCache.precache(factory, it, if (song) MediaCache.SONG_HEAD_BYTES else MediaCache.VIDEO_AUDIO_HEAD_BYTES)
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    /** Opens a connection to the stream's server (DNS, TLS), which OkHttp keeps for the real request. */
    private suspend fun warmUp(stream: PlayableStream) = withContext(Dispatchers.IO) {
        val request = okhttp3.Request.Builder().url(stream.videoUri).head()
            .header("User-Agent", stream.headers["User-Agent"] ?: DESKTOP_UA)
            .apply { (stream.headers - "User-Agent").forEach { (k, v) -> header(k, v) } }
            .build()
        http.newCall(request).execute().close()
    }

    /**
     * Songs only: appends the next one to the player, which then loads it near the end of this one and
     * plays it without a gap. Videos keep starting one by one (quality, picture and the driving lock are
     * settled per video).
     */
    private fun queueGapless(next: VideoItem, stream: PlayableStream) {
        val s = state()
        val cur = s.current ?: return
        if (s.loading || queued != null || player.mediaItemCount != 1 || s.repeat == RepeatMode.ONE || s.sleep.atEnd) return
        if (!cur.source.music || !next.source.music || stream.live || s.noPicture != stream.audioOnly) return
        if (s.queue.getOrNull(s.index + 1)?.let(::keyOf) != keyOf(next)) return
        queued = keyOf(next)
        queuedStream = stream
        player.addMediaSource(buildMediaSource(stream, next))
    }

    /**
     * The appended song started: it leaves the queued slot and the item before it leaves the player.
     * Returns its key and stream (null when nothing was queued).
     */
    fun advance(): Pair<String?, PlayableStream?> {
        val stream = queuedStream
        val key = queued
        queued = null
        queuedStream = null
        player.removeMediaItem(0)
        return key to stream
    }

    /** Takes the appended song out of the player again (the queue or repeat mode changed). */
    fun dropQueued() {
        if (queued == null) return
        queued = null
        queuedStream = null
        if (player.mediaItemCount > 1) player.removeMediaItems(1, player.mediaItemCount)
    }

    /**
     * The queue or the repeat mode changed ([PlaybackHub.editQueue] calls this after every such change):
     * the appended song goes unless it is still the one to play next.
     */
    fun recheck() {
        if (!keeps(queued, state())) dropQueued()
    }

    companion object {
        /**
         * The appended song [queued] still belongs in the player in [s]: it is the next item, and repeat one
         * isn't on (the song must replay, not run on into the next one), nor the sleep timer's "end of current
         * item" (playback pauses there). The same rules [queueGapless] adds it by.
         */
        fun keeps(queued: String?, s: HubState): Boolean =
            s.repeat != RepeatMode.ONE && !s.sleep.atEnd && queued == s.queue.getOrNull(s.index + 1)?.let(::keyOf)
    }
}
