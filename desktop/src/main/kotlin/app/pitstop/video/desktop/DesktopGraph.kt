package app.pitstop.video.desktop

import app.pitstop.video.core.Blocklist
import app.pitstop.video.core.LaterStore
import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.bilibili.BiliCookieJar
import app.pitstop.video.bilibili.BiliLiveSource
import app.pitstop.video.bilibili.BiliMusicSource
import app.pitstop.video.bilibili.BiliSource
import app.pitstop.video.core.CompositeCookieJar
import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.PlaylistStore
import app.pitstop.video.core.Settings
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.buildHttpClient
import app.pitstop.video.core.orderedSources
import app.pitstop.video.core.shownSources
import app.pitstop.video.importer.PlaylistImport
import app.pitstop.video.importer.TrackMeta
import app.pitstop.video.live.DouyuSource
import app.pitstop.video.live.TwitchSource
import app.pitstop.video.netease.NeteaseApi
import app.pitstop.video.netease.NeteaseCookieJar
import app.pitstop.video.netease.NeteaseSource
import app.pitstop.video.newpipe.BandcampSource
import app.pitstop.video.newpipe.PeerTubeSource
import app.pitstop.video.newpipe.SoundCloudSource
import app.pitstop.video.podcast.PodcastSource
import app.pitstop.video.radio.RadioSource
import app.pitstop.video.youtube.NewPipeDownloader
import app.pitstop.video.youtube.YouTubeAccount
import app.pitstop.video.youtube.YouTubeMusicSource
import app.pitstop.video.youtube.YouTubeSource
import org.schabi.newpipe.extractor.NewPipe
import java.io.File

/**
 * The desktop counterpart of the phone's AppGraph: the same platform code, minus what needs Android
 * (files on the device, Google Drive). Settings, cookies, playlists and follows live in [DataDirs].
 */
class DesktopGraph {
    init {
        val settings = DesktopContext.getSharedPreferences("settings", 0)
        I18n.init(settings)
        Settings.init(settings)
    }

    val biliCookies = BiliCookieJar(DesktopContext.getSharedPreferences("bilibili", 0))
    val neteaseCookies = NeteaseCookieJar(DesktopContext.getSharedPreferences("netease", 0))
    val http = buildHttpClient(CompositeCookieJar(listOf(biliCookies, neteaseCookies)))
    val neteaseApi = NeteaseApi(http, neteaseCookies)
    val biliApi = BiliApi(http, biliCookies, DataDirs.cache)
    val youTubeAccount = YouTubeAccount(DesktopContext, http)
    val playlists = PlaylistStore(File(DataDirs.root, "playlists.json"))
    val creators = CreatorStore(File(DataDirs.root, "creators.json"))
        .also { Blocklist.init(File(DataDirs.root, "blocked.json")) }
    /** Watch later / Listen later: its own section, not a playlist (same file format as the phone). */
    val later = LaterStore(File(DataDirs.root, "later.json"))
    val driveCloud = DriveCloud(DesktopContext.getSharedPreferences("gdrive_desktop", 0), http)
    val drive = DesktopDriveSource(DesktopContext.getSharedPreferences("gdrive_folders", 0), driveCloud)
    val computerMusic = ComputerMusicSource(DesktopContext.getSharedPreferences("music_folders", 0))

    val sources: List<VideoSource> = listOf(
        YouTubeSource(youTubeAccount),
        BiliSource(biliApi, biliCookies),
        PeerTubeSource(),
        BiliMusicSource(biliApi, biliCookies) { song -> playElsewhere(song) },
        YouTubeMusicSource(youTubeAccount),
        NeteaseSource(neteaseApi, neteaseCookies),
        SoundCloudSource(),
        BandcampSource(),
        PodcastSource(http),
        RadioSource(http),
        drive,
        computerMusic,
        BiliLiveSource(http, biliCookies),
        TwitchSource(http),
        DouyuSource(DesktopContext, http),
    )

    fun source(id: SourceId): VideoSource = sources.first { it.id == id }

    /** The platforms of one tab, in the user's order, without the hidden ones (same settings as the phone). */
    fun tabSources(tab: Tab): List<VideoSource> {
        val all = orderedSources(sources, Settings.sourceOrder.value) { it.id }.filter { tab.has(it.id) }
        return shownSources(all, Settings.hiddenSources.value) { it.id }
    }

    val importer by lazy { PlaylistImport(http, biliApi, neteaseApi, ::source) }

    /** A song one platform can't play here (Bilibili's mainland-only songs), from YouTube Music or NetEase. */
    private suspend fun playElsewhere(song: VideoItem): PlayableStream? {
        val track = TrackMeta(song.title, listOfNotNull(song.author), durationSec = song.durationSec)
        for (platform in listOf(SourceId.YT_MUSIC, SourceId.NETEASE)) {
            val match = importer.match(track, listOf(platform)).item ?: continue
            val stream = runCatching { source(platform).resolve(match) }.getOrNull()
            if (stream != null) return stream
        }
        return null
    }

    init {
        NewPipe.init(NewPipeDownloader(http))
    }
}

/** The three tabs of the phone app. */
enum class Tab {
    VIDEO, MUSIC, LIVE;

    fun has(id: SourceId) = when (this) {
        VIDEO -> !id.music && !id.live
        MUSIC -> id.music
        LIVE -> id.live
    }
}
