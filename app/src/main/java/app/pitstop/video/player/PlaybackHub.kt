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
import app.pitstop.video.core.pickRelated
import app.pitstop.video.core.withoutBlocked
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.Creator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    /** A list / browse panel is open on the car screen: the video shrinks beside it. */
    val panelOpen: Boolean = false,
    /** Driving with audio-only mode on: picture hidden, sound keeps playing. */
    val audioOnly: Boolean = false,
    /** Position being previewed while the user drags on the car screen; null when not seeking. */
    val scrubMs: Long? = null,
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
                    prefetchNext()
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
                        // A live stream never really ends (FLV is one long download): the server cut it off, so rejoin.
                        _state.value.current?.source?.live == true && reconnectAttempts < 6 -> reconnect()
                        _state.value.repeat == RepeatMode.ONE -> { player.seekTo(0); player.play() }
                        else -> next()
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The song appended for gapless playback is now playing.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && queued != null && player.currentMediaItemIndex == 1) {
                    advanceToQueued(ended = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) lastSeekAt = android.os.SystemClock.elapsedRealtime()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                val aspect = VideoFit.aspect(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio) ?: return
                _state.update { it.copy(videoAspect = aspect) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                _state.update { st ->
                    st.copy(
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
                if (queued != null && failedPeriod != null && player.currentMediaItemIndex == 0 &&
                    timeline.periodCount > 1 && failedPeriod == timeline.getUidOfPeriod(1)
                ) {
                    dropQueued()
                    prefetched = null
                    playAt(s.queue, s.index + 1)
                    return
                }
                val cur = s.current
                val key = cur?.let { "${it.source}:${it.id}:${it.part}" }
                // A content:// file Android no longer lets us read (e.g. over the 512 file-grant limit).
                if (isPermissionLoss(error)) {
                    // One unreadable file shouldn't stop a long queue: move on to the next song.
                    if (s.index + 1 < s.queue.size) next() else _state.update { it.copy(error = I18n.s.fileAccessLost) }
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
                                prefetched = null
                                resumeAtMs = player.currentPosition
                                playAt(s.queue, s.index)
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
                    resumeAtMs = player.currentPosition
                    playAt(s.queue, s.index)
                    return
                }
                ErrorLog.record(cur?.source?.name ?: "player", "stream", error.errorCodeName + (error.cause?.let { " (${it.javaClass.simpleName})" } ?: ""))
                unplayable("Playback error: ${error.errorCodeName}")
            }
        })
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
            ) { moving, onCarScreen -> moving && onCarScreen }
                .distinctUntilChanged()
                .collect { locked ->
                    val audioOnly = locked && Settings.audioOnlyWhileDriving.value
                    _state.update { it.copy(drivingLocked = locked, audioOnly = audioOnly) }
                    // Audio-only: stop decoding / downloading video, keep the sound. Otherwise pause.
                    applyVideoTrack()
                    if (locked && !audioOnly && !_state.value.isMusic && !_state.value.phoneOpen) player.pause()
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

    fun play(item: VideoItem, queue: List<VideoItem> = listOf(item)) {
        val q = if (item in queue) queue else listOf(item) + queue
        playAt(q, q.indexOf(item))
    }

    /** The queue in the order it was given, so shuffle can be turned off again. */
    private var unshuffled: List<VideoItem> = emptyList()

    /** Plays [queue] starting at [index]; earlier items stay reachable with previous(). */
    fun playQueue(queue: List<VideoItem>, index: Int = 0) {
        if (index !in queue.indices) return
        relatedMode = false
        listPager = null
        browsedFrom = null
        relatedJob?.cancel()
        picked = queue[index]
        skips.reset()
        unshuffled = queue
        if (_state.value.shuffle) {
            val first = queue[index]
            playAt(listOf(first) + (queue - first).shuffled(), 0)
        } else playAt(queue, index)
    }

    /**
     * Plays the item picked from a discovery list (recommended, popular, a search).
     * Where the platform recommends what comes next ([VideoSource.related]), the queue is the item plus
     * [RELATED_COUNT] of those, topped up again when the last one starts; otherwise the list is the queue.
     * Live streams play alone (the other rooms of a list are not "up next").
     */
    fun playBrowsed(list: List<VideoItem>, index: Int) {
        val item = list.getOrNull(index) ?: return
        when {
            item.source.live -> playQueue(listOf(item))
            sources[item.source]?.supportsRelated == true -> {
                playQueue(listOf(item))
                relatedMode = true
                browsedFrom = list to index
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
        if (next != null) {
            keepBlocked = own
            listPager = ListPager(next, page)
        }
    }

    private var keepBlocked = false

    /** The rest of the list being played ([playInOrder]); null when there is none. */
    private var listPager: ListPager? = null
        set(value) {
            field = value
            _state.update { it.copy(endless = value != null || relatedMode) }
        }

    /** The queue is topped up with the platform's recommendations ([playBrowsed]), endlessly. */
    private var relatedMode = false
        set(value) {
            field = value
            if (!value) usedSeeds.clear()
            _state.update { it.copy(endless = value || listPager != null) }
        }
    /** The list a related queue was started from: played as before if the platform recommends nothing. */
    private var browsedFrom: Pair<List<VideoItem>, Int>? = null
    private var relatedJob: Job? = null
    /** Queue items whose recommendations were already added ([keyOf]). */
    private val usedSeeds = HashSet<String>()

    /** Item [i] of a queue ending at [last] started: an endless queue gets more before it runs out. */
    private fun topUp(i: Int, last: Int) {
        // List pages are asked for a little early, so a failed request has another chance.
        if (i >= last - (if (listPager != null) LIST_AHEAD else 0)) exploreMore()
    }

    /** The next page of the list being played ([playInOrder]). */
    private fun loadListPage(pager: ListPager) {
        relatedJob = scope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                val queue = _state.value.queue
                val found = withContext(Dispatchers.IO) {
                    pager.more(queue) { page ->
                        page.filterNot { item -> sources[item.source]?.let { it.isFolder(item) || (!keepBlocked && it.isBlocked(item)) } == true }
                    }
                }
                if (listPager !== pager) return@launch
                if (found.isNotEmpty()) {
                    val s = _state.value
                    unshuffled = unshuffled + found
                    applyQueue(QueueOps.Result(s.queue + if (s.shuffle) found.shuffled() else found, s.index))
                }
                if (pager.next == null) listPager = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline or refused: asked again when the next item starts or the queue is scrolled.
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    /**
     * More for an endless queue: the last item started, or the queue was scrolled to its end. A list
     * played in order goes on with its next page; a related queue gets more recommendations.
     * They come from the newest item not asked yet, so each batch leads further from the first pick
     * (an item with nothing new hands over to the one before it).
     */
    fun exploreMore() {
        if (relatedJob?.isActive == true) return
        listPager?.let { loadListPage(it); return }
        if (!relatedMode) return
        val source = { item: VideoItem -> sources[item.source]?.takeIf { it.supportsRelated } }
        relatedJob = scope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                // A few seeds at most per request: one with nothing new hands over to the next.
                repeat(MAX_SEEDS_PER_LOAD) {
                    val q = _state.value.queue
                    val seed = q.asReversed().firstOrNull { keyOf(it) !in usedSeeds && source(it) != null } ?: return@launch
                    val src = source(seed)!!
                    usedSeeds += keyOf(seed)
                    val found = runCatching { withContext(Dispatchers.IO) { src.related(seed) } }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                    val s = _state.value
                    if (!relatedMode) return@launch
                    val from = browsedFrom
                    browsedFrom = null
                    val picked = pickRelated(src.withoutBlocked(found), s.queue, RELATED_COUNT, src::isFolder)
                    if (picked.isNotEmpty()) {
                        unshuffled = unshuffled + picked
                        applyQueue(QueueOps.Result(s.queue + picked, s.index))
                        return@launch
                    }
                    if (from != null && s.queue.size == 1 && from.first.getOrNull(from.second)?.let(::keyOf) == keyOf(seed)) {
                        // Nothing recommended for the first pick: the list it came from plays on, as before.
                        relatedMode = false
                        unshuffled = from.first
                        applyQueue(QueueOps.Result(from.first, from.second))
                        return@launch
                    }
                }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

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
        unshuffled = queue
        relatedMode = place.related
        resumeAtMs = place.positionMs
        _state.update { it.copy(queue = queue, index = place.index, restored = true) }
    }

    /** Play was pressed on a restored queue: loads it where it was left. False when there is none. */
    fun startRestored(): Boolean {
        val s = _state.value
        if (!s.restored) return false
        picked = s.current
        playAt(s.queue, s.index)
        return true
    }

    /** Where playback is now, to come back to. */
    fun place(): QueuePlace {
        val s = _state.value
        val position = when {
            // The player is empty or still holds the item before.
            s.restored || s.loading -> resumeAtMs
            player.playbackState == Player.STATE_ENDED || player.currentMediaItem?.mediaId != s.current?.id -> 0
            else -> player.currentPosition
        }
        return QueuePlace(s.index, position, relatedMode)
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
        val stop = { _state.update { it.copy(loading = false, error = message, restored = player.mediaItemCount == 0) } }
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
            next()
            showBriefly(I18n.s.skippedUnplayable(item.title))
        }
        // Loading more of an endless queue normally happens when an item starts, which this one didn't.
        topUp(s.index, s.queue.lastIndex)
        if (s.upNext.isNotEmpty() || !s.endless) { skip(); return }
        _state.update { it.copy(loading = true) }
        scope.launch {
            relatedJob?.join()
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
    fun removeFromQueue(at: Int) {
        val s = _state.value
        val item = s.queue.getOrNull(at) ?: return
        val r = QueueOps.remove(s.queue, s.index, at)
        unshuffled = unshuffled - item
        when {
            r.queue.isEmpty() -> stopAll()
            r.currentRemoved -> playAt(r.queue, r.index)
            else -> applyQueue(r)
        }
    }

    /** Removes several queue entries (a multi-selection); see [removeFromQueue]. */
    fun removeAllFromQueue(at: Set<Int>) {
        val s = _state.value
        val gone = at.mapNotNull { s.queue.getOrNull(it) }
        if (gone.isEmpty()) return
        val r = QueueOps.removeAll(s.queue, s.index, at)
        unshuffled = gone.fold(unshuffled) { acc, item -> acc - item }
        when {
            r.queue.isEmpty() -> stopAll()
            r.currentRemoved -> playAt(r.queue, r.index)
            else -> applyQueue(r)
        }
    }

    fun moveInQueue(from: Int, to: Int) = applyQueue(QueueOps.move(_state.value.queue, _state.value.index, from, to))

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
        unshuffled = unshuffled + items
        applyQueue(QueueOps.playNext(s.queue, s.index, items))
    }

    /** Adds [items] at the end of the queue; starts them when nothing is playing. */
    fun addToQueue(items: List<VideoItem>) {
        if (items.isEmpty()) return
        val s = _state.value
        if (s.current == null) { playQueue(items); return }
        unshuffled = unshuffled + items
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

    /** Removes blocked items from the playing one onwards (the playing one too: the next starts). */
    fun dropBlocked() {
        val s = _state.value
        val gone = s.queue.indices.filterTo(HashSet()) { i ->
            i >= s.index && sources[s.queue[i].source]?.isBlocked(s.queue[i]) == true
        }
        if (gone.isNotEmpty()) removeAllFromQueue(gone)
    }

    /** Drops everything after the playing item. */
    fun clearUpcoming() {
        val s = _state.value
        unshuffled = unshuffled.filter { it in s.queue.take(s.index + 1) }
        applyQueue(QueueOps.clearUpcoming(s.queue, s.index))
    }

    private fun applyQueue(r: QueueOps.Result) {
        _state.update { it.copy(queue = r.queue, index = r.index) }
        // What plays next may have changed.
        dropQueuedUnlessNext()
        prefetched = null
        prefetchNext()
    }

    private fun stopAll() {
        resolveJob?.cancel()
        precacheJob?.cancel()
        relatedJob?.cancel()
        relatedMode = false
        listPager = null
        dropQueued()
        player.stop()
        player.clearMediaItems()
        unshuffled = emptyList()
        prefetched = null
        _state.update { it.copy(queue = emptyList(), index = -1, loading = false, error = null, restored = false) }
    }

    /** Plays [queue] in random order, with shuffle switched on. */
    fun playShuffled(queue: List<VideoItem>) {
        if (queue.isEmpty()) return
        _state.update { it.copy(shuffle = true) }
        playQueue(queue, queue.indices.random())
    }

    /** Shuffles or restores the tracks after the current one, without interrupting it. */
    fun toggleShuffle() {
        val s = _state.value
        val on = !s.shuffle
        val cur = s.current
        if (cur == null) { _state.update { it.copy(shuffle = on) }; return }
        if (on) {
            unshuffled = s.queue
            val rest = s.queue.drop(s.index + 1).shuffled()
            _state.update { it.copy(shuffle = true, queue = s.queue.take(s.index + 1) + rest) }
        } else {
            val original = unshuffled.ifEmpty { s.queue }
            val at = original.indexOf(cur)
            _state.update {
                if (at < 0) it.copy(shuffle = false) else it.copy(shuffle = false, queue = original, index = at)
            }
        }
        dropQueuedUnlessNext()
        prefetched = null
        prefetchNext()
    }

    /** Off → repeat all → repeat one → off. */
    fun cycleRepeat() {
        _state.update {
            it.copy(repeat = when (it.repeat) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF })
        }
        // Repeat one: the song must replay, not run on into the next one.
        if (_state.value.repeat == RepeatMode.ONE) dropQueued()
        prefetchNext()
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

    private fun playAt(queue: List<VideoItem>, index: Int, keepError: Boolean = false) {
        resolveJob?.cancel()
        // The player reads this item itself now; a half-written head would only be fetched twice.
        precacheJob?.cancel()
        // A lookup for the old "next" would finish after the jump and block the real next one.
        prefetchJob?.cancel()
        dropQueued()
        if (!keepError) {
            reconnectJob?.cancel()
            reconnectAttempts = 0
            stalls.reset()
        }
        val sameItem = _state.value.current?.let(::keyOf) == queue.getOrNull(index)?.let(::keyOf)
        // The position to resume at belongs to the item that was interrupted.
        if (!sameItem) resumeAtMs = 0
        // Leaving an item played past 90% counts as finishing it (an ended one was counted already).
        val leaving = _state.value
        if (!sameItem && player.playbackState != Player.STATE_ENDED && LaterLists.finished(player.currentPosition, player.duration)) {
            LaterLists.completes(leaving.queue, leaving.index)?.let(onFinished)
        }
        resolvedQuality = null
        // Loading is set before the player stops, so the media service sees "loading the next item"
        // when the stop reaches it and stays in the foreground (PlaybackService.onUpdateNotification).
        _state.update {
            it.copy(
                queue = queue, index = index, loading = true, error = if (keepError) it.error else null,
                noPicture = sameItem && it.noPicture, restored = false,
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
                    _state.update { it.copy(queue = q, index = i) }
                }
                val item = q[i]
                applyNetworkPolicy()
                StreamPolicy.safe = safeNext
                val useSafe = safeNext
                safeNext = false
                val readyEntry = prefetched?.takeIf { (k, at, _) ->
                    !useSafe && k == prefetchKey(item) && android.os.SystemClock.elapsedRealtime() - at < 20 * 60_000
                }
                val ready = readyEntry?.third
                prefetched = null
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
                resolvedAt = readyEntry?.second ?: android.os.SystemClock.elapsedRealtime()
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
                player.playWhenReady = playAllowed()
                _state.update { it.copy(loading = false) }
                topUp(i, q.lastIndex)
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

    private fun keyOf(item: VideoItem) = "${item.source}:${item.id}:${item.part}"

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

    /** A prefetched stream is only reused when it was resolved with the same quality rules. */
    private fun prefetchKey(item: VideoItem) = "${keyOf(item)}:${StreamPolicy.maxHeight}:${StreamPolicy.audioOnly}"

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
    private var prefetched: Triple<String, Long, PlayableStream>? = null
    private var prefetchJob: Job? = null

    private val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
    private val online = MutableStateFlow(true)
    /** Mobile data / hotspot (pay-per-byte) vs. Wi-Fi: picks which quality setting applies. */
    private val metered = MutableStateFlow(connectivity?.isActiveNetworkMetered ?: false)
        .also { StreamPolicy.metered = it.value }
    val onMeteredNetwork: StateFlow<Boolean> = metered.asStateFlow()

    init {
        // Watch the network: wake a pending reconnect as soon as it's back; a new network
        // (e.g. phone hotspot -> Wi-Fi) gets a fresh chance at full quality.
        runCatching {
            connectivity?.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                private var current: android.net.Network? = null
                override fun onAvailable(network: android.net.Network) {
                    if (current != null && current != network) {
                        StreamPolicy.capHeight = QualityLadder.steps.first()
                        stalls.reset()
                    }
                    current = network
                    online.value = true
                }
                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                    metered.value = !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    StreamPolicy.metered = metered.value
                }
                override fun onLost(network: android.net.Network) {
                    if (network == current) online.value = false
                }
            })
        }
    }

    init {
        // Quality setting changed, or Wi-Fi <-> mobile data: refetch the current video at the same second.
        scope.launch {
            combine(Settings.qualityWifi, Settings.qualityMobile, metered) { wifi, mobile, m -> if (m) mobile else wifi }
                .distinctUntilChanged()
                .collect { q ->
                    val s = _state.value
                    val was = resolvedQuality ?: return@collect
                    if (was == q || s.loading || s.current == null) return@collect
                    prefetched = null
                    resumeAtMs = player.currentPosition
                    playAt(s.queue, s.index)
                }
        }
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
            playAt(now.queue, now.index, keepError = true)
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
        resumeAtMs = player.currentPosition
        playAt(s.queue, s.index)
        showBriefly(I18n.s.qualityLowered(lower))
    }

    /**
     * While this item plays, get the next one ready so "next" starts almost instantly: look its stream
     * up, write its first seconds into the disk cache, and (songs) append it to the player so it follows
     * without a gap.
     */
    private fun prefetchNext() {
        val s = _state.value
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
        prefetched?.takeIf { it.first == key }?.let { queueGapless(next, it.third); return }
        if (prefetchJob?.isActive == true) return
        prefetchJob = scope.launch {
            val source = sources[next.source] ?: return@launch
            // Multi-part videos get expanded at play time; only single items are prefetched.
            if (next.source == SourceId.BILIBILI || next.source == SourceId.BILI_MUSIC) {
                if (next.part == null) return@launch
            }
            val stream = runCatching { withContext(Dispatchers.IO) { source.resolve(next) } }.getOrNull() ?: return@launch
            prefetched = Triple(key, android.os.SystemClock.elapsedRealtime(), stream)
            precache(next, stream)
            queueGapless(next, stream)
        }
    }

    private var precacheJob: Job? = null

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
            }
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

    /** The song appended to the player for gapless playback ([keyOf]), and its stream. */
    private var queued: String? = null
    private var queuedStream: PlayableStream? = null

    /**
     * Songs only: appends the next one to the player, which then loads it near the end of this one and
     * plays it without a gap. Videos keep starting one by one (quality, picture and the driving lock are
     * settled per video).
     */
    private fun queueGapless(next: VideoItem, stream: PlayableStream) {
        val s = _state.value
        val cur = s.current ?: return
        if (s.loading || queued != null || player.mediaItemCount != 1 || s.repeat == RepeatMode.ONE) return
        if (!cur.source.music || !next.source.music || stream.live || s.noPicture != stream.audioOnly) return
        if (s.queue.getOrNull(s.index + 1)?.let(::keyOf) != keyOf(next)) return
        queued = keyOf(next)
        queuedStream = stream
        player.addMediaSource(buildMediaSource(stream, next))
    }

    /** The appended song started (on its own at the end, or by a seek): it becomes the current item. */
    private fun advanceToQueued(ended: Boolean) {
        val s = _state.value
        val stream = queuedStream
        val key = queued
        queued = null
        queuedStream = null
        player.removeMediaItem(0)
        val i = s.index + 1
        if (stream == null || s.queue.getOrNull(i)?.let(::keyOf) != key) {
            // Shouldn't happen (queue edits drop the appended song); start the right item the normal way.
            next()
            return
        }
        if (ended) LaterLists.completes(s.queue, s.index)?.let(onFinished)
        reconnectJob?.cancel()
        reconnectAttempts = 0
        stalls.reset()
        resolvedQuality = null
        prefetched = null
        loadControl.fastStart = true
        _state.update { it.copy(index = i, error = null, noPicture = stream.audioOnly) }
        pokeInfo()
        topUp(i, s.queue.lastIndex)
        prefetchNext()
    }

    /** Takes the appended song out of the player again (the queue or repeat mode changed). */
    private fun dropQueued() {
        if (queued == null) return
        queued = null
        queuedStream = null
        if (player.mediaItemCount > 1) player.removeMediaItems(1, player.mediaItemCount)
    }

    private fun dropQueuedUnlessNext() {
        val s = _state.value
        if (queued != s.queue.getOrNull(s.index + 1)?.let(::keyOf)) dropQueued()
    }

    /** Subtitles on (preferred language, else the first track) / off. */
    fun toggleSubtitles() {
        pokeInfo()
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val showing = groups.any { it.isSelected }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            if (showing || groups.isEmpty()) {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                val lang = Settings.subtitleLanguage()
                val match = groups.firstOrNull { g ->
                    g.getTrackFormat(0).language?.let { it.startsWith(lang.substringBefore('-'), ignoreCase = true) } == true
                } ?: groups.first()
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                setOverrideForType(TrackSelectionOverride(match.mediaTrackGroup, 0))
            }
        }.build()
    }

    /** Off -> each available language -> off. The language choice sticks for following videos. */
    fun cycleSubtitles() {
        pokeInfo()
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        if (groups.isEmpty()) return
        val current = groups.indexOfFirst { it.isSelected }
        val next = groups.getOrNull(current + 1)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            if (next == null) {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                setPreferredTextLanguage(null)
            } else {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                setPreferredTextLanguage(next.getTrackFormat(0).language)
                setOverrideForType(TrackSelectionOverride(next.mediaTrackGroup, 0))
            }
        }.build()
    }

    private fun label(group: Tracks.Group): String {
        val f = group.getTrackFormat(0)
        return f.label ?: f.language ?: "Subtitles"
    }

    fun next() {
        val s = _state.value
        when {
            s.index + 1 < s.queue.size -> playAt(s.queue, s.index + 1)
            s.repeat == RepeatMode.ALL && s.queue.isNotEmpty() -> playAt(s.queue, 0)
        }
    }

    fun previous() {
        val s = _state.value
        if (player.currentPosition > 5_000 || s.index <= 0) player.seekTo(0) else playAt(s.queue, s.index - 1)
    }

    fun togglePause() {
        pokeInfo()
        if (player.playWhenReady) {
            player.pause()
            return
        }
        if (!playAllowed()) return
        if (startRestored()) return
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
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
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled).build()
    }

    /** Play is refused only while driving with audio-only off (the parked-only lock), unless the phone shows the video. */
    fun playAllowed(): Boolean = _state.value.let { !it.drivingLocked || it.audioOnly || it.isMusic || it.phoneOpen }

    /** The app opened / left on the phone: while driving, a video plays only while the phone shows it. */
    fun setPhoneOpen(open: Boolean) {
        _state.update { it.copy(phoneOpen = open) }
        applyVideoTrack()
        val s = _state.value
        if (!open && s.drivingLocked && !s.audioOnly && !s.isMusic) player.pause()
    }

    fun setInCarDevice(value: Boolean) = _state.update { it.copy(inCarDevice = value) }

    fun setOnCarDisplay(value: Boolean) {
        _state.update { it.copy(onCarDisplay = value) }
        applyVideoTrack()
    }

    private fun httpFactory(stream: PlayableStream): DataSource.Factory = OkHttpDataSource.Factory(http)
        .setUserAgent(stream.headers["User-Agent"] ?: DESKTOP_UA)
        .setDefaultRequestProperties(stream.headers - "User-Agent")

    private fun buildMediaSource(stream: PlayableStream, item: VideoItem): MediaSource {
        // Single files (songs, most videos, podcast episodes) go through the disk cache. Live streams,
        // radio and adaptive manifests (expiring links inside) are always fetched fresh.
        val cacheable = !stream.live && !item.source.live && item.source != SourceId.RADIO &&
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
            .setMediaId(item.id)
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
        /** Recommendations added to a related queue at a time. */
        const val RELATED_COUNT = 10
        /** A list played in order loads its next page when this many items are left. */
        const val LIST_AHEAD = 2
        /** Items asked for recommendations, at most, before a load gives up (none had anything new). */
        const val MAX_SEEDS_PER_LOAD = 3
    }
}
