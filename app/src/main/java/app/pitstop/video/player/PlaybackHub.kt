package app.pitstop.video.player

import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.BlockedVideo
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import android.net.Uri
import app.pitstop.video.core.StreamPolicy
import app.pitstop.video.core.COLLECTION_PREFIX
import app.pitstop.video.core.ErrorLog
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LiveOptions
import app.pitstop.video.core.LaterLists
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.QualityLadder
import app.pitstop.video.core.StallTracker
import app.pitstop.video.core.HttpFailure
import app.pitstop.video.core.httpFailure
import app.pitstop.video.core.RefusedHosts
import app.pitstop.video.core.isNetworkErrorCode
import app.pitstop.video.core.isPermissionLoss
import app.pitstop.video.core.retryDelayMs
import kotlinx.coroutines.flow.first
import app.pitstop.video.core.Settings
import app.pitstop.video.core.DESKTOP_UA
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.ListPager
import app.pitstop.video.core.QueuePlace
import app.pitstop.video.core.SkipLimit
import app.pitstop.video.core.isConnectionLoss
import app.pitstop.video.core.VideoQuality
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.Creator
import app.pitstop.video.core.Chapter
import app.pitstop.video.core.Published
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

enum class DisplayMode { FULL, SPLIT }

/** What happens when a track ends: stop after the queue, loop the queue, or loop the track. */
enum class RepeatMode { OFF, ALL, ONE }

data class HubState(
    val queue: List<VideoItem> = emptyList(),
    val index: Int = -1,
    val loading: Boolean = false,
    val error: String? = null,
    val isPlaying: Boolean = false,
    /** User intent (play pressed); stays true while buffering, so icons don't flicker. */
    val wantsToPlay: Boolean = false,
    val buffering: Boolean = false,
    /** True while the Android Auto surface owns the video output. */
    val carActive: Boolean = false,
    /** This device itself is a car screen (Android Automotive OS or a head unit the user marked). */
    val inCarDevice: Boolean = false,
    /** The app's car activity is showing on a car display (Android Auto parked app) and owns the video. */
    val onCarDisplay: Boolean = false,
    val mode: DisplayMode = DisplayMode.FULL,
    /**
     * Car is moving and the car screen is in use: the picture is hidden on every car screen. The video
     * pauses unless the app is open on the phone ([phoneOpen]): a passenger keeps watching there.
     */
    val drivingLocked: Boolean = false,
    /** The app is open on the phone (not on a car screen, not a device installed in the car). */
    val phoneOpen: Boolean = false,
    /** Subtitle languages available for the current video, and the one shown (null = off). */
    val subtitleOptions: List<String> = emptyList(),
    val subtitle: String? = null,
    /** Names of the video's sound tracks (dubs), and the one playing; a choice only when there are several. */
    val audioOptions: List<String> = emptyList(),
    val audioTrack: Int = -1,
    /** A list / browse panel is open on the car screen: the video shrinks beside it. */
    val panelOpen: Boolean = false,
    /** Driving with audio-only mode on: picture hidden, sound keeps playing. */
    val audioOnly: Boolean = false,
    /** Position being previewed while the user drags on the car screen; null when not seeking. */
    val scrubMs: Long? = null,
    /** The current item's chapters ([ChapterMarks]); empty for songs, live streams and items without any. */
    val chapters: List<Chapter> = emptyList(),
    /** The sleep timer; [PlaybackHub.setSleepTimer]. */
    val sleep: SleepTimer = SleepTimer(),
    /** The chosen speed applies to the current item ([PlaybackSpeed.applies]); songs and live streams play at 1×. */
    val speedApplies: Boolean = false,
    /** Upcoming tracks are in random order; turning it off restores the original order. */
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    /** Data saver "audio only": the current video was fetched without its picture. */
    val noPicture: Boolean = false,
    /** A queue that goes on (recommendations, or the list it was picked from): scrolling to its end loads more ([PlaybackHub.exploreMore]). */
    val endless: Boolean = false,
    /** More items for an [endless] queue are being fetched. */
    val loadingMore: Boolean = false,
    /** The playing live room's own qualities and lines (its platform's menu); null when it has none. */
    val liveOptions: LiveOptions? = null,
    /** The player is still empty (a queue from the last time the app ran): pressing play loads the item. */
    val restored: Boolean = false,
    /** The picture's shape (width / height) once the video reports its size; the last video's until then. */
    val videoAspect: Float? = null,
    /** The resolution really playing, as its "p" (1080, 720 ...); null until the video reports it. */
    val videoLines: Int? = null,
    /** When the current video was published; null while unknown. */
    val published: Published? = null,
    /**
     * The current item came on by itself (the one before ended or couldn't play) or from the bar under a list,
     * not because the user picked it: the player page doesn't open for it, so a list the user is browsing stays in front.
     */
    val movedOn: Boolean = false,
) {
    val current: VideoItem? get() = queue.getOrNull(index)
    /**
     * Music (or a video fetched as sound only) has no picture, so the parked-only video lock never
     * pauses it and the player shows the cover instead.
     */
    val isMusic: Boolean get() = current?.source?.music == true || noPicture
    val upNext: List<VideoItem> get() = if (index < 0) emptyList() else queue.drop(index + 1)
    /**
     * A live stream picked from a browse list plays on its own: there is no "next" stream, so the
     * queue, up next and previous / next are not shown. A stream inside a queue the user built keeps it.
     */
    val soloLive: Boolean get() = queue.size == 1 && current?.source?.live == true
}

/**
 * The single player shared by the phone and the car. Every video view (phone PlayerView, the car
 * presentation) attaches its surface through [screenPlayer]; [VideoFanout] shows the picture on all of them.
 */
@OptIn(UnstableApi::class)
class PlaybackHub(
    private val context: Context,
    private val sources: Map<SourceId, VideoSource>,
    private val http: OkHttpClient,
    driving: DrivingMonitor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Called with an item that was played to the end (Watch later / Listen later removal). */
    var onFinished: (VideoItem) -> Unit = {}
    /** Recently played and resume places; set once by AppGraph. */
    var history: HistoryTracker? = null
    private val _state = MutableStateFlow(HubState())
    val state: StateFlow<HubState> = _state.asStateFlow()
    private var resolveJob: Job? = null
    private val mediaCache = MediaCache(context)
    private val loadControl = MeteredLoadControl()

    // Decoder fallback: if a device's preferred (often hardware) decoder fails to start, try the next
    // one – helps cheap head units and older phones with flaky codecs.
    val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setLoadControl(
            // Keep 30-120 s ahead (streaming-app style) so short network dips don't stall; start fast,
            // but after a stall wait for 4 s of data so it doesn't stutter straight away again.
            // On mobile data it stops at StreamPolicy.maxBufferAheadMs, so a skipped video wastes little.
            loadControl
        )
        .build().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ true,
        )
        setHandleAudioBecomingNoisy(true)
        setWakeMode(C.WAKE_MODE_NETWORK)
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _state.update { it.copy(wantsToPlay = playWhenReady) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
                if (playbackState == Player.STATE_READY) {
                    reconnectAttempts = 0
                    picked = null
                    if (_state.value.error == I18n.s.reconnecting) _state.update { it.copy(error = null) }
                    preload.prefetchNext()
                    // Now it is known whether the stream is live (1×).
                    applySpeed()
                }
                // A stall after playback had started (not the initial load / a seek).
                if (playbackState == Player.STATE_BUFFERING && lastState == Player.STATE_READY && player.playWhenReady &&
                    android.os.SystemClock.elapsedRealtime() - lastSeekAt > 3_000
                ) onStall()
                lastState = playbackState
                if (playbackState == Player.STATE_ENDED) {
                    skips.reset()
                    _state.value.let { s -> LaterLists.completes(s.queue, s.index)?.let(onFinished) }
                    when {
                        // Sleep timer "end of current item": pause here instead of going on (the queue stays).
                        _state.value.sleep.atEnd -> sleep.trigger(ended = true)
                        // A live stream never really ends (FLV is one long download): the server cut it off, so rejoin.
                        _state.value.current?.source?.live == true && reconnectAttempts < 6 -> reconnect()
                        _state.value.repeat == RepeatMode.ONE -> { player.seekTo(0); player.play() }
                        else -> moveOn()
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The song appended for gapless playback is now playing.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && preload.hasQueued && player.currentMediaItemIndex == 1) {
                    advanceToQueued(ended = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) lastSeekAt = android.os.SystemClock.elapsedRealtime()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                val aspect = VideoFit.aspect(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio) ?: return
                _state.update { it.copy(videoAspect = aspect, videoLines = VideoFit.resolution(videoSize.width, videoSize.height)) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
                _state.update { st ->
                    st.copy(
                        audioOptions = audio.mapIndexed { i, g -> g.getTrackFormat(0).let { it.label ?: it.language } ?: "${i + 1}" },
                        audioTrack = audio.indexOfFirst { it.isSelected },
                        subtitleOptions = text.map { label(it) },
                        subtitle = text.firstOrNull { it.isSelected }?.let(::label),
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Live HLS with a short window (Bilibili's fMP4 keeps only a few seconds): when playback
                // falls behind it, rejoin the live edge instead of stopping with an error.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - liveRejoinAt > 60_000) liveRejoins = 0
                    liveRejoinAt = now
                    if (liveRejoins++ < 5) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        return
                    }
                    // Keeps falling behind: fetch the stream again (maybe another server or format).
                    if (reconnectAttempts < 6) { reconnect(); return }
                }
                // Older phones / emulators / head units: retry once at a quality every device decodes.
                val decoderProblem = error.errorCode in listOf(
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                )
                val s = _state.value
                // The song appended for gapless playback failed (reported once the current one ended):
                // play it the normal way, with a freshly fetched link.
                val failedPeriod = (error as? ExoPlaybackException)?.mediaPeriodId?.periodUid
                val timeline = player.currentTimeline
                if (preload.hasQueued && failedPeriod != null && player.currentMediaItemIndex == 0 &&
                    timeline.periodCount > 1 && failedPeriod == timeline.getUidOfPeriod(1)
                ) {
                    preload.dropQueued()
                    preload.forget()
                    playAt(s.queue, s.index + 1, movedOn = true)
                    return
                }
                val cur = s.current
                val key = cur?.let(::keyOf)
                // A content:// file Android no longer lets us read (e.g. over the 512 file-grant limit).
                if (isPermissionLoss(error)) {
                    // One unreadable file shouldn't stop a long queue: move on to the next song.
                    if (s.index + 1 < s.queue.size) moveOn() else _state.update { it.copy(error = I18n.s.fileAccessLost) }
                    return
                }
                // The server answered, but with an HTTP error: not a lost connection.
                val httpError = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
                val status = httpError?.responseCode
                if (status != null && cur != null && key != null) {
                    // The server (host and path, not the signed query) tells which CDN or file refused.
                    val uri = httpError.dataSpec.uri
                    android.util.Log.w("PlaybackHub", "HTTP $status for ${cur.source}:${cur.id} from ${uri.host}${uri.path}")
                    ErrorLog.record(cur.source.name, "stream", "HTTP $status from ${uri.host}")
                    when (httpFailure(status)) {
                        HttpFailure.REFRESH -> {
                            val now = android.os.SystemClock.elapsedRealtime()
                            // A Bilibili mirror refusing a link fetched minutes ago is avoided from now on
                            // (an old link may just have expired: that says nothing about the server), and
                            // the item tries another mirror, up to MAX_REFUSAL_RETRIES times.
                            if (refreshedFor != key) refusalRetries = 0
                            val newRefusal = cur.source in FAILOVER_SOURCES && now - resolvedAt < 10 * 60_000 &&
                                refusalRetries < MAX_REFUSAL_RETRIES && uri.host?.let { RefusedHosts.mark(it) } == true
                            if (newRefusal) refusalRetries++
                            // Tokens (Google Drive) and signed links expire: fetch a fresh one once, quietly.
                            if (refreshedFor != key || now - refreshedAt > 10 * 60_000 || newRefusal) {
                                refreshedFor = key
                                refreshedAt = now
                                preload.forget()
                                if (player.currentPosition > 0) resumeAtMs = player.currentPosition
                                playAt(s.queue, s.index, auto = true)
                                return
                            }
                        }
                        HttpFailure.RETRY -> if (reconnectAttempts < 6) { reconnect(); return }
                        HttpFailure.FAIL -> Unit
                    }
                    unplayable(I18n.s.serverRefused(status))
                    return
                }
                if (isNetworkErrorCode(error.errorCode) && cur != null && reconnectAttempts < 6) {
                    reconnect()
                    return
                }
                if (decoderProblem && cur != null && cur.source != SourceId.LOCAL && safeRetriedFor != key) {
                    safeRetriedFor = key
                    safeNext = true
                    if (player.currentPosition > 0) resumeAtMs = player.currentPosition
                    playAt(s.queue, s.index, auto = true)
                    return
                }
                ErrorLog.record(cur?.source?.name ?: "player", "stream", error.errorCodeName + (error.cause?.let { " (${it.javaClass.simpleName})" } ?: ""))
                unplayable(I18n.s.playbackError(error.errorCodeName))
            }
        })
    }

    /** The next item made ready while this one plays (prefetch, precache, gapless append). */
    private val preload = GaplessPreload(
        scope, player, sources, http, mediaCache,
        state = { _state.value },
        applyNetworkPolicy = { applyNetworkPolicy() },
        httpFactory = { httpFactory(it) },
        buildMediaSource = { stream, item -> buildMediaSource(stream, item) },
    )

    /**
     * The one place the queue or the repeat mode changes: the song appended for gapless playback is
     * checked against the new state right after, and leaves the player unless it still plays next.
     */
    private fun editQueue(change: (HubState) -> HubState) {
        _state.update(change)
        preload.recheck()
    }

    /**
     * The player for the phone's video view: [player] with play, next and previous going through the
     * hub (its queue, the driving lock, no replay of the previous item while the next one loads).
     */
    val viewPlayer: Player by lazy { HubPlayer(this, forSession = false) }

    private val video by lazy { VideoFanout(player) }

    /** A player for one video view ([base] with its own video surface): the phone and the car can both show the picture. */
    fun screenPlayer(base: Player = viewPlayer): Player = ScreenPlayer(base, video)

    init {
        scope.launch {
            combine(
                driving.moving,
                _state.map { it.carActive || it.inCarDevice || it.onCarDisplay }.distinctUntilChanged(),
                Settings.audioOnlyWhileDriving,
            ) { moving, onCarScreen, allowAudioOnly ->
                val locked = moving && onCarScreen
                locked to (locked && allowAudioOnly)
            }
                .distinctUntilChanged()
                .collect { (locked, audioOnly) ->
                    _state.update { it.copy(drivingLocked = locked, audioOnly = audioOnly) }
                    // Audio-only: stop decoding / downloading video, keep the sound. Otherwise pause.
                    applyVideoTrack()
                    if (!playAllowed()) player.pause()
                }
        }
        // Subtitle preferences: on/off by default and the preferred language.
        scope.launch {
            Settings.subtitles.map { it.showByDefault to Settings.subtitleLanguage() }.distinctUntilChanged()
                .collect { (show, lang) ->
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !show)
                        .setPreferredTextLanguage(lang)
                        .build()
                }
        }
    }

    /** The queue in the order it was given, so shuffle can be turned off again. */
    private val order = QueueOrder()

    /** More items for a queue that goes on ([HubState.endless]). */
    private val endless = EndlessQueue(
        scope, sources, order,
        state = { _state.value },
        update = { change -> _state.update(change) },
        applyQueue = { applyQueue(it) },
    )

    /** Plays [list] from [index] on. What comes before was passed over: it isn't queued, from any list. */
    fun playQueue(list: List<VideoItem>, index: Int = 0) {
        if (index !in list.indices) return
        startQueue(list.drop(index), 0)
        endless.leaveOut(list.take(index))
    }

    /** All of [queue], starting at [index]. */
    private fun startQueue(queue: List<VideoItem>, index: Int) {
        if (index !in queue.indices) return
        endless.reset()
        picked = queue[index]
        skips.reset()
        forgetRemoved()
        val start = order.start(queue, index, _state.value.shuffle)
        playAt(start.queue, start.index)
    }

    /**
     * Plays the item picked from a discovery list (recommended, popular, a search).
     * Where the platform recommends what comes next ([VideoSource.related]), the queue is the item plus
     * [EndlessQueue.RELATED_COUNT] of those, topped up again when the last one starts; otherwise the list is the queue.
     * Live streams play alone (the other rooms of a list are not "up next").
     */
    fun playBrowsed(list: List<VideoItem>, index: Int) {
        val item = list.getOrNull(index) ?: return
        when {
            item.source.live -> playQueue(listOf(item))
            sources[item.source]?.supportsRelated == true -> {
                playQueue(listOf(item))
                endless.followRelated(list.drop(index), 0)
                endless.leaveOut(list.take(index))
            }
            else -> playQueue(list, index)
        }
    }

    /**
     * Plays from a list that is followed in its order (a following feed, a creator's videos): the loaded
     * [list] is the queue, and the pages after it ([next] = the cursor of the first one) are added as it
     * plays on. Live streams play alone, as in [playBrowsed]. [own]: the user's own collection (liked,
     * watch later ...), which keeps blocked items.
     */
    fun playInOrder(list: List<VideoItem>, index: Int, next: String?, own: Boolean = false, page: suspend (cursor: String) -> FeedPage) {
        val item = list.getOrNull(index) ?: return
        if (item.source.live) { playQueue(listOf(item)); return }
        playQueue(list, index)
        if (next != null) endless.followList(ListPager(next, page), own)
    }

    /**
     * More for an endless queue: the last item started, or the queue was scrolled to its end. A list
     * played in order goes on with its next page; a related queue gets more recommendations.
     */
    fun exploreMore() = endless.exploreMore()

    /** Jumps to [index] in the current queue (keeps the shuffled order). */
    fun jumpTo(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices || index == s.index) return
        picked = s.queue[index]
        skips.reset()
        playAt(s.queue, index)
    }

    // --- The queue of last time ([QueueMemory]) ---------------------------------------------------

    /** Shows the [queue] of the last time the app ran, paused; [startRestored] plays it from [place]. */
    fun restore(queue: List<VideoItem>, place: QueuePlace) {
        if (_state.value.current != null || place.index !in queue.indices) return
        order.reset(queue)
        endless.relatedMode = place.related
        resumeAtMs = place.positionMs
        editQueue { it.copy(queue = queue, index = place.index, restored = true) }
    }

    /** Play was pressed on a restored queue: loads it where it was left. False when there is none. */
    fun startRestored(): Boolean {
        val s = _state.value
        if (!s.restored) return false
        picked = s.current
        playAt(s.queue, s.index)
        return true
    }

    /** True when the player currently holds [s]'s active item (not loading a new one or restored-only). */
    internal fun holdsCurrent(s: HubState = _state.value): Boolean =
        !s.loading && !s.restored && player.currentMediaItem?.mediaId == s.current?.let(::keyOf)

    /** Where playback is now, to come back to. */
    fun place(): QueuePlace {
        val s = _state.value
        val position = when {
            // The player is empty or still holds the item before.
            s.restored || s.loading -> resumeAtMs
            player.playbackState == Player.STATE_ENDED || !holdsCurrent(s) -> 0
            else -> player.currentPosition
        }
        return QueuePlace(s.index, position, endless.relatedMode)
    }

    // --- Items that can't be played ---------------------------------------------------------------

    /** The item the user tapped, until it plays: if it can't, they are told why instead of it being skipped. */
    private var picked: VideoItem? = null
    private val skips = SkipLimit()

    /**
     * The current item can't be played (deleted, paid, not released yet ...): the next one starts. It stays,
     * with [message], when the user picked it, nothing follows, or too many in a row failed.
     */
    private fun unplayable(message: String) {
        val s = _state.value
        val item = s.current
        // Nothing in the player yet (the first item since the app started): play tries again.
        // Paused, so the button shows "play", and pressing it tries the item again ([retryFailed]).
        val stop = {
            player.pause()
            _state.update { it.copy(loading = false, error = message, restored = player.mediaItemCount == 0) }
        }
        val wraps = s.repeat == RepeatMode.ALL && s.queue.size > 1
        if (item == null || picked?.let { LaterLists.same(it, item) } == true || !player.playWhenReady || !online.value ||
            s.repeat == RepeatMode.ONE || (s.upNext.isEmpty() && !wraps && !s.endless) ||
            !skips.allow(android.os.SystemClock.elapsedRealtime())
        ) {
            stop()
            return
        }
        android.util.Log.i("PlaybackHub", "Skipping ${keyOf(item)}: $message")
        val skip = {
            moveOn()
            showBriefly(I18n.s.skippedUnplayable(item.title))
        }
        // Loading more of an endless queue normally happens when an item starts, which this one didn't.
        endless.topUp(s.index, s.queue.lastIndex)
        if (s.upNext.isNotEmpty() || !s.endless) { skip(); return }
        _state.update { it.copy(loading = true) }
        scope.launch {
            endless.awaitMore()
            val now = _state.value
            if (now.current?.let(::keyOf) != keyOf(item)) return@launch
            if (now.upNext.isNotEmpty() || wraps) skip() else stop()
        }
    }

    /** A notice in place of the error, for a few seconds. */
    private fun showBriefly(message: String) {
        _state.update { it.copy(error = message) }
        scope.launch {
            kotlinx.coroutines.delay(5_000)
            _state.update { if (it.error == message) it.copy(error = null) else it }
        }
    }

    // --- Queue editing (queue screen long-press menu, item menus) ---------------------------------

    /** Removes queue entry [at]; removing the playing one plays the next (or stops at the end). */
    fun removeFromQueue(at: Int) = removeAllFromQueue(setOf(at))

    /** What one removal took out of the queue: the entries with their places, and the given order before. */
    private class Removal(val entries: List<IndexedValue<VideoItem>>, val orderBefore: List<VideoItem>)

    private var removals = emptyList<Removal>()
    private val _removed = MutableStateFlow<List<VideoItem>>(emptyList())
    /** Taken out of the queue just now; [undoRemove] puts all of it back until [forgetRemoved]. */
    val removed: StateFlow<List<VideoItem>> = _removed.asStateFlow()

    fun undoRemove() {
        val steps = removals.asReversed()
        forgetRemoved()
        if (steps.isEmpty() || _state.value.current == null) return
        applyQueue(steps.fold(QueueOps.Result(_state.value.queue, _state.value.index)) { r, step ->
            order.putBack(step.entries.map { it.value }, step.orderBefore)
            endless.allow(step.entries.map { it.value })
            QueueOps.putBack(r.queue, r.index, step.entries)
        })
    }

    /** The removal stays: its undo is over, or the queue is another one or in another order. */
    fun forgetRemoved() {
        removals = emptyList()
        _removed.value = emptyList()
    }

    /** Removes several queue entries (a multi-selection); see [removeFromQueue]. */
    fun removeAllFromQueue(at: Set<Int>) {
        val s = _state.value
        val gone = at.mapNotNull { s.queue.getOrNull(it) }
        if (gone.isEmpty()) return
        val r = QueueOps.removeAll(s.queue, s.index, at)
        val before = order.removed(gone)
        removals = removals + Removal(at.filter { it in s.queue.indices }.map { IndexedValue(it, s.queue[it]) }, before)
        _removed.value = _removed.value + gone
        endless.leaveOut(gone)
        when {
            r.queue.isEmpty() -> stopAll()
            r.currentRemoved -> playAt(r.queue, r.index)
            else -> applyQueue(r)
        }
    }

    fun moveInQueue(from: Int, to: Int) {
        forgetRemoved()
        applyQueue(QueueOps.move(_state.value.queue, _state.value.index, from, to))
    }

    /** Plays [items] right after the current one; starts them when nothing is playing. */
    fun playNext(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val s = _state.value
        if (s.current == null) { playQueue(items); return }
        // One item that's already queued is moved up rather than copied.
        val single = items.singleOrNull()
        val at = single?.let { item -> s.queue.indices.firstOrNull { it != s.index && s.queue[it] == item } }
        if (at != null) {
            moveInQueue(at, if (at < s.index) s.index else s.index + 1)
            return
        }
        order.added(items)
        applyQueue(QueueOps.playNext(s.queue, s.index, items))
    }

    /** Adds [items] at the end of the queue; starts them when nothing is playing. */
    fun addToQueue(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val s = _state.value
        if (s.current == null) { playQueue(items); return }
        order.added(items)
        applyQueue(QueueOps.Result(s.queue + items, s.index))
    }

    /**
     * Blocks [creator] ([Blocklist]): their items waiting in the queue go, and if one of theirs is
     * playing, the next item starts. What already played stays (it's history, reachable with previous).
     */
    fun blockCreator(creator: Creator) {
        Blocklist.block(creator)
        dropBlocked()
    }

    /** Blocks one video ([BlockedVideo]); like [blockCreator] it leaves the waiting queue. */
    fun blockVideo(video: BlockedVideo) {
        Blocklist.block(video)
        dropBlocked()
    }

    /** Blocks a category; its items waiting in the queue go. */
    fun blockCategory(category: BlockedCategory) {
        Blocklist.block(category)
        dropBlocked()
    }

    /** Blocks a word in titles; matching items waiting in the queue go. */
    fun blockKeyword(word: String) {
        Blocklist.blockKeyword(word)
        dropBlocked()
    }

    /** Removes blocked items from the playing one onwards (the playing one too: the next starts). */
    fun dropBlocked() {
        val s = _state.value
        val gone = s.queue.indices.filterTo(HashSet()) { i ->
            i >= s.index && sources[s.queue[i].source]?.isBlocked(s.queue[i]) == true
        }
        if (gone.isNotEmpty()) { removeAllFromQueue(gone); forgetRemoved() }
    }

    /** Drops everything after the playing item. */
    fun clearUpcoming() {
        val s = _state.value
        forgetRemoved()
        order.keepOnly(s.queue.take(s.index + 1))
        applyQueue(QueueOps.clearUpcoming(s.queue, s.index))
    }

    private fun applyQueue(r: QueueOps.Result) {
        // What plays next may have changed.
        editQueue { it.copy(queue = r.queue, index = r.index) }
        preload.forget()
        preload.prefetchNext()
    }

    private fun stopAll() {
        resolveJob?.cancel()
        scrubJob?.cancel()
        preload.cancelPrecache()
        endless.reset()
        preload.dropQueued()
        player.stop()
        player.clearMediaItems()
        order.reset(emptyList())
        forgetRemoved()
        preload.forget()
        editQueue { it.copy(queue = emptyList(), index = -1, loading = false, error = null, restored = false, scrubMs = null) }
    }

    /** Plays [queue] in random order, with shuffle switched on. */
    fun playShuffled(queue: List<VideoItem>) {
        if (queue.isEmpty()) return
        _state.update { it.copy(shuffle = true) }
        startQueue(queue, queue.indices.random())
    }

    /** Shuffles or restores the tracks after the current one, without interrupting it. */
    fun toggleShuffle() {
        val s = _state.value
        val on = !s.shuffle
        val cur = s.current
        if (cur == null) { _state.update { it.copy(shuffle = on) }; return }
        forgetRemoved()
        if (on) {
            val shuffled = order.shuffleOn(s.queue, s.index)
            editQueue { it.copy(shuffle = true, queue = shuffled) }
        } else {
            val restored = order.shuffleOff(s.queue, cur)
            editQueue {
                if (restored == null) it.copy(shuffle = false) else it.copy(shuffle = false, queue = restored.queue, index = restored.index)
            }
        }
        preload.forget()
        preload.prefetchNext()
    }

    /** Off → repeat all → repeat one → off. */
    fun cycleRepeat() {
        // Repeat one: the song must replay, not run on into the next one ([GaplessPreload.keeps]).
        editQueue {
            it.copy(repeat = when (it.repeat) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF })
        }
        preload.prefetchNext()
    }

    /** Position to resume from after a safe-quality retry. */
    private var resumeAtMs = 0L
    /** Next resolve uses safe quality; each video gets at most one safe retry. */
    private var safeNext = false
    private var safeRetriedFor: String? = null
    /** Rejoins of the live edge after falling behind the window, counted per minute. */
    private var liveRejoins = 0
    private var liveRejoinAt = 0L
    /** The item whose link was last fetched again after an HTTP 401 / 403 / 410, and when. */
    private var refreshedFor: String? = null
    private var refreshedAt = 0L
    /** When the playing item's link was fetched, and how often it moved to another mirror after a refusal. */
    private var resolvedAt = 0L
    private var refusalRetries = 0

    /** The reload under way keeps the pause it found; [pauseKnown] once the player was told to play or not. */
    private var startPaused = false
    private var pauseKnown = true

    /**
     * [auto]: the app reloads the playing item by itself (a new quality, a fresh link, a reconnect), so a
     * paused item stays paused. Anything the user picked plays.
     */
    private fun playAt(toPlay: List<VideoItem>, at: Int, keepError: Boolean = false, auto: Boolean = false, movedOn: Boolean = false) {
        var queue = toPlay
        var index = at
        // Anything but a reconnect is a new start: the sleep timer's pause is over.
        if (!keepError) sleep.clearPause()
        resolveJob?.cancel()
        scrubJob?.cancel()
        // The player reads this item itself now; a half-written head would only be fetched twice.
        preload.cancelPrecache()
        // A lookup for the old "next" would finish after the jump and block the real next one.
        preload.cancelPrefetch()
        preload.dropQueued()
        if (!keepError) {
            reconnectJob?.cancel()
            reconnectAttempts = 0
            liveRejoins = 0
            stalls.reset()
        }
        val sameItem = _state.value.current?.let(::keyOf) == queue.getOrNull(index)?.let(::keyOf)
        // A reload that was itself interrupted hands on what it found; the player wasn't told yet.
        startPaused = auto && sameItem && (if (pauseKnown) !player.playWhenReady else startPaused)
        pauseKnown = false
        // The position to resume at belongs to the item that was interrupted.
        if (!sameItem) resumeAtMs = 0
        // A slow moment must not keep every later video at a low quality: the next one tries the full one again.
        if (!sameItem && StreamPolicy.capHeight < QualityLadder.steps.first() &&
            QualityLadder.recovered(cappedAt, android.os.SystemClock.elapsedRealtime())
        ) StreamPolicy.capHeight = QualityLadder.steps.first()
        // Leaving an item played past 90% counts as finishing it (an ended one was counted already).
        val leaving = _state.value
        // Only when the player holds that item: while the next one loads or failed, it still holds the one before.
        val holdsLeaving = holdsCurrent(leaving)
        if (!sameItem && holdsLeaving && player.playbackState != Player.STATE_ENDED && LaterLists.finished(player.currentPosition, player.duration)) {
            LaterLists.completes(leaving.queue, leaving.index)?.let(onFinished)
        }
        // Moving on in the same queue: the item just played leaves it (Settings). A new queue is played as given.
        if (!sameItem && holdsLeaving && queue === leaving.queue &&
            (player.playbackState == Player.STATE_ENDED || LaterLists.finished(player.currentPosition, player.duration))
        ) withoutPlayed(leaving, index)?.let { queue = it.queue; index = it.index }
        // Where the item being left was, for resuming it later.
        if (!sameItem) history?.save()
        resolvedQuality = null
        // Loading is set before the player stops, so the media service sees "loading the next item"
        // when the stop reaches it and stays in the foreground (PlaybackService.onUpdateNotification).
        editQueue {
            it.copy(
                queue = queue, index = index, loading = true, error = if (keepError) it.error else null,
                noPicture = sameItem && it.noPicture, restored = false, scrubMs = null, videoLines = null,
                // The app reloading the item itself keeps how it came on; anything else is as the caller says.
                movedOn = if (auto && sameItem) it.movedOn else movedOn,
                // The same room keeps its menu while it reloads (a new quality or line was picked).
                liveOptions = if (sameItem) it.liveOptions else null,
            )
        }
        player.stop()
        pokeInfo()
        resolveJob = scope.launch {
            try {
                var q = queue
                val i = index
                val source = sources.getValue(q[i].source)
                // Multi-part video (Bilibili 分P): replace it in the queue by its parts and play part 1.
                // A collection (playlist / folder) must expand; never try to play the folder itself.
                val parts = if (q[i].id.startsWith(COLLECTION_PREFIX)) {
                    withContext(Dispatchers.IO) { source.expand(q[i]) }
                        .takeUnless { it.isNullOrEmpty() } ?: throw UserFacingException(I18n.s.nothingHere)
                } else runCatching { withContext(Dispatchers.IO) { source.expand(q[i]) } }.getOrNull()
                if (!parts.isNullOrEmpty()) {
                    q = q.take(i) + parts + q.drop(i + 1)
                    editQueue { it.copy(queue = q, index = i) }
                }
                val item = q[i]
                // Another item continues where it was left (long videos); a place already given wins.
                history?.let { resumeAtMs = it.startAt(item, sameItem, resumeAtMs) }
                applyNetworkPolicy()
                StreamPolicy.safe = safeNext
                val useSafe = safeNext
                safeNext = false
                val readyEntry = preload.take(item, useSafe)
                val ready = readyEntry?.stream
                // A live room: the quality / line last picked on this platform's menu.
                val picked = if (item.source.live) liveChoice[item.source] else null
                // A picked quality only holds on the kind of network it was picked on, not with the
                // data saver's audio only, and not once stalls lowered the quality cap.
                StreamPolicy.liveQuality = picked?.takeIf {
                    !StreamPolicy.audioOnly && it.metered == metered.value && StreamPolicy.capHeight >= QualityLadder.steps.first()
                }?.quality
                StreamPolicy.liveLine = picked?.line
                val stream = try {
                    ready ?: withContext(Dispatchers.IO) { source.resolve(item) }
                } finally {
                    StreamPolicy.safe = false
                    StreamPolicy.liveQuality = null
                    StreamPolicy.liveLine = null
                }
                resolvedAt = readyEntry?.at ?: android.os.SystemClock.elapsedRealtime()
                resolvedQuality = if (item.source.music || item.source == SourceId.LOCAL) null else StreamPolicy.quality
                loadControl.fastStart = item.source.music || stream.audioOnly
                _state.update { it.copy(noPicture = stream.audioOnly, liveOptions = stream.liveOptions?.takeIf { o -> o.hasChoice }) }
                applyVideoTrack()
                // Adaptive streams (live HLS): never pick a rendition above the quality the user allows.
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, if (StreamPolicy.maxHeight > 0) StreamPolicy.maxHeight else Int.MAX_VALUE)
                    .build()
                // Mixed playlists: tell Android whether this item is music or a video (audio focus, ducking).
                val contentType = if (item.source.music || stream.audioOnly) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE
                if (player.audioAttributes.contentType != contentType) {
                    player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(contentType).build(), true)
                }
                player.setMediaSource(buildMediaSource(stream, item))
                player.prepare()
                // Live: rejoin at the live edge, not at the old position.
                if (resumeAtMs > 0 && !stream.live) player.seekTo(resumeAtMs)
                resumeAtMs = 0
                // The sleep timer went off while this was loading or reconnecting: it stays paused.
                player.playWhenReady = playAllowed() && !sleep.sleptPause && !startPaused
                pauseKnown = true
                _state.update { it.copy(loading = false) }
                endless.topUp(i, q.lastIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Resolving failed while reconnecting (still offline / server hiccup): keep trying. The same
                // when the connection drops just as the next item of the queue comes up.
                val retry = keepError || !online.value || (picked == null && isConnectionLoss(e))
                if (retry && reconnectAttempts < 6 && e is java.io.IOException) {
                    _state.update { it.copy(loading = false) }
                    reconnect(resumeAtMs)
                } else unplayable(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** A quality and line picked in a live room's menu; kept per platform, like its own app does. */
    private data class LiveChoice(val quality: String? = null, val line: String? = null, val metered: Boolean = false)
    private val liveChoice = HashMap<SourceId, LiveChoice>()

    /** Plays the live room at the quality [key] from its menu ([HubState.liveOptions]). */
    fun setLiveQuality(key: String) = pickLive { it.copy(quality = key, metered = metered.value) }

    /** Plays the live room from the line (CDN server) [key] from its menu. */
    fun setLiveLine(key: String) = pickLive { it.copy(line = key) }

    private fun pickLive(change: (LiveChoice) -> LiveChoice) {
        val s = _state.value
        val cur = s.current?.takeIf { it.source.live } ?: return
        liveChoice[cur.source] = change(liveChoice[cur.source] ?: LiveChoice())
        playAt(s.queue, s.index)
    }

    /** Copies the current network type and the matching quality choice into [StreamPolicy] before resolving. */
    private fun applyNetworkPolicy() {
        StreamPolicy.metered = metered.value
        StreamPolicy.quality = Settings.quality(metered.value)
    }

    /** Quality the current video was fetched with; null for music / local files (quality doesn't apply). */
    private var resolvedQuality: VideoQuality? = null

    // --- Streaming resilience ------------------------------------------------------------------

    private var lastState = Player.STATE_IDLE
    private var lastSeekAt = 0L
    private var reconnectAttempts = 0
    private var reconnectJob: Job? = null
    private val stalls = StallTracker()
    /** When stalls last lowered [StreamPolicy.capHeight]. */
    private var cappedAt = 0L

    private val network = NetworkMonitor(context) { scope.launch { stalls.reset() } }
    private val online get() = network.online
    private val metered get() = network.metered
    val onMeteredNetwork: StateFlow<Boolean> = network.metered

    init {
        // Quality setting changed, or Wi-Fi <-> mobile data: refetch the current video at the same second.
        scope.launch {
            combine(Settings.qualityWifi, Settings.qualityMobile, metered) { wifi, mobile, m -> if (m) mobile else wifi }
                .distinctUntilChanged()
                .collect { q ->
                    val s = _state.value
                    val was = resolvedQuality ?: return@collect
                    if (was == q || s.loading || s.current == null) return@collect
                    preload.forget()
                    resumeAtMs = player.currentPosition
                    playAt(s.queue, s.index, auto = true)
                }
        }
    }

    /**
     * The quality picked in the player's menu for the network in use. Picking also ends a cap that stalls
     * set, so choosing "Auto" again brings the full quality back at once.
     */
    fun pickQuality(quality: VideoQuality) {
        val capped = StreamPolicy.capHeight < QualityLadder.steps.first()
        StreamPolicy.capHeight = QualityLadder.steps.first()
        stalls.reset()
        val m = metered.value
        if (Settings.quality(m) != quality) { Settings.setQuality(m, quality); return }
        val s = _state.value
        if (!capped || s.loading || s.current == null || resolvedQuality == null) return
        preload.forget()
        resumeAtMs = player.currentPosition
        playAt(s.queue, s.index, auto = true)
    }

    /** Lost connection or an expired stream link: wait for the network, get a fresh link, resume at the same second. */
    private fun reconnect(position: Long = player.currentPosition) {
        val s = _state.value
        if (s.current == null) return
        val attempt = reconnectAttempts++
        _state.update { it.copy(error = I18n.s.reconnecting) }
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            kotlinx.coroutines.delay(retryDelayMs(attempt))
            // Offline: wait (up to 2 min) for the network instead of burning attempts.
            kotlinx.coroutines.withTimeoutOrNull(120_000) { online.first { it } }
            val now = _state.value
            if (now.current?.let(::keyOf) != s.current?.let(::keyOf)) return@launch
            resumeAtMs = position
            playAt(now.queue, now.index, keepError = true, auto = true)
        }
    }

    /** Several stalls in a short time: the connection can't keep up, so drop one quality step. */
    private fun onStall() {
        val s = _state.value
        val cur = s.current ?: return
        if (s.isMusic || cur.source == SourceId.LOCAL) return
        if (!stalls.onStall(android.os.SystemClock.elapsedRealtime())) return
        applyNetworkPolicy()
        val lower = QualityLadder.lower(StreamPolicy.maxHeight) ?: return
        StreamPolicy.capHeight = lower
        cappedAt = android.os.SystemClock.elapsedRealtime()
        resumeAtMs = player.currentPosition
        playAt(s.queue, s.index, auto = true)
        showBriefly(I18n.s.qualityLowered(lower))
    }

    /** [s]'s queue going on at [to] without the item it just played, or null when that stays ([Settings.removePlayedFromQueue]). */
    private fun withoutPlayed(s: HubState, to: Int): QueueOps.Result? {
        val r = QueueOps.leavePlayed(s.queue, s.index, to, Settings.removePlayedFromQueue.value && s.repeat == RepeatMode.OFF) ?: return null
        val item = listOf(s.queue[s.index])
        order.removed(item)
        endless.leaveOut(item)
        // The places an undo would put things back at have moved.
        forgetRemoved()
        return r
    }

    /** The appended song started (on its own at the end, or by a seek): it becomes the current item. */
    private fun advanceToQueued(ended: Boolean) {
        val s = _state.value
        val (key, stream) = preload.advance()
        val i = s.index + 1
        if (stream == null || s.queue.getOrNull(i)?.let(::keyOf) != key) {
            // Shouldn't happen (queue edits drop the appended song); start the right item the normal way.
            moveOn()
            return
        }
        if (ended) LaterLists.completes(s.queue, s.index)?.let(onFinished)
        val now = (if (ended) withoutPlayed(s, i) else null) ?: QueueOps.Result(s.queue, i)
        reconnectJob?.cancel()
        reconnectAttempts = 0
        stalls.reset()
        resolvedQuality = null
        preload.forget()
        loadControl.fastStart = true
        editQueue { it.copy(queue = now.queue, index = now.index, error = null, noPicture = stream.audioOnly, movedOn = true) }
        history?.advanced(s.current, ended, s.queue[i])?.let { player.seekTo(it) }
        pokeInfo()
        endless.topUp(now.index, now.queue.lastIndex)
        preload.prefetchNext()
    }

    /** Subtitles on (preferred language, else the first track) / off. */
    fun toggleSubtitles() {
        pokeInfo()
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val showing = groups.any { it.isSelected }
        val match = if (showing || groups.isEmpty()) null else {
            val lang = Settings.subtitleLanguage()
            groups.firstOrNull { g ->
                g.getTrackFormat(0).language?.let { it.startsWith(lang.substringBefore('-'), ignoreCase = true) } == true
            } ?: groups.first()
        }
        selectTextTrack(match, persistLanguage = false)
    }

    /** Off -> each available language -> off. The language choice sticks for following videos. */
    fun cycleSubtitles() {
        pokeInfo()
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (groups.isEmpty()) return
        val current = groups.indexOfFirst { it.isSelected }
        selectTextTrack(groups.getOrNull(current + 1), persistLanguage = true)
    }

    /** Shows the subtitles at [index] of [HubState.subtitleOptions]; null turns them off. The language sticks for following videos. */
    fun pickSubtitle(index: Int?) {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        selectTextTrack(index?.let(groups::getOrNull), persistLanguage = index != null)
    }

    /** Plays the sound track at [index] of [HubState.audioOptions]. */
    fun pickAudioTrack(index: Int) {
        val group = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }.getOrNull(index) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
    }

    private fun selectTextTrack(group: Tracks.Group?, persistLanguage: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, group == null)
            if (persistLanguage) setPreferredTextLanguage(group?.getTrackFormat(0)?.language)
            if (group != null) setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }.build()
    }

    private fun label(group: Tracks.Group): String {
        val f = group.getTrackFormat(0)
        return f.label ?: f.language ?: I18n.s.subtitlesTitle
    }

    fun next() = advance(movedOn = false)

    /** The queue goes on by itself (an item ended or couldn't play): unlike [next], the player page stays closed. */
    private fun moveOn() = advance(movedOn = true)

    private fun advance(movedOn: Boolean) {
        val s = _state.value
        when {
            s.index + 1 < s.queue.size -> playAt(s.queue, s.index + 1, movedOn = movedOn)
            s.repeat == RepeatMode.ALL && s.queue.isNotEmpty() -> playAt(s.queue, 0, movedOn = movedOn)
        }
    }

    /** Next (1) / previous (-1) from the bar under a list: the list stays in front, the player page doesn't open. */
    fun skipInList(step: Int) = if (step > 0) advance(movedOn = true) else previous(movedOn = true)

    fun previous() = previous(movedOn = false)

    private fun previous(movedOn: Boolean) {
        val s = _state.value
        // While the current item loads or has failed, the player still holds the one before, at its old position.
        if (s.index <= 0 || (holdsCurrent(s) && player.currentPosition > 5_000)) player.seekTo(0) else playAt(s.queue, s.index - 1, movedOn = movedOn)
    }

    /**
     * Play was pressed while the current item is stopped by a failure: fetches it again, at the place it
     * stopped when it had started. False when there is nothing to retry.
     */
    fun retryFailed(): Boolean {
        val s = _state.value
        val cur = s.current ?: return false
        if (s.loading || s.restored || player.playbackState != Player.STATE_IDLE) return false
        if (player.currentMediaItem?.mediaId == keyOf(cur) && player.currentPosition > 0) resumeAtMs = player.currentPosition
        picked = cur
        skips.reset()
        playAt(s.queue, s.index)
        return true
    }

    /**
     * Checks driving lock and handles restored / post-sleep / failed-retry starts.
     * Returns true when the caller should proceed to start/resume the underlying ExoPlayer.
     */
    fun canResumePlayer(): Boolean = playAllowed() && !startRestored() && !playAfterSleep() && !retryFailed()

    fun togglePause() {
        pokeInfo()
        if (player.playWhenReady) {
            player.pause()
            return
        }
        if (!canResumePlayer()) return
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        // Pressed while the app reloads a paused item: it plays once it is ready.
        startPaused = false
        player.play()
    }

    fun seekBy(deltaMs: Long) {
        pokeInfo()
        val dur = player.duration
        var target = (player.currentPosition + deltaMs).coerceAtLeast(0)
        if (dur != C.TIME_UNSET && dur > 0) target = target.coerceAtMost(dur)
        player.seekTo(target)
    }

    fun toggleMode() {
        pokeInfo()
        _state.update { it.copy(mode = if (it.mode == DisplayMode.FULL) DisplayMode.SPLIT else DisplayMode.FULL) }
    }

    private val _infoPokedAt = MutableStateFlow(0L)
    /** Last time the car screen was touched / a control used; the title overlay shows for a while after. */
    val infoPokedAt: StateFlow<Long> = _infoPokedAt.asStateFlow()

    fun pokeInfo() {
        _infoPokedAt.value = android.os.SystemClock.elapsedRealtime()
    }

    fun setPanelOpen(open: Boolean) = _state.update { it.copy(panelOpen = open) }

    private var scrubJob: Job? = null

    /** Drag on the car screen: move the preview by [fraction] of the whole video, seek when the drag pauses. */
    fun scrubBy(fraction: Float) {
        val dur = player.duration
        if (dur == C.TIME_UNSET || dur <= 0) return
        pokeInfo()
        val base = _state.value.scrubMs ?: player.currentPosition
        val target = (base + fraction * dur).toLong().coerceIn(0, dur)
        _state.update { it.copy(scrubMs = target) }
        scrubJob?.cancel()
        scrubJob = scope.launch {
            kotlinx.coroutines.delay(400)
            player.seekTo(target)
            kotlinx.coroutines.delay(600)
            _state.update { it.copy(scrubMs = null) }
        }
    }

    /** Tap on the progress bar: jump to that point. */
    fun seekToFraction(fraction: Float) {
        val dur = player.duration
        if (dur == C.TIME_UNSET || dur <= 0) return
        pokeInfo()
        player.seekTo((fraction.coerceIn(0f, 1f) * dur).toLong())
    }

    // --- Speed, sleep timer, chapters ---------------------------------------------------------------

    /** Sets the speed for videos ([PlaybackSpeed]); remembered, and applied when the item takes one. */
    fun setSpeed(speed: Float) {
        pokeInfo()
        Settings.setPlaybackSpeed(PlaybackSpeed.snap(speed))
    }

    /** Faster while a finger holds the picture (2×, or 3× when 2× is chosen already); the chosen speed again after. */
    fun holdSpeed(on: Boolean): Float? {
        if (!on) { applySpeed(); return null }
        if (!_state.value.speedApplies || !player.playWhenReady) return null
        val fast = if (Settings.playbackSpeed.value >= 2f) 3f else 2f
        player.setPlaybackSpeed(fast)
        return fast
    }

    /** The chosen speed, or 1× for songs and live streams. Called when an item starts and when the speed changes. */
    private fun applySpeed() {
        val s = _state.value
        val applies = PlaybackSpeed.applies(s.current?.source, s.noPicture, live = player.isCurrentMediaItemLive)
        val speed = PlaybackSpeed.effective(Settings.playbackSpeed.value, applies)
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
        if (s.speedApplies != applies) _state.update { it.copy(speedApplies = applies) }
    }

    private val sleep = SleepController(
        scope = scope,
        currentTimer = { _state.value.sleep },
        setSleep = { timer -> editQueue { it.copy(sleep = timer) } },
        onPause = { player.pause() },
        onRefreshPreload = { preload.prefetchNext() },
    )

    /**
     * Play was pressed (in the app, the notification, a headset, the car): the sleep timer's pause is
     * over. True when it had paused at the end of an item and play went on with the next one.
     */
    fun playAfterSleep(): Boolean {
        if (sleep.consumeSleptAtEnd() && player.playbackState == Player.STATE_ENDED && _state.value.upNext.isNotEmpty()) {
            next()
            return true
        }
        return false
    }

    /** Starts (or turns off) the sleep timer. Not kept across app restarts. */
    fun setSleepTimer(choice: SleepChoice) {
        pokeInfo()
        sleep.start(choice)
    }

    /** Jumps to chapter [index] of the current item. */
    fun seekToChapter(index: Int) {
        val chapter = _state.value.chapters.getOrNull(index) ?: return
        pokeInfo()
        player.seekTo(chapter.startMs)
    }

    init {
        // Speed: re-applied whenever another item starts (or the same one reloads) and when it is changed.
        scope.launch {
            combine(Settings.playbackSpeed, _state.map { Triple(it.current?.let(::keyOf), it.noPicture, it.loading) }.distinctUntilChanged()) { _, _ -> }
                .collect { applySpeed() }
        }
        // Publish time and chapters: looked up once the item has started (YouTube reads them from the watch page it just loaded).
        // Failing means none are shown, never an error.
        scope.launch {
            _state.map { s -> s.current?.takeIf { !s.loading && !s.restored && ChapterMarks.wanted(it) } }
                .distinctUntilChanged()
                .collectLatest { item ->
                    _state.update { it.copy(chapters = emptyList(), published = null) }
                    if (item == null) return@collectLatest
                    if (!item.source.music) {
                        val published = try {
                            withContext(Dispatchers.IO) { sources[item.source]?.published(item) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        if (_state.value.current == item) _state.update { it.copy(published = published) }
                    }
                    val found = try {
                        withContext(Dispatchers.IO) { sources[item.source]?.chapters(item) }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                    if (found.isNotEmpty() && _state.value.current == item) _state.update { it.copy(chapters = found) }
                }
        }
    }

    fun setCarActive(active: Boolean) {
        _state.update { it.copy(carActive = active) }
        applyVideoTrack()
    }

    /** The phone app is out of sight (screen off / another app) and no car screen shows the video. */
    private var phoneBackground = false

    /**
     * Background playback on the phone: keep the sound, stop downloading and decoding the picture.
     * The picture comes back (after a short rebuffer) when the app is visible again.
     */
    fun setPhoneBackground(background: Boolean) {
        phoneBackground = background
        // The phone shows the app again: it shows the picture, whatever the car screen does.
        if (!background) carBackground = false
        applyVideoTrack()
    }

    /** Another app is in front on the car screen (Maps, Phone, ...): sound only, like the phone's background. */
    private var carBackground = false

    fun setCarBackground(background: Boolean) {
        carBackground = background
        applyVideoTrack()
    }

    private fun applyVideoTrack() {
        val s = _state.value
        // Audio-only data saver: never pick a video track (matters for live HLS, which carries both).
        val disabled = (s.drivingLocked && !s.phoneOpen) || ((phoneBackground || carBackground) && !s.carActive && !s.onCarDisplay) || resolvedQuality == VideoQuality.AUDIO
        if (player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == disabled) return
        // The picture coming back rebuffers like a seek does: not a stall of the connection.
        lastSeekAt = android.os.SystemClock.elapsedRealtime()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled).build()
    }

    /** Play is refused only while driving with audio-only off (the parked-only lock), unless the phone shows the video. */
    fun playAllowed(): Boolean = _state.value.let { !it.drivingLocked || it.audioOnly || it.isMusic || it.phoneOpen }

    /** The app opened / left on the phone: while driving, a video plays only while the phone shows it. */
    fun setPhoneOpen(open: Boolean) {
        _state.update { it.copy(phoneOpen = open) }
        applyVideoTrack()
        if (!open && !playAllowed()) player.pause()
    }

    fun setInCarDevice(value: Boolean) {
        _state.update { it.copy(inCarDevice = value, phoneOpen = if (value) false else it.phoneOpen) }
        applyVideoTrack()
        if (value && !playAllowed()) player.pause()
    }

    fun setOnCarDisplay(value: Boolean) {
        _state.update { it.copy(onCarDisplay = value) }
        applyVideoTrack()
    }

    private fun httpFactory(stream: PlayableStream): DataSource.Factory = OkHttpDataSource.Factory(http)
        .setUserAgent(stream.headers["User-Agent"] ?: DESKTOP_UA)
        .setDefaultRequestProperties(stream.headers - "User-Agent")

    private fun buildMediaSource(stream: PlayableStream, item: VideoItem): MediaSource {
        // Single files (songs, most videos) go through the disk cache. Live streams,
        // and adaptive manifests (expiring links inside) are always fetched fresh.
        val cacheable = !stream.live && !item.source.live &&
            stream.kind == PlayableStream.Kind.PROGRESSIVE
        // Subtitles never come from the cache (their links differ only in the query: see MediaCache.factory).
        val subtitleLinks = stream.subtitles.map { it.uri }.toSet()
        val network = httpFactory(stream).let { if (cacheable) mediaCache.factory(it, keyOf(item), subtitleLinks) else it }
        val dataSource = DefaultDataSource.Factory(context, network)
        val subtitles = stream.subtitles.map {
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.uri))
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(it.language)
                .setLabel(it.label)
                .build()
        }
        val mediaItem = MediaItem.Builder()
            .setUri(stream.videoUri)
            // The queue key, not the id: the parts of one Bilibili video share an id.
            .setMediaId(keyOf(item))
            .setMimeType(
                when (stream.kind) {
                    PlayableStream.Kind.HLS -> MimeTypes.APPLICATION_M3U8
                    PlayableStream.Kind.DASH -> MimeTypes.APPLICATION_MPD
                    PlayableStream.Kind.PROGRESSIVE -> null
                }
            )
            .setSubtitleConfigurations(subtitles)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(item.title).setArtist(item.author)
                    // Notification / lock screen / car media artwork.
                    .setArtworkUri(item.thumbnailUrl?.let(Uri::parse))
                    .setMediaType(if (item.source.music || stream.audioOnly) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build()
            )
            .build()
        // DefaultMediaSourceFactory handles HLS / DASH / progressive and side-loaded subtitles.
        val factory = DefaultMediaSourceFactory(dataSource)
            // Retry failed chunk downloads a few times before surfacing an error.
            .setLoadErrorHandlingPolicy(object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(6) {
                override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                    // A file that is gone won't come back (a segment of a live stream may).
                    val status = (info.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
                    val gone = status != null && httpFailure(status) == HttpFailure.FAIL
                    return if (gone && !stream.live && stream.kind == PlayableStream.Kind.PROGRESSIVE) C.TIME_UNSET else super.getRetryDelayMsFor(info)
                }
            })
        val video = factory.createMediaSource(mediaItem)
        val audioUri = stream.audioUri ?: return video
        return MergingMediaSource(true, video, factory.createMediaSource(MediaItem.fromUri(audioUri)))
    }

    private companion object {
        /** Sources whose items list several mirrors per file, so a refusing one can be left ([RefusedHosts]). */
        val FAILOVER_SOURCES = setOf(SourceId.BILIBILI, SourceId.BILI_MUSIC, SourceId.BILI_LIVE)
        const val MAX_REFUSAL_RETRIES = 3
    }
}
