package app.pitstop.video.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import app.pitstop.video.car.CarConnections
import app.pitstop.video.core.I18n
import app.pitstop.video.core.Settings
import app.pitstop.video.graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.pitstop.video.ui.MainActivity

/**
 * Keeps playback alive when the phone screen is off or the user switches apps. Media3 turns this
 * into a foreground service with a media notification while something plays, which also gives
 * lock-screen, Bluetooth / headset button and picture-in-picture controls.
 *
 * It is also the app's media library ([MediaLibrary], [LibraryCallback]): Android Auto's media app,
 * Assistant ("play ...") and other media browsers list the user's lists and music platforms, search
 * them and play from them, also while driving.
 *
 * The session wraps [PlaybackHub]'s single player; the hub keeps owning (and never releases) it.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var carWatch: CoroutineScope? = null
    private var carType: LiveData<Int>? = null
    private var carTypeObserver: Observer<Int>? = null

    private val skipButtons get() = listOf(
        CommandButton.Builder(CommandButton.ICON_PREVIOUS).setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
            .setSlots(CommandButton.SLOT_BACK).setDisplayName(I18n.s.previous).build(),
        CommandButton.Builder(CommandButton.ICON_NEXT).setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
            .setSlots(CommandButton.SLOT_FORWARD).setDisplayName(I18n.s.next).build(),
    )

    override fun onCreate() {
        super.onCreate()
        val hub = graph.hub
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val player = HubPlayer(hub)
        // Connected to Android Auto (whether or not this app is open on the car screen): see HubPlayer.inCar.
        carTypeObserver = Observer<Int> { player.inCar = it == CarConnection.CONNECTION_TYPE_PROJECTION }.also { o ->
            carType = CarConnection(this).type.also { it.observeForever(o) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        carWatch = scope
        val library = MediaLibrary(GraphLibraryData(graph))
        session = MediaLibrarySession.Builder(this, player, LibraryCallback(library, hub, scope))
            .setSessionActivity(open)
            // Previous / next named explicitly: the session then tells Android Auto (and other media cards)
            // to keep the back / forward slots for skip actions (SESSION_EXTRAS_KEY_SLOT_RESERVATION_*), so
            // the car can't fill them with its own ±10 s seek buttons.
            .setMediaButtonPreferences(skipButtons)
            .setSessionExtras(Bundle().apply {
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
            })
            .build()
            // Media3 runs the notification and the foreground service only for sessions added to the service,
            // and adds one by itself only when a controller binds to it. In the car (and often on the phone)
            // none does, so the service never went to the foreground: Android then counted the app as
            // background and refused it audio focus (no sound after switching apps, play did nothing).
            .also(::addSession)
        // A car connecting or leaving changes whether the service must stay in the foreground.
        scope.launch {
            CarConnections.open.map { it > 0 }.distinctUntilChanged().drop(1).collect {
                session?.let { s -> runCatching { onUpdateNotification(s, false) } }
            }
        }
        // Lists changed on the phone (or the language, or the platforms shown): media browsers reload them.
        scope.launch {
            val app = graph
            combine(
                I18n.language, app.playlists.playlists, app.later.items,
                app.history.entries.map { list -> list.map { it.item } }.distinctUntilChanged(),
                combine(Settings.sourceOrder, Settings.hiddenSources) { order, hidden -> order to hidden },
            ) { _, _, _, _, _ -> }
                .drop(1)
                .collectLatest {
                    delay(1_000)
                    val s = session ?: return@collectLatest
                    val nodes = listOf(LibraryNode.Root, LibraryNode.More, LibraryNode.Playlists, LibraryNode.Later(false), LibraryNode.Later(true), LibraryNode.History) +
                        app.playlists.playlists.value.map { LibraryNode.Playlist(it.id) }
                    nodes.forEach { n -> s.notifyChildrenChanged(MediaIds.encode(n), library.localChildren(n)?.size ?: 0, null) }
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /**
     * Between two items the hub stops the player while it fetches the next stream, and Media3 would
     * then leave the foreground. Android 17 refuses audio (focus, playback) to a background app without
     * a foreground service, so in the background the next song never started: music "paused" by itself.
     * While the hub loads an item it is meant to play, the service stays in the foreground.
     *
     * The same refusal hit Mirror Video in the car: playback started from the car screen, and once another
     * app was in front there (Maps, Phone, ...) the app counted as background, so the next item or a
     * resume was refused audio focus ("TAKE_AUDIO_FOCUS rejected, bg" in appops): no sound, play did
     * nothing. Starting the foreground service again from there is refused too. So while a car is
     * connected and something is queued, the service never leaves the foreground, paused or not.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val s = graph.hub.state.value
        val carKeepsForeground = CarConnections.open.value > 0 && s.current != null
        super.onUpdateNotification(session, startInForegroundRequired || (s.loading && s.wantsToPlay) || carKeepsForeground)
    }

    override fun onDestroy() {
        carWatch?.cancel()
        carTypeObserver?.let { o -> carType?.removeObserver(o) }
        carWatch = null
        // Only the session is ours; the player belongs to PlaybackHub.
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        /** Start (or keep) the service; harmless if already running or if the OS refuses. */
        fun start(context: Context) {
            runCatching { context.startService(Intent(context, PlaybackService::class.java)) }
        }
    }
}

/**
 * The hub plays one item at a time and keeps the queue itself, so next / previous from the
 * notification, lock screen, headset or the phone's video controls are routed to the hub. Play
 * respects the driving lock. [forSession]: the media session (no ±10 s, see [hidden]); false for the
 * phone's PlayerView, whose rewind / fast-forward buttons stay.
 */
@OptIn(UnstableApi::class)
internal class HubPlayer(private val hub: PlaybackHub, private val forSession: Boolean = true) : ForwardingPlayer(hub.player) {
    private val extra = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        ).build()

    /**
     * Android Auto's media card (and some notifications) show -10 s / +10 s instead of previous / next
     * whenever seeking back / forward is offered, so it isn't: those buttons switch songs and videos.
     * While the phone is connected to Android Auto ([inCar]) seeking to a position isn't offered either:
     * the car's media card built its ±10 s from that too (0.8.1-0.8.6). Away from the car the lock screen
     * and notification keep their draggable progress bar. The phone and car player screens use their own
     * player and always seek.
     */
    private fun hidden(): IntArray = when {
        // The speed is the hub's own setting (PlaybackSpeed, 1× for songs and live), not the video view's settings menu.
        !forSession -> intArrayOf(Player.COMMAND_SET_SPEED_AND_PITCH)
        inCar -> intArrayOf(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        else -> intArrayOf(Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD)
    }

    /** Phone connected to Android Auto (set by [PlaybackService]); see [hidden]. */
    var inCar = false
        set(value) {
            if (field == value) return
            field = value
            val commands = availableCommands
            wrapped.values.toList().forEach { it.onAvailableCommandsChanged(commands) }
        }

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon().addAll(extra).removeAll(*hidden()).build()

    override fun isCommandAvailable(command: Int): Boolean =
        command !in hidden() && (extra.contains(command) || super.isCommandAvailable(command))

    /**
     * The session learns about command changes from player events, and ForwardingPlayer passes on the
     * inner player's commands there (seek ±10 s, no next / previous for a single item), which made the
     * car's media card show ±10 s anyway. Listeners get this player's commands instead.
     */
    private val wrapped = HashMap<Player.Listener, Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        if (listener in wrapped) return
        val w = CommandsListener(listener) { availableCommands }
        wrapped[listener] = w
        super.addListener(w)
    }

    override fun removeListener(listener: Player.Listener) {
        wrapped.remove(listener)?.let { super.removeListener(it) }
    }

    /**
     * Media browsers hand the session the items they picked; [LibraryCallback] already had the hub play
     * them, and the hub owns the queue. Items set or added on the player itself would replace what the
     * hub loaded, so they are ignored.
     */
    override fun setMediaItems(mediaItems: MutableList<MediaItem>) = Unit
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) = Unit
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) = Unit
    override fun setMediaItem(mediaItem: MediaItem) = Unit
    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) = Unit
    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) = Unit
    override fun addMediaItem(mediaItem: MediaItem) = Unit
    override fun addMediaItem(index: Int, mediaItem: MediaItem) = Unit
    override fun addMediaItems(mediaItems: MutableList<MediaItem>) = Unit
    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) = Unit

    override fun hasNextMediaItem(): Boolean = hub.state.value.upNext.isNotEmpty()
    override fun hasPreviousMediaItem(): Boolean = true

    override fun seekToNext() = hub.next()
    override fun seekToNextMediaItem() = hub.next()
    override fun seekToPrevious() = hub.previous()
    override fun seekToPreviousMediaItem() = hub.previous()

    override fun play() {
        if (hub.playAllowed() && !hub.startRestored() && !hub.playAfterSleep() && !hub.retryFailed()) super.play()
    }

    /**
     * While the hub fetches the next item's stream the player is stopped but still holds the previous
     * item. A play button (PlayerView, notification) prepares an idle player, which played that old
     * item again; then the press only marks "play", and the new item starts when it is ready.
     */
    override fun prepare() {
        // A queue from last time has nothing in the player yet: play() loads it.
        // An item that failed is fetched again: the player may still hold the one before it.
        if (!hub.state.value.loading && !hub.state.value.restored && !hub.retryFailed()) super.prepare()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady && hub.playAllowed() && (hub.startRestored() || hub.retryFailed())) return
        if (!playWhenReady || hub.playAllowed()) super.setPlayWhenReady(playWhenReady)
    }
}

/**
 * Passes every event on to [l], except that available commands are [commands]. Written out by hand:
 * Kotlin's `by` delegation skips the interface's Java default methods, which would drop every event.
 */
@OptIn(UnstableApi::class)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal class CommandsListener(private val l: Player.Listener, private val commands: () -> Player.Commands) : Player.Listener {
    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = l.onAvailableCommandsChanged(commands())
    override fun onEvents(player: Player, events: Player.Events) = l.onEvents(player, events)
    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = l.onTimelineChanged(timeline, reason)
    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = l.onMediaItemTransition(mediaItem, reason)
    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = l.onTracksChanged(tracks)
    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = l.onMediaMetadataChanged(mediaMetadata)
    override fun onPlaylistMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = l.onPlaylistMetadataChanged(mediaMetadata)
    override fun onIsLoadingChanged(isLoading: Boolean) = l.onIsLoadingChanged(isLoading)
    override fun onLoadingChanged(isLoading: Boolean) = l.onLoadingChanged(isLoading)
    override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) = l.onTrackSelectionParametersChanged(parameters)
    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) = l.onPlayerStateChanged(playWhenReady, playbackState)
    override fun onPlaybackStateChanged(playbackState: Int) = l.onPlaybackStateChanged(playbackState)
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = l.onPlayWhenReadyChanged(playWhenReady, reason)
    override fun onPlaybackSuppressionReasonChanged(reason: Int) = l.onPlaybackSuppressionReasonChanged(reason)
    override fun onIsPlayingChanged(isPlaying: Boolean) = l.onIsPlayingChanged(isPlaying)
    override fun onRepeatModeChanged(repeatMode: Int) = l.onRepeatModeChanged(repeatMode)
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = l.onShuffleModeEnabledChanged(shuffleModeEnabled)
    override fun onPlayerError(error: androidx.media3.common.PlaybackException) = l.onPlayerError(error)
    override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) = l.onPlayerErrorChanged(error)
    override fun onPositionDiscontinuity(reason: Int) = l.onPositionDiscontinuity(reason)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) =
        l.onPositionDiscontinuity(oldPosition, newPosition, reason)
    override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) = l.onPlaybackParametersChanged(playbackParameters)
    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) = l.onSeekBackIncrementChanged(seekBackIncrementMs)
    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) = l.onSeekForwardIncrementChanged(seekForwardIncrementMs)
    override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) = l.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
    override fun onAudioSessionIdChanged(audioSessionId: Int) = l.onAudioSessionIdChanged(audioSessionId)
    override fun onAudioAttributesChanged(audioAttributes: androidx.media3.common.AudioAttributes) = l.onAudioAttributesChanged(audioAttributes)
    override fun onVolumeChanged(volume: Float) = l.onVolumeChanged(volume)
    override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = l.onSkipSilenceEnabledChanged(skipSilenceEnabled)
    override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) = l.onDeviceInfoChanged(deviceInfo)
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = l.onDeviceVolumeChanged(volume, muted)
    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) = l.onVideoSizeChanged(videoSize)
    override fun onSurfaceSizeChanged(width: Int, height: Int) = l.onSurfaceSizeChanged(width, height)
    override fun onRenderedFirstFrame() = l.onRenderedFirstFrame()
    override fun onCues(cues: List<androidx.media3.common.text.Cue>) = l.onCues(cues)
    override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) = l.onCues(cueGroup)
    override fun onMetadata(metadata: androidx.media3.common.Metadata) = l.onMetadata(metadata)
}
