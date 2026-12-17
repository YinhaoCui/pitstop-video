package app.pitstop.video

import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.ErrorLog
import app.pitstop.video.core.LoggedSource
import app.pitstop.video.local.PermissionSource
import app.pitstop.video.core.LaterStore
import app.pitstop.video.core.HistoryStore
import app.pitstop.video.core.followTarget
import app.pitstop.video.core.creatorsOf
import app.pitstop.video.core.PlaylistOps
import app.pitstop.video.update.AppUpdater
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.pitstop.video.car.VideoCarAppService
import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.bilibili.BiliCookieJar
import app.pitstop.video.bilibili.BiliSource
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlaylistStore
import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import java.io.File
import app.pitstop.video.core.ThumbnailLoader
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.buildHttpClient
import app.pitstop.video.core.orderedSources
import app.pitstop.video.core.shownSources
import app.pitstop.video.importer.PlaylistImport
import app.pitstop.video.importer.TrackMeta
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.VideoItem
import app.pitstop.video.download.Downloads
import app.pitstop.video.download.DriveUploader
import app.pitstop.video.newpipe.PeerTubeSource
import app.pitstop.video.newpipe.SoundCloudSource
import app.pitstop.video.newpipe.BandcampSource
import app.pitstop.video.podcast.PodcastSource
import app.pitstop.video.radio.RadioSource
import app.pitstop.video.bilibili.BiliLiveSource
import app.pitstop.video.live.TwitchSource
import app.pitstop.video.live.DouyuSource
import app.pitstop.video.local.LocalSource
import app.pitstop.video.local.LocalMusicSource
import app.pitstop.video.bilibili.BiliMusicSource
import app.pitstop.video.core.CompositeCookieJar
import app.pitstop.video.gdrive.DriveAccount
import app.pitstop.video.gdrive.DriveSource
import app.pitstop.video.gdrive.DrivePicker
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.lyrics.LyricsFinder
import app.pitstop.video.live.LiveChatClient
import app.pitstop.video.netease.NeteaseCookieJar
import app.pitstop.video.netease.NeteaseSource
import app.pitstop.video.youtube.YouTubeMusicSource
import app.pitstop.video.player.DrivingMonitor
import app.pitstop.video.player.PlaybackHub
import app.pitstop.video.player.QueueMemory
import app.pitstop.video.player.HistoryTracker
import app.pitstop.video.core.QueueStore
import app.pitstop.video.youtube.NewPipeDownloader
import app.pitstop.video.youtube.YouTubeAccount
import app.pitstop.video.youtube.YouTubeSource
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe

class PitstopApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        val settingsPrefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        I18n.init(settingsPrefs)
        Settings.init(settingsPrefs)
        ErrorLog.init(File(filesDir, "errors.json"))
        // A crash leaves a line in the error log (class and place only) before Android's own handling.
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val at = e.stackTrace.firstOrNull { it.className.startsWith("app.pitstop") }
                ErrorLog.record("app", "crash", e.javaClass.name + (at?.let { " at ${it.fileName}:${it.lineNumber}" } ?: ""))
            }
            before?.uncaughtException(thread, e)
        }
        graph = AppGraph(this)
        // Android Automotive OS runs the app's own screens; the Android Auto (projection) service is unused there.
        if (graph.isAutomotiveOs) {
            val carService = ComponentName(this, VideoCarAppService::class.java)
            if (packageManager.getComponentEnabledSetting(carService) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                packageManager.setComponentEnabledSetting(
                    carService,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::graph.isInitialized) graph.thumbnails.trimMemory(level)
    }
}

/** Hand-wired singletons shared by the phone UI and the Android Auto session. */
class AppGraph(app: Application) {
    val biliCookies = BiliCookieJar(app.getSharedPreferences("bilibili", Context.MODE_PRIVATE))
    val neteaseCookies = NeteaseCookieJar(app.getSharedPreferences("netease", Context.MODE_PRIVATE))
    val http = buildHttpClient(CompositeCookieJar(listOf(biliCookies, neteaseCookies)), app.cacheDir)
    val neteaseApi = NeteaseApi(http, neteaseCookies)
    val driveAccount = DriveAccount(app)
    val drivePicker = DrivePicker(app, http)
    val driveSource = DriveSource(app, driveAccount, http, drivePicker)
    val biliApi = BiliApi(http, biliCookies, app.cacheDir)
    val youTubeAccount = YouTubeAccount(app, http)
    val thumbnails = ThumbnailLoader(app, http)
    val driving = DrivingMonitor(app)
    val playlists = PlaylistStore(File(app.filesDir, "playlists.json"))
    val updater = AppUpdater(app, http)
    val creators = CreatorStore(File(app.filesDir, "creators.json"))
        .also { Blocklist.init(File(app.filesDir, "blocked.json")) }
    /** Watch later / Listen later: a section of its own, not a playlist. */
    val later = LaterStore(File(app.filesDir, "later.json"))
    /** Recently played and resume positions, on this device only. */
    val history = HistoryStore(File(app.filesDir, "history.json"))
    /** Timed lyrics for the KTV view on the car screen. */
    val lyrics = LyricsFinder(http, neteaseApi)
    /** Live rooms' chat (弹幕) under the live player. */
    val liveChat = LiveChatClient(http, biliApi)

    val sources: List<VideoSource> = listOf(
        YouTubeSource(youTubeAccount),
        BiliSource(biliApi, biliCookies),
        PeerTubeSource(),
        LocalSource(app),
        BiliMusicSource(biliApi, biliCookies) { song -> playElsewhere(song) },
        YouTubeMusicSource(youTubeAccount),
        NeteaseSource(neteaseApi, neteaseCookies),
        SoundCloudSource(),
        BandcampSource(),
        PodcastSource(http),
        RadioSource(http),
        driveSource,
        LocalMusicSource(app),
        BiliLiveSource(http, biliCookies),
        TwitchSource(http),
        DouyuSource(app, http),
        // Each platform's failures go to the error log; the on-device ones only read the phone's own files.
    ).map { if (it is PermissionSource) it else LoggedSource(it) }

    @Volatile private var cachedOrderKey: List<SourceId>? = null
    @Volatile private var cachedOrdered: List<VideoSource> = sources

    /** [sources] in the user's platform order (Settings → Platforms). */
    private val orderedSources: List<VideoSource>
        get() {
            val order = Settings.sourceOrder.value
            if (order === cachedOrderKey) return cachedOrdered
            return orderedSources(sources, order) { it.id }.also {
                cachedOrdered = it
                cachedOrderKey = order
            }
        }
    val videoSources: List<VideoSource> get() = orderedSources.filter { !it.id.music && !it.id.live }
    val liveSources: List<VideoSource> get() = orderedSources.filter { it.id.live }
    val shownLiveSources: List<VideoSource> get() = shownSources(liveSources, Settings.hiddenSources.value) { it.id }
    val musicSources: List<VideoSource> get() = orderedSources.filter { it.id.music }
    /** What the Video / Music bars show: the user's platform choice (Settings → Platforms). */
    val shownVideoSources: List<VideoSource> get() = shownSources(videoSources, Settings.hiddenSources.value) { it.id }
    val shownMusicSources: List<VideoSource> get() = shownSources(musicSources, Settings.hiddenSources.value) { it.id }

    fun source(id: SourceId): VideoSource = sources.first { it.id == id }

    /** Playlist import from links (NetEase, QQ, Kugou, Spotify, Apple Music, YouTube, Bilibili), text and files. */
    val importer by lazy { PlaylistImport(http, biliApi, neteaseApi, ::source) }

    /** A song one platform can't play here (e.g. Bilibili's mainland-only licensed songs), from YouTube Music or NetEase. */
    private suspend fun playElsewhere(song: VideoItem): PlayableStream? {
        val track = TrackMeta(song.title, listOfNotNull(song.author), durationSec = song.durationSec)
        // One platform at a time: a match that can't be played here either (NetEase is often
        // mainland-only too) moves on to the next platform.
        for (platform in listOf(SourceId.YT_MUSIC, SourceId.NETEASE)) {
            val match = importer.match(track, listOf(platform)).item ?: continue
            val stream = runCatching { source(platform).resolve(match) }
                .onFailure { android.util.Log.i("PlayElsewhere", "$platform can't play ${match.title}: ${it.message}") }
                .getOrNull()
            if (stream != null) return stream
        }
        return null
    }

    /** Downloads to the phone (Download/Pitstop) and / or Google Drive. */
    val downloads by lazy { Downloads(app, http, ::source, DriveUploader(app, http, drivePicker)) }

    private val devicePrefs = app.getSharedPreferences("device", Context.MODE_PRIVATE)

    /** Android Automotive OS (Google built-in cars): the app runs directly on the car screen. */
    val isAutomotiveOs: Boolean = app.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)

    /** True when this device is a car screen, so on-device playback obeys the parked-only lock. */
    var inCarDevice: Boolean
        get() = isAutomotiveOs || devicePrefs.getBoolean("in_car_device", false)
        set(value) {
            devicePrefs.edit().putBoolean("in_car_device", value).apply()
            hub.setInCarDevice(isAutomotiveOs || value)
        }

    /** Created lazily on the main thread (ExoPlayer must be built on a Looper thread). */
    val hub: PlaybackHub by lazy {
        PlaybackHub(app, sources.associateBy { it.id }, http, driving).also {
            it.setInCarDevice(inCarDevice)
            it.onFinished = later::finished
            it.history = HistoryTracker(it, history).also(HistoryTracker::start)
            QueueMemory(it, QueueStore(File(app.filesDir, "queue.json"), File(app.filesDir, "queue_place.json"))).start()
        }
    }

    fun flushStores() {
        history.flush()
        playlists.flush()
        later.flush()
        creators.flush()
    }

    init {
        NewPipe.init(NewPipeDownloader(http))
        // Stars became follows: once, the creators of everything starred are followed (the playlist stays).
        if (Settings.takeStarredImport()) {
            val starred = playlists.get(PlaylistOps.STARRED)?.items.orEmpty()
            creators.addAll(creatorsOf(starred, creators.creators.value) { item -> source(item.source).followTarget(item) })
        }
    }
}

val Context.graph: AppGraph get() = (applicationContext as PitstopApp).graph
