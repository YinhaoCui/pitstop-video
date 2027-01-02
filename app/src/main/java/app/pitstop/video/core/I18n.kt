package app.pitstop.video.core

import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-app UI language (independent of the system language). English is the default. */
enum class AppLanguage(val tag: String, val label: String) {
    EN("en", "English"),
    ZH("zh-CN", "简体中文"),
}

object I18n {
    private var prefs: SharedPreferences? = null
    private val _language = MutableStateFlow(AppLanguage.EN)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val en = Strings(AppLanguage.EN)
    private val zh = Strings(AppLanguage.ZH)

    fun forLanguage(lang: AppLanguage): Strings = if (lang == AppLanguage.ZH) zh else en

    /** Strings for the current language; read at render time by phone and car UIs. */
    val s: Strings get() = forLanguage(_language.value)

    fun init(p: SharedPreferences) {
        prefs = p
        _language.value = AppLanguage.entries.firstOrNull { it.name == p.getString("language", null) } ?: AppLanguage.EN
    }

    fun set(lang: AppLanguage) {
        prefs?.edit()?.putString("language", lang.name)?.apply()
        _language.value = lang
    }
}

val LocalStrings = staticCompositionLocalOf { I18n.forLanguage(AppLanguage.EN) }

/** Every user-visible text, English first, Simplified Chinese second. */
class Strings(val language: AppLanguage) {
    private fun t(en: String, zh: String) = if (language == AppLanguage.ZH) zh else en

    // Sources and feeds
    val youtube get() = "YouTube"
    val bilibili get() = t("Bilibili", "哔哩哔哩")
    val onThisDevice get() = t("On this device", "本机视频")
    val popular get() = t("Popular", "热门")
    val subscriptions get() = t("Subscriptions", "订阅")
    val liked get() = t("Liked videos", "赞过的视频")
    val watchLater get() = t("Watch later", "稍后观看")
    val history get() = t("History", "观看记录")
    val recommended get() = t("Recommended", "推荐")
    val following get() = t("Following", "关注动态")
    val allVideos get() = t("All videos", "全部视频")
    fun sourceName(id: SourceId) = when (id) {
        SourceId.YOUTUBE -> youtube
        SourceId.BILIBILI -> bilibili
        SourceId.LOCAL -> onThisDevice
        SourceId.BILI_MUSIC -> biliMusic
        SourceId.YT_MUSIC -> ytMusic
        SourceId.NETEASE -> netease
        SourceId.GDRIVE -> googleDrive
        SourceId.LOCAL_MUSIC -> musicOnDevice
        SourceId.SOUNDCLOUD -> "SoundCloud"
        SourceId.BILI_LIVE -> biliLive
        SourceId.TWITCH -> "Twitch"
        SourceId.DOUYU -> douyu
    }
    val biliLive get() = t("Bilibili Live", "B站直播")
    val douyu get() = t("Douyu", "斗鱼")
    val live get() = t("Live", "直播")
    val topCharts get() = t("Top charts", "排行榜")
    val newReleases get() = t("New releases", "新发布")
    val featured get() = t("Featured", "精选")
    val followingStreamers get() = t("Following", "关注")
    val followStreamer get() = t("Follow", "关注主播")
    val unfollowStreamer get() = t("Unfollow", "取消关注")
    val followed get() = t("Following", "已关注")
    val notLive get() = t("Not live", "未开播")
    val noFollowing get() = t("You don't follow anyone here yet. Tap a streamer's name, then Follow.", "还没有关注的主播。点主播名字，再点“关注主播”。")
    val followedInAccount get() = t("Followed in your account", "在账号中关注")
    val streamOffline get() = t("This channel isn't live right now.", "该主播当前未开播。")
    val liveUnavailable get() = t("Couldn't get this live stream; the site may have changed.", "无法获取直播流，网站可能已更改。")
    fun viewers(n: Long) = t(if (n >= 1000) "%.1fk watching".format(n / 1000.0) else "$n watching", if (n >= 10000) "%.1f万人观看".format(n / 10000.0) else "${n}人观看")

    // --- Strings for Bilibili Live + Twitch (add new ones here) ---

    // --- Strings for Douyu (add new ones here) ---


    // --- Categories & search ---
    val categories get() = t("Categories", "分类")
    val allCategories get() = t("All categories", "全部分类")
    val filterCategories get() = t("Filter categories", "筛选分类")
    val noCategories get() = t("No categories here.", "这里没有分类。")
    val recentSearches get() = t("Recent searches", "最近搜索")
    val clearHistory get() = t("Clear", "清除")
    val clearCategory get() = t("Clear category", "取消分类")
    val searchResults get() = t("Search results", "搜索结果")

    // --- Playlist import / export, search everywhere ---
    val importPlaylist get() = t("Import", "导入")
    val importTitle get() = t("Import a playlist", "导入歌单")
    val importHint get() = t("Paste a playlist link (NetEase, QQ Music, Spotify, YouTube, Bilibili) or a list of songs, one \"Artist - Title\" per line.", "粘贴歌单链接（网易云、QQ音乐、Spotify、YouTube、B站），或歌曲列表，每行一首“歌手 - 歌名”。")
    val importOpenFile get() = t("Open file", "打开文件")
    val importAsMusic get() = t("Songs", "歌曲")
    val importAsVideo get() = t("Videos", "视频")
    val importMatchOn get() = t("Find songs on", "在这些平台查找")
    val importStart get() = t("Import", "开始导入")
    val importReading get() = t("Reading the playlist…", "正在读取歌单…")
    fun importMatching(done: Int, total: Int) = t("Finding songs: $done / $total", "正在匹配歌曲：$done / $total")
    fun importSummary(found: Int, total: Int) = t("Found $found of $total", "找到 $found / $total")
    val importNotMatched get() = t("Not found", "未找到")
    val importSave get() = t("Save playlist", "保存歌单")
    val importName get() = t("Playlist name", "歌单名称")
    val importUnknownLink get() = t("This link isn't a playlist Pitstop can read.", "无法识别这个歌单链接。")
    val importNothingFound get() = t("No songs found in this text.", "没有在文本中找到歌曲。")
    val importText get() = t("Text", "文本")
    fun importedPlaylists(n: Int) = t("Imported $n playlist(s)", "已导入 $n 个歌单")
    fun importFrom(platform: String) = t("From $platform", "来自 $platform")
    val exportPlaylist get() = t("Export", "导出")
    val exportPitstop get() = t("Pitstop file (re-importable)", "Pitstop 文件（可再次导入）")
    val exportCsv get() = t("CSV spreadsheet", "CSV 表格")
    val exportText get() = t("Text (Artist - Title)", "文本（歌手 - 歌名）")
    val exportAll get() = t("Export all", "全部导出")
    val searchEverywhere get() = t("All platforms", "全部平台")
    val moreResults get() = t("More", "更多")
    val moreOptions get() = t("More options", "更多选项")

    // --- Category strings: Bilibili family (add new ones here) ---

    // --- Category strings: YouTube / YouTube Music / SoundCloud (add new ones here) ---
    val catTrending get() = t("Trending", "时下流行")
    val catTopics get() = t("Topics", "主题")
    val catGenres get() = t("Genres", "流派")
    val catMoods get() = t("Moods & activities", "心情与场景")

    /** YouTube trending kiosks and topic categories; null for an unknown key. */
    fun ytCategory(key: String): String? = when (key) {
        "Trending" -> t("Trending now", "时下流行")
        "trending_music" -> t("Trending music", "热门音乐")
        "trending_gaming" -> t("Trending gaming", "热门游戏")
        "trending_movies_and_shows" -> t("Movies & trailers", "电影与预告片")
        "trending_podcasts_episodes" -> t("Podcasts", "播客")
        "live" -> t("Live now", "正在直播")
        "news" -> t("News", "新闻")
        "sports" -> t("Sports", "体育")
        "music" -> t("Music", "音乐")
        "gaming" -> t("Gaming", "游戏")
        "comedy" -> t("Comedy", "搞笑")
        "education" -> t("Education", "教育")
        "science" -> t("Science & tech", "科技")
        "travel" -> t("Travel", "旅行")
        "cooking" -> t("Cooking", "美食")
        "cars" -> t("Cars", "汽车")
        "kids" -> t("Kids", "儿童")
        "documentary" -> t("Documentaries", "纪录片")
        "fitness" -> t("Fitness", "健身")
        "animals" -> t("Animals", "动物")
        "diy" -> t("DIY & crafts", "手工 DIY")
        "fashion" -> t("Fashion & beauty", "时尚美妆")
        else -> null
    }

    /** What a YouTube topic category (or a trending list once it runs out) searches for, in the app language. */
    fun ytTopicQuery(key: String): String = when (key) {
        "news" -> t("news today", "今日新闻")
        "sports" -> t("sports highlights", "体育集锦")
        "music" -> t("official music video", "音乐 MV")
        "gaming" -> t("gameplay", "游戏实况")
        "comedy" -> t("comedy", "搞笑视频")
        "education" -> t("explained", "知识科普")
        "science" -> t("science and technology", "科技")
        "travel" -> t("travel vlog", "旅行 vlog")
        "cooking" -> t("cooking recipe", "美食做法")
        "cars" -> t("car review", "汽车评测")
        "kids" -> t("kids cartoons", "儿童动画")
        "documentary" -> t("documentary", "纪录片")
        "fitness" -> t("workout", "健身")
        "animals" -> t("funny animals", "萌宠动物")
        "diy" -> t("DIY", "手工 DIY")
        "fashion" -> t("fashion", "时尚穿搭")
        "trailers" -> t("official trailer", "电影预告片")
        "podcasts" -> t("podcast", "播客")
        "live" -> t("live", "直播")
        "popular" -> t("trending", "热门")
        else -> ytCategory(key) ?: key
    }

    /** Music genre / mood names (YouTube Music, SoundCloud); null for an unknown key. */
    fun musicGenre(key: String): String? = when (key) {
        "pop" -> t("Pop", "流行")
        "rock" -> t("Rock", "摇滚")
        "hiphop" -> t("Hip-hop", "嘻哈说唱")
        "rnb" -> t("R&B & soul", "R&B 与灵魂乐")
        "jazz" -> t("Jazz", "爵士")
        "classical" -> t("Classical", "古典")
        "electronic" -> t("Electronic", "电子")
        "lofi" -> t("Lo-fi", "Lo-fi")
        "kpop" -> t("K-pop", "韩流")
        "cpop" -> t("C-pop", "华语流行")
        "jpop" -> t("J-pop", "日语流行")
        "mandopop" -> t("Mandopop", "国语流行")
        "cantopop" -> t("Cantopop", "粤语流行")
        "country" -> t("Country", "乡村")
        "metal" -> t("Metal", "金属")
        "soundtrack" -> t("Soundtracks", "影视原声")
        "folk" -> t("Folk", "民谣")
        "indie" -> t("Indie", "独立音乐")
        "alternative" -> t("Alternative", "另类")
        "blues" -> t("Blues", "蓝调")
        "reggae" -> t("Reggae", "雷鬼")
        "latin" -> t("Latin", "拉丁")
        "punk" -> t("Punk", "朋克")
        "ambient" -> t("Ambient", "氛围音乐")
        "dance" -> t("Dance & EDM", "舞曲与 EDM")
        "house" -> t("House", "浩室")
        "techno" -> t("Techno", "科技舞曲")
        "funk" -> t("Funk", "放克")
        "experimental" -> t("Experimental", "实验音乐")
        "world" -> t("World", "世界音乐")
        "acoustic" -> t("Acoustic", "原声")
        "kids" -> t("Kids", "儿歌")
        "workout" -> t("Workout", "健身")
        "chill" -> t("Chill", "放松")
        "focus" -> t("Focus", "专注")
        "sleep" -> t("Sleep", "睡眠")
        "party" -> t("Party", "派对")
        "romance" -> t("Romance", "浪漫情歌")
        "driving" -> t("Driving", "开车听")
        "happy" -> t("Feel good", "开心")
        "sad" -> t("Sad", "伤感")
        else -> null
    }

    /** What a music genre / mood searches for, in the app language. */
    fun musicGenreQuery(key: String): String = when (key) {
        "pop" -> t("pop hits", "流行歌曲")
        "rock" -> t("rock songs", "摇滚")
        "hiphop" -> t("hip hop", "说唱")
        "rnb" -> t("r&b soul", "R&B")
        "jazz" -> t("jazz", "爵士乐")
        "classical" -> t("classical music", "古典音乐")
        "electronic" -> t("electronic music", "电子音乐")
        "lofi" -> t("lofi", "lofi")
        "kpop" -> t("kpop", "kpop")
        "cpop" -> t("cpop", "华语流行")
        "jpop" -> t("jpop", "日语歌")
        "mandopop" -> t("mandopop", "国语流行歌曲")
        "cantopop" -> t("cantopop", "粤语歌")
        "country" -> t("country music", "乡村音乐")
        "metal" -> t("metal", "金属乐")
        "soundtrack" -> t("movie soundtrack", "影视原声")
        "folk" -> t("folk music", "民谣")
        "indie" -> t("indie", "独立音乐")
        "alternative" -> t("alternative rock", "另类摇滚")
        "blues" -> t("blues", "蓝调")
        "reggae" -> t("reggae", "雷鬼")
        "latin" -> t("latin hits", "拉丁音乐")
        "punk" -> t("punk rock", "朋克")
        "ambient" -> t("ambient", "氛围音乐")
        "dance" -> t("dance edm", "电音舞曲")
        "house" -> t("house music", "house 音乐")
        "techno" -> t("techno", "techno")
        "funk" -> t("funk", "放克")
        "experimental" -> t("experimental music", "实验音乐")
        "world" -> t("world music", "世界音乐")
        "acoustic" -> t("acoustic", "原声吉他")
        "kids" -> t("kids songs", "儿歌")
        "workout" -> t("workout music", "健身音乐")
        "chill" -> t("chill music", "放松音乐")
        "focus" -> t("focus music", "专注音乐")
        "sleep" -> t("sleep music", "助眠音乐")
        "party" -> t("party songs", "派对歌曲")
        "romance" -> t("love songs", "情歌")
        "driving" -> t("driving songs", "开车音乐")
        "happy" -> t("happy songs", "欢快歌曲")
        "sad" -> t("sad songs", "伤感歌曲")
        else -> musicGenre(key) ?: key
    }

    // --- Category strings: Twitch / Douyu (add new ones here) ---
    /** Douyu: the "everything in this area" entry heading each parent area (e.g. 网游竞技). */
    fun douyuAllOf(area: String) = t("All of $area", "全部$area")
    // --- Category strings: NetEase (add new ones here) ---
    // Playlist importers (QQ Music / Spotify)
    val importBadLink get() = t("This link is not a playlist that can be imported.", "这个链接不是可导入的歌单。")
    val importNotFound get() = t("Playlist not found, or it is private. Make it public and try again.", "歌单不存在或未公开，请设为公开后再试。")
    val importEmpty get() = t("No readable tracks in this playlist.", "这个歌单里没有可读取的歌曲。")
    val importFailed get() = t("Could not read the playlist right now. Try again later.", "暂时无法读取歌单，请稍后再试。")
    val backupDamaged get() = t("This Pitstop file is damaged or incomplete and can't be read.", "这个 Pitstop 文件已损坏或不完整，无法读取。")
    val saveFailed get() = t("Could not save the file.", "文件保存失败。")
    val neteaseCharts get() = t("Charts", "排行榜")

    // --- Strings for SoundCloud (add new ones here) ---
    val newAndHot get() = t("New & hot", "新歌热榜")
    val noAudioStream get() = t("No playable audio for this track.", "这首歌没有可播放的音频。")

    // Music
    val video get() = t("Video", "视频")
    val music get() = t("Music", "音乐")
    val biliMusic get() = t("Bilibili Music", "B站音乐")
    val ytMusic get() = "YouTube Music"
    val netease get() = t("NetEase Music", "网易云音乐")
    val googleDrive get() = "Google Drive"
    val musicOnDevice get() = t("On this phone", "本机音乐")
    val musicRanking get() = t("Music charts", "音乐排行")
    val musicHot get() = t("Hot songs", "热歌榜")
    val musicNew get() = t("New songs", "新歌榜")
    val musicRising get() = t("Rising", "飙升榜")
    val musicPlaylists get() = t("Playlists for you", "推荐歌单")
    val dailySongs get() = t("Daily picks", "每日推荐")
    val myPlaylists get() = t("My playlists", "我的歌单")
    val myVideoPlaylists get() = t("My playlists", "我的播放列表")
    val favourites get() = t("Favourites", "我的收藏")
    val topSongs get() = t("Top songs", "热门歌曲")
    val likedMusic get() = t("Liked music", "喜欢的音乐")
    val allMusic get() = t("All music", "全部音乐")
    val folders get() = t("Folders", "文件夹")
    val allSongs get() = t("All songs", "全部歌曲")
    val downloads get() = t("Downloads", "下载")
    val download get() = t("Download", "下载")
    val downloadTitle get() = t("Download", "下载")
    val downloadFormat get() = t("Format", "格式")
    val downloadAudioOnly get() = t("Audio only", "仅音频")
    fun downloadVideoP(p: Int) = t("Video ${p}p", "视频 ${p}p")
    val downloadSaveTo get() = t("Save to", "保存到")
    val downloadPhoneShort get() = t("Phone", "本机")
    // Sort & filter
    val sortFilter get() = t("Sort & filter", "排序与筛选")
    fun onPlatform(name: String) = t("From $name", "来自$name")
    val inThisList get() = t("In this list", "当前列表")
    val inThisListHint get() = t("Applies to what has loaded so far; more keeps loading as you scroll.", "作用于已加载的内容，继续下滑会加载更多。")
    val optSort get() = t("Sort by", "排序")
    val optLength get() = t("Length", "时长")
    val optUploaded get() = t("Uploaded", "上传时间")
    val optAny get() = t("Any", "不限")
    val optRelevance get() = t("Relevance", "综合")
    val optNewest get() = t("Newest", "最新发布")
    val optMostPlayed get() = t("Most played", "最多播放")
    val optMostViewed get() = t("Most viewed", "最多观看")
    val optTopRated get() = t("Top rated", "评分最高")
    val optMostDanmaku get() = t("Most danmaku", "最多弹幕")
    val optMostFavourited get() = t("Most favourited", "最多收藏")
    val optTopVoted get() = t("Top voted", "最多点赞")
    val optName get() = t("Name", "名称")
    val optRecentlyUpdated get() = t("Recently updated", "最近更新")
    val optLastHour get() = t("Last hour", "1 小时内")
    val optToday get() = t("Today", "今天")
    val optThisWeek get() = t("This week", "本周")
    val optThisMonth get() = t("This month", "本月")
    val optThisYear get() = t("This year", "今年")
    fun optUnderMin(n: Int) = t("Under $n min", "$n 分钟以下")
    fun optMinRange(a: Int, b: Int) = t("$a–$b min", "$a–$b 分钟")
    fun optOverMin(n: Int) = t("Over $n min", "$n 分钟以上")
    val sortAsListed get() = t("As listed", "默认顺序")
    val sortTitle get() = t("Title A–Z", "标题 A–Z")
    val sortAuthor get() = t("Creator", "作者")
    val sortShortest get() = t("Shortest first", "最短优先")
    val sortLongest get() = t("Longest first", "最长优先")
    val filterTextHint get() = t("Only titles or creators containing…", "仅显示标题或作者包含…")
    val filterPlatforms get() = t("Platforms", "平台")
    val filterReset get() = t("Reset", "重置")
    val keepThisOrder get() = t("Keep this order", "保存此顺序")
    val filterDone get() = t("Done", "完成")
    fun hiddenByFilters(n: Int) = t("$n hidden by filters", "$n 项被筛选隐藏")
    val biliSongUnavailable get() = t("Bilibili doesn't offer this song in your region, and it wasn't found on YouTube Music or NetEase.", "该歌曲在你所在地区无法通过哔哩哔哩播放，且未在 YouTube Music 或网易云音乐找到。")
    val downloadToPhoneOnly get() = t("This phone", "本机")
    val downloadToDriveOnly get() = "Google Drive"
    fun downloadFolder(name: String) = t("Folder: $name", "文件夹：$name")
    val downloadChangeFolder get() = t("Change", "更改")
    val downloadDefaultFolder get() = t("Default", "默认")
    val downloadPhoneDefault get() = "Download/Pitstop"
    val downloadDriveDefault get() = t("Pitstop (made by the app)", "Pitstop（应用自动创建）")
    val downloadFolders get() = t("Download folders", "下载文件夹")
    val drivePickAFolder get() = t("Pick a folder (not a file) in the Drive picker.", "请在 Drive 选择器中选择一个文件夹（而不是文件）。")
    fun downloadFolderLost(name: String) = t("Can't write to \"$name\" any more. Pick the phone folder again.", "无法再写入“$name”，请重新选择手机文件夹。")
    val downloadStart get() = t("Download", "开始下载")
    val downloadStarted get() = t("Download started. Progress is in Settings → Downloads and in the notification.", "已开始下载，进度见 设置 → 下载 和通知栏。")
    val downloadNothing get() = t("Nothing downloaded yet. Use the download button in the player, or in the + menu of a video or song.", "还没有下载。可在播放器中，或在视频、歌曲的 + 菜单中点击下载。")
    val downloadClearFinished get() = t("Clear finished", "清除已完成")
    val downloadOpen get() = t("Open", "打开")
    val downloadPreparing get() = t("Preparing download…", "正在准备下载…")
    val driveUploadSignIn get() = t("Allow Google Drive access to save downloads there.", "请允许访问 Google Drive 以保存下载。")
    val cantDownloadStream get() = t("This can't be downloaded (live or streaming-only).", "该内容无法下载（直播或仅支持在线播放）。")
    val cantMerge get() = t("This video's picture and sound can't be merged into one file.", "该视频的画面和声音无法合并为一个文件。")
    fun moreQueued(n: Int) = t("$n more queued", "还有 $n 个排队中")
    fun downloadsFinished(done: Int, failed: Int) =
        if (failed == 0) t("$done downloads finished", "$done 个下载已完成")
        else t("$done finished, $failed failed", "$done 个完成，$failed 个失败")
    fun downloadStage(stage: app.pitstop.video.download.DownloadTask.Stage) = when (stage) {
        app.pitstop.video.download.DownloadTask.Stage.QUEUED -> t("Waiting", "等待中")
        app.pitstop.video.download.DownloadTask.Stage.PREPARING -> t("Preparing", "准备中")
        app.pitstop.video.download.DownloadTask.Stage.DOWNLOADING -> t("Downloading", "下载中")
        app.pitstop.video.download.DownloadTask.Stage.MERGING -> t("Merging picture and sound", "合并画面与声音")
        app.pitstop.video.download.DownloadTask.Stage.SAVING -> t("Saving to phone", "保存到本机")
        app.pitstop.video.download.DownloadTask.Stage.UPLOADING -> t("Uploading to Google Drive", "上传到 Google Drive")
        app.pitstop.video.download.DownloadTask.Stage.DONE -> t("Done", "已完成")
        app.pitstop.video.download.DownloadTask.Stage.FAILED -> t("Failed", "失败")
        app.pitstop.video.download.DownloadTask.Stage.CANCELLED -> t("Cancelled", "已取消")
    }
    fun tracks(n: Int) = t("$n tracks", "$n 首")
    val collection get() = t("Playlist", "歌单")
    val folder get() = t("Folder", "文件夹")
    val allowMusicAccess get() = t("Allow music access", "允许访问音乐")
    val allowMusicText get() = t("Play songs saved on this phone, including files you downloaded from Google Drive.", "播放手机里的歌曲，包括从 Google Drive 下载的文件。")
    val allowMusicHint get() = t("Allow music access in the Music tab first", "请先在“音乐”页允许访问音乐")
    val signIn get() = t("Sign in", "登录")
    val signInFor get() = t("Sign in to see your own music", "登录后可看到你自己的音乐")
    fun neteaseSignedIn(name: String?) = t("Signed in${name?.let { " as $it" } ?: ""}. Daily picks, your playlists and VIP quality are on.", "已登录${name?.let { "：$it" } ?: ""}。可用每日推荐、我的歌单和会员音质。")
    val neteaseSignedOut get() = t("Free songs play without an account. Sign in for daily picks, your playlists and VIP songs.", "免费歌曲不用登录。登录后可用每日推荐、我的歌单和 VIP 歌曲。")
    val signOutNetease get() = t("Sign out of NetEase", "退出网易云音乐")
    val signInPhoneWeb get() = t("Sign in (phone / password)", "手机号 / 密码登录")
    val neteaseQrHint get() = t("Scan with the NetEase Cloud Music app on another phone.", "请在另一台手机上用网易云音乐 App 扫码。")
    val paidContent get() = t("This is paid content. Pitstop plays only what is free or included in your own account.", "这是付费内容。Pitstop 只播放免费内容或你账号已包含的内容。")
    val neteaseVip get() = t("NetEase blocks this song here. It needs VIP, or plays only in mainland China.", "网易云在此无法播放这首歌：需要 VIP，或仅限中国大陆。")
    val needNeteaseLogin get() = t("Sign in to NetEase Cloud Music in the Music tab first", "请先在“音乐”页登录网易云音乐")
    val driveSignedIn get() = t("Signed in. Audio files in your Drive stream from here.", "已登录。Drive 里的音频文件可直接在线播放。")
    val driveSignedOut get() = t("Sign in to stream music stored in your Google Drive folders.", "登录后可在线播放 Google Drive 文件夹中的音乐。")
    val signOutDrive get() = t("Sign out of Google Drive", "退出 Google Drive")
    val needDriveLogin get() = t("Sign in to Google Drive in the Music tab first", "请先在“音乐”页登录 Google Drive")
    val finishDriveSignIn get() = t("Finish Google Drive sign-in on the phone", "请在手机上完成 Google Drive 登录")
    val driveGooglePicked get() = t("Drive picker", "Drive 选择器")
    val driveGooglePick get() = t("Pick from Google Drive", "从 Google Drive 选择")
    val drivePickAgain get() = t("Open the Drive picker again to restore access", "请重新打开 Drive 选择器以恢复访问")
    val drivePickerFolderEmpty get() = t("Pitstop can't see the songs in this folder. Tap Pick from Google Drive, open the folder and select its songs.", "Pitstop 无法读取此文件夹中的歌曲。请点“从 Google Drive 选择”，打开该文件夹并选中其中的歌曲。")
    fun drivePickerFailed(why: String?) = t("Drive picker failed: $why", "Drive 选择器失败：$why")
    fun drivePickerAdded(n: Int) = t("Added $n from Drive", "已从 Drive 添加 $n 项")
    val drivePicked get() = t("Picked songs", "已选歌曲")
    val drivePickHint get() = t("Pick songs from your Google Drive: open a folder and select its songs (tap several to pick them all at once). Pitstop sees only the songs you pick. Or add files with the phone's file picker.", "从 Google Drive 选择歌曲：打开文件夹并选中其中的歌曲（可一次选多首）。Pitstop 只能看到你选中的歌曲。也可以用手机的文件选择器添加。")
    val driveAddSongs get() = t("Add from files", "从文件添加")
    val driveClear get() = t("Clear list", "清空列表")
    val driveAddFolder get() = t("Add a folder", "添加文件夹")
    val driveFolders get() = t("My folders", "我的文件夹")
    val driveFolderAdded get() = t("Folder added: find it under My folders. All its songs and subfolders are included.", "已添加文件夹，可在“我的文件夹”中找到，其中的歌曲和子文件夹都会包含在内。")
    val fileNoAccess get() = t("No access · add again", "无法访问 · 请重新添加")
    fun filesNoAccess(n: Int) = t(
        "$n song(s) can't be read any more: Android lets an app keep access to at most 512 files added with “Add from files”, and drops the oldest. For a big library use “Add a folder”: one folder covers all its songs, with no limit.",
        "有 $n 首歌曲已无法读取：安卓最多只允许应用保留 512 个通过“从文件添加”加入的文件，超出时会移除最早的。歌曲较多时请用“添加文件夹”：一个文件夹即可包含其中所有歌曲，没有数量限制。",
    )
    val removeNoAccess get() = t("Remove songs without access", "移除无法访问的歌曲")
    val fixWithFolders get() = t("Fix with my folders", "用我的文件夹修复")
    fun repairedFromFolders(n: Int) = t(
        if (n == 0) "Nothing to fix: no playlist song was found in your folders." else "Fixed $n playlist song(s): they now play from your folders.",
        if (n == 0) "没有需要修复的：在你的文件夹中没有找到播放列表里的歌曲。" else "已修复 $n 首播放列表歌曲，现在从你的文件夹播放。",
    )
    val fileAccessLost get() = t(
        "Pitstop can no longer read this file: Android keeps access to at most 512 files added with “Add from files”. Add its folder with “Add a folder” instead.",
        "Pitstop 已无法读取此文件：安卓最多只保留 512 个通过“从文件添加”加入的文件的访问权限。请改用“添加文件夹”添加它所在的文件夹。",
    )
    val ytMusicSignedOut get() = t("Sign in with Google to add your liked songs and playlists.", "用 Google 登录，加入你喜欢的歌曲和歌单。")
    val biliMusicLogin get() = t("Sign in to Bilibili for higher audio quality.", "登录哔哩哔哩可获得更高音质。")

    // Creators
    val saveCreator get() = t("Follow", "关注")
    val savedCreator get() = t("Following", "已关注")
    val savedCreators get() = t("Followed creators", "关注的作者")
    val noSavedCreators get() = t("You don't follow any creators here yet. Tap a creator's name, then Follow.", "还没有关注的作者。点作者名字，再点“关注”。")
    val followedVideos get() = t("Followed videos", "关注的视频")
    val followedMusic get() = t("Followed music", "关注的音乐")
    val follow get() = t("Follow", "关注")
    val unfollow get() = t("Unfollow", "取消关注")
    fun followedName(name: String) = t("Following $name", "已关注 $name")
    fun unfollowedName(name: String) = t("Unfollowed $name", "已取消关注 $name")
    val creatorPage get() = t("Creator's page", "作者主页")
    fun openIn(platform: String) = t("Open in $platform", "在 $platform 打开")
    val cantOpenLink get() = t("No app here can open this link.", "这台设备上没有能打开这个链接的应用。")
    val liveLines get() = t("Line", "线路")
    fun liveLine(n: Int) = t("Line $n", "线路$n")
    val liveAuto get() = t("Auto", "自动")
    val blockCreator get() = t("Block creator", "拉黑作者")
    val unblock get() = t("Unblock", "取消拉黑")
    val blockedCreators get() = t("Blocked creators", "黑名单")
    val noBlockedCreators get() = t("No one is blocked.", "黑名单是空的。")
    fun blockTitle(name: String) = t("Block $name?", "拉黑 $name？")
    fun blockedName(name: String) = t("Blocked $name", "已拉黑 $name")
    val block get() = t("Block…", "拉黑…")
    val blockWhat get() = t("Block what?", "拉黑什么？")
    fun blockCreatorNamed(name: String) = t("Creator: $name", "作者：$name")
    val blockThisVideo get() = t("This video", "这个视频")
    fun blockCategoryNamed(name: String) = t("Category: $name", "分类：$name")
    val blockMoreCategories get() = t("Choose categories…", "选择分类…")
    val blockItemText get() = t(
        "Blocked videos, creators and categories won't show up in feeds, searches or recommendations any more, and what's waiting in the queue is removed. Your own favourites and playlists keep everything. Unblock in Settings → Platforms.",
        "被拉黑的视频、作者和分类不会再出现在推荐、热门、搜索和推荐队列里，队列中待播的也会移除。你自己的收藏和播放列表不受影响。可以在 设置 → 平台 里取消拉黑。",
    )
    val blockAction get() = t("Block", "拉黑")
    fun blockCategoriesOf(platform: String) = t("Block categories: $platform", "拉黑分类：$platform")
    val blockCategoriesHint get() = t("Ticked categories are hidden everywhere on this platform.", "打勾的分类在这个平台上全部隐藏。")
    val blockCategoriesButton get() = t("Block categories", "拉黑分类")
    val blockedCreatorsHeading get() = t("Creators", "作者")
    val blockedVideosHeading get() = t("Videos", "视频")
    val blockedCategoriesHeading get() = t("Categories", "分类")
    // Bullet comments over videos
    val danmaku get() = t("Bullet comments", "弹幕")
    fun danmakuArea(share: Float) = when {
        share <= 0f -> t("Off", "关闭")
        share < 0.4f -> t("Top quarter", "四分之一屏")
        share < 0.8f -> t("Top half", "半屏")
        else -> t("Whole picture", "全屏")
    }

    // Gestures on the picture
    fun seekedBy(sec: Int) = if (sec < 0) t("$sec s", "快退 ${-sec} 秒") else t("+$sec s", "快进 $sec 秒")
    fun holdingSpeed(label: String) = t("$label while held", "长按 $label 播放")
    fun seekingTo(at: String, length: String) = t("$at / $length\nTo cancel, move to the top and let go", "$at / $length\n移到画面顶部松开可取消")
    val seekCancel get() = t("Let go to cancel", "松开取消")
    val releaseForFullScreen get() = t("Let go for full screen", "松开进入全屏")
    fun brightness(percent: Int) = t("Brightness $percent%", "亮度 $percent%")
    fun volume(percent: Int) = t("Volume $percent%", "音量 $percent%")

    // Blocked words in titles
    val keywords get() = t("Blocked words", "屏蔽关键词")
    val keywordsText get() = t("Hide videos by words in their title", "按标题里的关键词隐藏视频")
    val keywordsHint get() = t(
        "Videos, songs and streams whose title has one of these words don't show up in feeds, searches or recommendations, on any platform. Letter case and spaces don't matter; English words match as whole words. Your own favourites, playlists and files keep everything.",
        "标题包含这些词的视频、歌曲和直播，不会出现在任何平台的列表、搜索和推荐里。不区分大小写和空格；英文按整个单词匹配。自己的收藏、播放列表和本地文件不受影响。",
    )
    val keywordAdd get() = t("Add a word", "添加关键词")
    val keywordNone get() = t("No blocked words yet.", "还没有屏蔽关键词。")
    val blockByKeyword get() = t("Block a word…", "按关键词屏蔽…")
    fun unblockedName(name: String) = t("Unblocked $name", "已取消拉黑 $name")

    // Common
    val playlists get() = t("Playlists", "播放列表")
    val lyrics get() = t("Lyrics", "歌词")
    val lyricsLoading get() = t("Looking up lyrics…", "正在查找歌词…")
    val noLyrics get() = t("No lyrics found for this song", "没有找到这首歌的歌词")
    val phoneLyrics get() = t("Phone", "手机")
    // Player: speed, sleep timer, chapters
    val playbackSpeed get() = t("Speed", "倍速")
    val sleepTimer get() = t("Sleep timer", "定时暂停")
    val sleepOff get() = t("Off", "关闭")
    fun sleepMinutes(n: Int) = t("$n minutes", "$n 分钟")
    val sleepEndOfItem get() = t("End of current item", "播完当前内容")
    fun sleepIn(time: String) = t("Pause in $time", "$time 后暂停")
    val sleepAtEndShort get() = t("after this one", "播完暂停")
    val audioTrack get() = t("Audio track", "音轨")
    val sleepAtEnd get() = t("Pauses after this one", "播完当前内容后暂停")
    fun sleepMinutesLeft(n: Int) = t("$n min left", "还剩 $n 分钟")
    val chapters get() = t("Chapters", "章节")
    fun chapterOf(i: Int, n: Int) = t("Chapter $i / $n", "第 $i / $n 章")
    val lyricsOff get() = t("Off", "关闭")
    val lyricsKtv get() = t("KTV", "KTV 歌词")
    val lyricsScrolling get() = t("Scrolling", "滚动歌词")
    val account get() = t("Settings", "设置")
    val accounts get() = t("Accounts", "账户")
    // Settings categories (each opens its own page)
    val settingsPlayback get() = t("Playback", "播放")
    val settingsCar get() = t("Car & safety", "车机与安全")
    val settingsAppearance get() = t("Appearance & language", "外观与语言")
    val settingsAbout get() = t("Updates & about", "更新与关于")
    val settingsAccountsText get() = t("YouTube, Bilibili and NetEase sign-in", "YouTube、哔哩哔哩和网易云音乐登录")
    val settingsPlaybackText get() = t("Player, background playback, lyrics, video quality and data", "播放器、后台播放、歌词、画质与流量")
    val settingsSubtitlesText get() = t("Language, size and style", "语言、大小和样式")
    val settingsPlatformsText get() = t("Which platforms show, and their order", "显示哪些平台及其顺序")
    val settingsCarText get() = t("Parked-only lock, sound while driving, car setup", "仅停车时播放、行驶时的声音、车机设置")
    val settingsAppearanceText get() = t("Theme, background, player style, language", "主题、背景、播放器样式、语言")
    val settingsDownloadsText get() = t("Where downloads go, and the download list", "下载位置和下载列表")
    val settingsAboutText get() = t("Check for updates, app version", "检查更新、应用版本")
    val browse get() = t("Browse", "浏览")
    val queue get() = t("Queue", "队列")
    fun queueCount(pos: Int, total: Int) = t("Queue ($pos/$total)", "队列（$pos/$total）")
    val search get() = t("Search", "搜索")
    fun searchIn(name: String) = t("Search $name", "搜索$name")
    fun searchFor(q: String) = t("Search: $q", "搜索：$q")
    val typeSearch get() = t("Type a search and press enter", "输入关键词后按回车")
    val split get() = t("Split", "分屏")
    val full get() = t("Full", "全屏")
    val upNext get() = t("Up next", "接下来")
    fun upNextCount(n: Int) = t("Up next ($n)", "接下来（$n）")
    val nothingHere get() = t("Nothing here", "这里没有内容")
    val nothingPlaying get() = t("Nothing playing", "未在播放")
    val loading get() = t("Loading…", "加载中…")
    val buffering get() = t("Buffering…", "缓冲中…")
    val reconnecting get() = t("Connection lost. Reconnecting…", "网络中断，正在重新连接…")
    fun serverRefused(status: Int) = when (status) {
        404 -> t("This file wasn't found on the server (HTTP 404). It may have been moved or deleted.", "服务器上找不到此文件（HTTP 404），可能已被移动或删除。")
        401, 403 -> t("The server refused access to this file (HTTP $status). Try signing in again.", "服务器拒绝访问此文件（HTTP $status），请尝试重新登录。")
        else -> t("The server refused to play this (HTTP $status).", "服务器拒绝播放此内容（HTTP $status）。")
    }
    fun skippedUnplayable(title: String) = t("Skipped, can't be played: $title", "无法播放，已跳过：$title")
    fun qualityLowered(h: Int) = t("Slow connection: switched to ${h}p", "网络较慢，已切换到 ${h}p")
    /** The day a video was published, in the phone's time zone: "Dec 25, 2026" / "2026年12月25日". */
    fun published(at: Published, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val zh = language == AppLanguage.ZH
        val locale = if (zh) java.util.Locale.SIMPLIFIED_CHINESE else java.util.Locale.US
        return java.text.SimpleDateFormat(if (zh) "yyyy年M月d日" else "MMM d, yyyy", locale)
            .apply { timeZone = if (at.dateOnly) java.util.TimeZone.getTimeZone("UTC") else zone }.format(java.util.Date(at.ms))
    }
    val nowPlaying get() = t("Now playing", "正在播放")

    // Comments
    val comments get() = t("Comments", "评论")
    val commentsNone get() = t("No comments yet", "还没有评论")
    val commentsClosed get() = t("Comments are turned off for this video", "此视频的评论区已关闭")
    val commentsSignIn get() = t("Sign in to Bilibili to see more comments", "登录哔哩哔哩后可查看更多评论")
    val commentPinned get() = t("Pinned", "置顶")
    val commentPicture get() = t("[Picture]", "[图片]")
    val commentShowMore get() = t("Show more", "展开")
    val commentShowLess get() = t("Show less", "收起")
    val commentMoreReplies get() = t("More replies", "更多回复")
    fun commentLikes(n: Long) = t(if (n == 1L) "1 like" else "${shortCount(n)} likes", "${shortCount(n)} 赞")
    /** 0: the platform has replies but doesn't say how many. */
    fun commentReplies(n: Int) = if (n <= 0) t("Replies", "回复") else t(if (n == 1) "1 reply" else "${shortCount(n.toLong())} replies", "${shortCount(n.toLong())} 条回复")
    /** 1234 -> "1.2K" / "1234", 56789 -> "56K" / "5.6万" (rounded down). */
    fun shortCount(n: Long): String {
        val (unit, name) = when {
            language == AppLanguage.ZH -> if (n >= 100_000_000) 100_000_000L to "亿" else 10_000L to "万"
            n >= 1_000_000_000 -> 1_000_000_000L to "B"
            n >= 1_000_000 -> 1_000_000L to "M"
            else -> 1_000L to "K"
        }
        if (n < unit) return n.toString()
        val tenths = n * 10 / unit
        return (if (tenths >= 100 || tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}") + name
    }
    /** How long ago [ms] was. Only ever one unit: YouTube itself says no more than "2 years ago". */
    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        val min = (now - ms) / 60_000
        fun en(n: Long, unit: String) = if (n == 1L) "1 $unit ago" else "$n ${unit}s ago"
        val days = min / 1440
        return when {
            min < 1 -> t("just now", "刚刚")
            min < 60 -> t(en(min, "minute"), "$min 分钟前")
            days < 1 -> (min / 60).let { t(en(it, "hour"), "$it 小时前") }
            days < 30 -> t(en(days, "day"), "$days 天前")
            days < 365 -> (days / 30).coerceAtMost(11).let { t(en(it, "month"), "$it 个月前") }
            else -> (days / 365).let { t(en(it, "year"), "$it 年前") }
        }
    }
    val carPickSomething get() = t("Pick something in Browse.", "在“浏览”里选一个开始播放。")
    val close get() = t("Close", "关闭")
    val cancel get() = t("Cancel", "取消")
    val play get() = t("Play", "播放")
    fun playPlaylistTitle(name: String) = t("Play “$name”?", "播放「$name」？")
    fun playPlaylistText(count: Int) = t(
        "Its $count items replace the current queue.",
        "它的 $count 项内容会替换当前的队列。",
    )
    val delete get() = t("Delete", "删除")
    val retry get() = t("Retry", "重试")
    val back get() = t("Back", "返回")
    val ok get() = t("OK", "确定")
    val exitApp get() = t("Exit Pitstop Video", "退出 Pitstop Video")
    fun cc(label: String?) = t("CC: ${label ?: "Off"}", "字幕：${label ?: "关"}")

    // Car screen
    val tapBrowse get() = t("Tap Browse to pick a video or song,\nor choose one on your phone.", "点击“浏览”选择视频或歌曲，\n或在手机上选择。")
    val pausedMoving get() = t("Video is paused while the car is moving.\nPark to keep watching.", "车辆行驶中，视频已暂停。\n停车后可继续观看。")
    val nothingQueued get() = t("Nothing queued. Pick videos or songs in Browse.", "队列为空。请在“浏览”中选择视频或歌曲。")
    val noPlaylistsCar get() = t("No playlists yet. Create them in the phone app.", "还没有播放列表。请在手机上创建。")

    // Phone player
    /** The nav build (full-screen Android Auto app) is "Mirror Video", so the two builds are easy to tell apart. */
    val appName get() = if (app.pitstop.video.BuildConfig.NAV_ROUTE) t("Mirror Video", "Mirror 视频") else t("Pitstop Video", "Pitstop 视频")
    val pickVideoHint get() = t("It plays here or on the car screen.", "可在这里或车机屏幕上播放。")
    val pickVideo get() = t("Pick something to play", "选一个开始播放")
    val pictureOnPhone get() = t("The car is moving: the picture shows on the phone only.", "车辆行驶中：画面只在手机上显示。")
    val pausedCarMoving get() = t("Paused while the car moves", "车辆行驶中，已暂停")
    val playingOnCar get() = t("Playing on the car display", "正在车机屏幕上播放")
    val driveSafelyTitle get() = t("Connected to your car", "已连接到车辆")
    val driveSafely get() = t("Keep your eyes on the road. Don't look at or use your phone while driving.", "请专心看路，驾驶时不要查看或使用手机。")
    val playPause get() = t("Play/pause", "播放/暂停")
    val previous get() = t("Previous", "上一个")
    val next get() = t("Next", "下一个")
    val addToPlaylist get() = t("Add to playlist", "添加到播放列表")
    val carLayout get() = t("Car layout", "车机布局")
    val fullScreen get() = t("Full screen", "全屏")
    val exitFullScreen get() = t("Exit full screen", "退出全屏")
    val zoomFill get() = t("Fill screen", "填满屏幕")
    val zoomFit get() = t("Fit to screen", "适应屏幕")
    val allowLocalText get() = t("Allow access to videos stored on this device to play them offline.", "允许访问本机视频以便离线播放。")
    val allowVideoAccess get() = t("Allow video access", "允许访问视频")
    val allowVideoAccessHint get() = t("Allow video access in Pitstop Video (On this device tab)", "请在 Pitstop Video 的“本机视频”页允许访问视频")

    // Playlists
    fun playlistCount(n: Int) = t("$n playlist(s)", "$n 个播放列表")
    fun videoCount(n: Int) = t("$n video(s)", "$n 个视频")
    /** "3 videos · 5 songs", "1 song", "Empty": counts a list that may mix videos and songs. */
    fun mediaCount(videos: Int, songs: Int): String = when {
        videos == 0 && songs == 0 -> t("Empty", "空")
        else -> listOfNotNull(
            videos.takeIf { it > 0 }?.let { t(if (it == 1) "1 video" else "$it videos", "$it 个视频") },
            songs.takeIf { it > 0 }?.let { t(if (it == 1) "1 song" else "$it songs", "$it 首歌曲") },
        ).joinToString(" · ")
    }
    fun itemCount(items: List<VideoItem>) = mediaCount(items.count { !it.source.music }, items.count { it.source.music })
    val newPlaylist get() = t("New playlist", "新建播放列表")
    val noPlaylists get() = t("No playlists yet. Tap + next to any video or song to add it to a playlist, or create one here.", "还没有播放列表。点击视频或歌曲旁的 + 添加，或在此新建。")
    val playAll get() = t("Play all", "全部播放")
    val shuffle get() = t("Shuffle", "随机播放")
    val saveToPlaylist get() = t("Save", "保存")
    val saveToPlaylistHint get() = t("Save all to a playlist", "全部保存到播放列表")
    val playerStyle get() = t("Player", "播放器")
    val playerStylePage get() = t("Separate page", "独立页面")
    val playerStyleFloating get() = t("Floating window", "悬浮窗")
    val playerStyleText get() = t("On phones in portrait: open the player as its own page, or keep it in a small window you can drag around.", "竖屏手机上：播放器作为独立页面打开，或显示为可拖动的小悬浮窗。")
    fun inFolder(items: List<VideoItem>) = t("${itemCount(items)} in this folder", "此文件夹中有 ${itemCount(items)}")
    val repeatOff get() = t("Repeat off", "不循环")
    val repeatAll get() = t("Repeat all", "列表循环")
    val repeatOne get() = t("Repeat one", "单曲循环")
    val playlistEmpty get() = t("Empty. Tap + next to a video or song in any tab to add it here.", "列表为空。点击任意视频或歌曲旁的 + 添加到这里。")
    val queueOptions get() = t("Queue options", "队列选项")
    val playNext get() = t("Play next", "接下来播放")
    val addToQueue get() = t("Add to queue", "加入队列")
    val moveToTop get() = t("Move to top", "移到最前")
    val removeFromQueue get() = t("Remove from queue", "从队列移除")
    val queueEditHint get() = t("Drag ⋮⋮ to reorder. Swipe sideways to remove; long-press to select several.", "拖动 ⋮⋮ 调整顺序，左右滑动移除，长按可多选。")
    val dragToReorder get() = t("Drag to reorder", "拖动以调整顺序")
    fun addedToQueue(n: Int) = t(if (n == 1) "Added to queue" else "$n added to queue", "已加入队列（$n）")
    val moveUp get() = t("Move up", "上移")
    val moveDown get() = t("Move down", "下移")
    val swipeToRemoveHint get() = t("Swipe an item sideways to remove it.", "左右滑动可移除。")
    val undo get() = t("Undo", "撤销")
    fun removedFromQueue(titles: List<String>) =
        if (titles.size == 1) t("Removed: ${titles[0]}", "已移除：${titles[0]}") else t("Removed ${titles.size} items", "已移除 ${titles.size} 项")
    val removeFromPlaylist get() = t("Remove from playlist", "从列表移除")
    val renamePlaylist get() = t("Rename playlist", "重命名播放列表")
    val deletePlaylist get() = t("Delete playlist", "删除播放列表")
    fun deleteConfirm(name: String) = t("Delete “$name”?", "删除“$name”？")
    val deleteExplain get() = t("Only the playlist goes. The videos and songs in it aren't deleted.", "只删除列表，其中的视频和歌曲不受影响。")
    val nothingQueuedPhone get() = t("Nothing queued.", "队列为空。")
    val added get() = t("added", "已添加")
    val name get() = t("Name", "名称")
    // Multi-select (long-press a row in any list)
    fun selectedCount(n: Int) = t("$n selected", "已选 $n 项")
    val selectAll get() = t("Select all", "全选")
    val invertSelection get() = t("Invert selection", "反选")
    val cancelSelection get() = t("Cancel selection", "取消多选")
    val playSelected get() = t("Play", "播放")
    fun removeSelectedConfirm(n: Int) = t("Remove $n item(s) from this playlist?", "从此列表移除 $n 项？")
    val remove get() = t("Remove", "移除")
    fun deletePlaylistsConfirm(n: Int) = t("Delete $n playlist(s)?", "删除 $n 个播放列表？")

    // Account
    val youtubeSignedIn get() = t("Signed in. Subscriptions, Liked videos, Watch later and History are on.", "已登录。可查看订阅、赞过的视频、稍后观看和观看记录。")
    val youtubeSignedOut get() = t("Popular and search work without an account. Sign in with Google to add Subscriptions, Liked videos, Watch later and History.", "不登录也能看热门和搜索。用 Google 账号登录后可加入订阅、赞过的视频、稍后观看和观看记录。")
    val youtubeLoginNote get() = t("You sign in on Google's own page. The session stays on this device and is only used to list your feeds; videos play without it.", "在 Google 自己的页面登录。登录信息只保存在本机，仅用于读取你的列表；播放视频不使用它。")
    fun youtubeRemembered(n: Int) = t("Subscriptions still update from $n remembered channels.", "订阅仍会从已记住的 $n 个频道更新。")
    val forgetChannels get() = t("Forget channels", "清除频道")
    val signOutYoutube get() = t("Sign out of YouTube", "退出 YouTube")
    val youtubeSignInAgain get() = t("YouTube sign-in expired. Sign in again in Settings → YouTube.", "YouTube 登录已失效，请在 设置 → YouTube 中重新登录。")
    val signInGoogle get() = t("Sign in with Google", "使用 Google 登录")
    fun googleFailed(msg: String?) = t("Google sign-in failed: $msg. See README → Google Drive (personal builds).", "Google 登录失败：$msg。请参阅 README 中的 Google Drive（自行构建）。")
    fun biliSignedIn(name: String?) = t("Signed in${name?.let { " as $it" } ?: ""}. Following feed and 1080p are on.", "已登录${name?.let { "（$it）" } ?: ""}。可看关注动态和 1080p。")
    val biliSignedOut get() = t("Bilibili gives 480p without an account. Sign in for 1080p and your Following feed.", "不登录时 B 站只提供 480p。登录后可看 1080p 和关注动态。")
    val signOutBili get() = t("Sign out of Bilibili", "退出哔哩哔哩")
    val signInWeb get() = t("Sign in (web)", "网页登录")
    val signInQr get() = t("Sign in (QR code)", "扫码登录")
    val qrTitle get() = t("Bilibili QR login", "哔哩哔哩扫码登录")
    val qrGenerating get() = t("Generating QR code…", "正在生成二维码…")
    fun failed(msg: String?) = t("Failed: $msg", "失败：$msg")
    val qrScanHint get() = t("Scan with the Bilibili app on another device, or tap “Open in Bilibili app”.", "用另一台设备上的哔哩哔哩 App 扫码，或点击“在哔哩哔哩 App 中打开”。")
    val qrScanned get() = t("Scanned. Confirm the login in the Bilibili app.", "已扫码。请在哔哩哔哩 App 中确认登录。")
    val qrExpired get() = t("QR code expired. Close and try again.", "二维码已过期，请关闭后重试。")
    val qrCode get() = t("QR code", "二维码")
    val openInBili get() = t("Open in Bilibili app", "在哔哩哔哩 App 中打开")
    val safetyTitle get() = t("Parked-only safety lock", "仅停车时播放")
    val safetyText get() = t("Video on the car screen pauses and hides whenever the car moves. Speed comes from the car when Android Auto provides it, otherwise from the phone's GPS.", "车辆行驶时，车机屏幕上的视频会暂停并隐藏。车速来自车辆（若 Android Auto 提供），否则来自手机 GPS。")
    fun speedSource(src: String, moving: Boolean) = t("Speed source: $src · ${if (moving) "moving" else "stopped"}", "车速来源：$src · ${if (moving) "行驶中" else "已停车"}")
    val speedCar get() = t("car", "车辆")
    val speedGps get() = t("phone GPS", "手机 GPS")
    val speedNone get() = t("none yet", "暂无")
    val allowLocation get() = t("Allow location (GPS speed fallback)", "允许定位（GPS 车速备用）")
    val inCarTitle get() = t("This device is installed in a car", "此设备安装在车内")
    val inCarAaos get() = t("Android Automotive OS detected. Always on.", "检测到 Android Automotive OS，始终开启。")
    val inCarText get() = t("For aftermarket Android head units and car-mounted tablets: video on this screen pauses while driving (needs location).", "适用于后装安卓车机和车载平板：行驶时本屏视频会暂停（需要定位权限）。")
    val usingInCar get() = t("Using it in the car", "在车上使用")
    val aaosHelp get() = t("This car runs Android Automotive OS: use Pitstop Video directly on this screen. The car blocks video while driving.", "此车运行 Android Automotive OS：可直接在本屏使用 Pitstop Video。行驶时车辆会阻止视频播放。")
    val aaHelp get() = t(
        "Android Auto (any car brand):\n1. Android Auto settings → tap Version 10× → ⋮ → Developer settings → enable “Unknown sources”.\n2. Connect to the car; Pitstop Video is in the app grid (A–Z, after Phone).\n3. ✕ on the car screen opens Browse; Exit is at the bottom of Browse.\n\nAftermarket Android head unit: install the APK on the unit and turn on “This device is installed in a car” above.\n\nVideo only plays while the car is parked.",
        "Android Auto（任意品牌车辆）：\n1. Android Auto 设置 → 连续点按“版本”10 次 → ⋮ → 开发者设置 → 开启“未知来源”。\n2. 连接车辆；Pitstop Video 位于应用列表中（按字母排序，在“电话”之后）。\n3. 车机屏幕上的 ✕ 打开“浏览”；“退出”在浏览列表底部。\n\n后装安卓车机：在车机上安装 APK，并开启上方的“此设备安装在车内”。\n\n视频仅在停车时播放。",
    )

    // Settings page: rows that open, with what is set now
    fun listed(names: List<String>) = names.joinToString(" · ")
    fun valueOf(name: String, value: String) = t("$name: $value", "$name：$value")
    val autoRemove get() = t("Remove finished items", "播完后移出列表")
    fun autoRemoveSummary(queue: Boolean, later: Boolean) = when {
        queue && later -> t("From the queue, Watch later and Listen later", "播放队列、稍后再看和稍后再听")
        queue -> t("From the queue", "播放队列")
        later -> t("From Watch later and Listen later", "稍后再看和稍后再听")
        else -> t("Off", "关闭")
    }
    val subStyle get() = t("Text style", "文字样式")
    val backgroundSet get() = t("Picture chosen", "已选择图片")
    val usingInCarSummary get() = t("Setup steps", "设置步骤")
    fun blockedCount(n: Int) = t("$n blocked", "已拉黑 $n 个")
    val blockCategoriesSummary get() = t("Pick from each platform's categories", "从各平台的分类里选择")
    val updateOptions get() = t("Update options", "更新选项")
    fun updateOptionsSummary(auto: Boolean, beta: Boolean) =
        (if (auto) t("Checks automatically", "自动检查") else t("Checks only when you ask", "仅手动检查")) +
            (if (beta) t(" · beta versions", " · 接收测试版") else "")
    val downloadsFinished get() = t("Finished downloads", "已结束的下载")
    fun downloadsFinishedCount(n: Int) = t(if (n == 1) "1 item" else "$n items", "$n 项")
    val appLanguage get() = t("App language", "应用语言")
    val subtitlesTitle get() = t("Subtitles", "字幕")
    val subShowByDefault get() = t("Show subtitles by default", "默认显示字幕")
    val subLanguage get() = t("Preferred subtitle language", "首选字幕语言")
    val subLanguageAuto get() = t("Same as app language", "与应用语言相同")
    fun subSize(p: Int) = t("Text size: $p%", "文字大小：$p%")
    val subColor get() = t("Text colour", "文字颜色")
    fun subTextOpacity(p: Int) = t("Text opacity: $p%", "文字不透明度：$p%")
    fun subBgOpacity(p: Int) = t("Background opacity: $p%", "背景不透明度：$p%")
    val subEdge get() = t("Text edge", "文字边缘")
    val edgeNone get() = t("None", "无")
    val edgeOutline get() = t("Outline", "描边")
    val edgeShadow get() = t("Shadow", "阴影")
    val colorWhite get() = t("White", "白色")
    val colorYellow get() = t("Yellow", "黄色")
    val colorCyan get() = t("Cyan", "青色")
    val colorGreen get() = t("Green", "绿色")
    val subPreview get() = t("Sample subtitle text", "字幕示例")
    val drivingTitle get() = t("While driving", "行驶时")
    val audioOnly get() = t("Keep audio playing (audio-only mode)", "继续播放声音（纯音频模式）")
    val audioOnlyText get() = t("When the car moves, the picture hides and the sound keeps playing. Turn this off to pause instead.", "车辆行驶时隐藏画面、继续播放声音。关闭后改为暂停。")
    val appearance get() = t("Appearance", "外观")
    val themeLight get() = t("Light", "浅色")
    val themeDark get() = t("Night", "夜间")
    val themeSystem get() = t("System", "跟随系统")
    val backgroundImage get() = t("Background picture", "背景图片")
    val backgroundImageText get() = t("Show a picture from your phone behind the app. It stays on your phone.", "选一张手机里的图片作为背景，图片只存在你的手机上。")
    val choosePicture get() = t("Choose picture", "选择图片")
    val removePicture get() = t("Remove", "移除")
    fun versionLine(v: String) = t("Pitstop Video $v", "Pitstop 视频 $v")

    // App updates (GitHub releases)
    val appUpdates get() = t("App updates", "应用更新")
    val errorLog get() = t("Error log", "错误日志")
    val errorLogText get() = t(
        "What failed and when, kept on this device only. It never holds what you played or searched.",
        "记录出错的时间和原因，只保存在本机，不包含你播放或搜索的内容。",
    )
    val errorLogEmpty get() = t("Nothing has gone wrong.", "没有出错记录。")
    fun errorLogCount(n: Int) = t(if (n == 1) "1 entry" else "$n entries", "$n 条记录")
    val errorLogView get() = t("View", "查看")
    // Media library (Android Auto's media app, Assistant, other media browsers)
    val libraryRecent get() = t("History", "播放历史")
    val libraryMore get() = t("More", "更多")
    val libraryInYourLists get() = t("In your lists", "我的列表中")
    val errorLogShare get() = t("Share", "分享")
    // Full backup in the Pitstop file
    val backupEverything get() = t("Everything (full backup)…", "全部内容（完整备份）…")
    val backupTitle get() = t("Full backup", "完整备份")
    val backupHint get() = t("Sign-ins are never included.", "不含任何登录信息。")
    val backupSave get() = t("Save file", "保存文件")
    fun backupPlaylists(n: Int) = t("Playlists: $n", "播放列表：$n")
    val backupSettings get() = t("Settings", "设置")
    fun backupFollows(n: Int) = t("Follows: $n", "关注：$n")
    fun backupBlocklist(n: Int) = t("Blocked: $n", "拉黑：$n")
    fun backupLater(n: Int) = t("Watch later / Listen later: $n", "稍后观看 / 稍后收听：$n")
    fun backupHistory(n: Int) = t("History: $n", "播放历史：$n")
    // History (header button, Settings → Playback)
    fun clearHistoryConfirm(n: Int) = t("Clear all $n items from the history?", "清空全部 $n 条播放历史？")
    fun historyDay(day: java.time.LocalDate, today: java.time.LocalDate): String {
        val pattern = if (day.year == today.year) t("MMM d", "M月d日") else t("MMM d, yyyy", "yyyy年M月d日")
        return when (day) {
            today -> t("Today", "今天")
            today.minusDays(1) -> t("Yesterday", "昨天")
            else -> java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.US).format(day)
        }
    }
    val historyEmpty get() = t("Nothing played yet.", "还没有播放记录。")
    val historyOffNote get() = t(
        "History is off: nothing new is added (Settings → Playback).",
        "播放历史已关闭，不再记录新的内容（设置 → 播放）。",
    )
    val historySettingText get() = t(
        "Remembers what you played and where long videos were left, to continue there. Kept on this device only, up to 500 items.",
        "记住播放过的内容，以及长视频停在哪里，下次从那里继续。只保存在本机，最多 500 条。",
    )
    val restoreTitle get() = t("Restore a backup", "恢复备份")
    val restoreMerge get() = t("Merge", "合并")
    val restoreReplace get() = t("Replace", "替换")
    val restoreApplySettings get() = t("Apply settings", "应用设置")
    val restoreStart get() = t("Restore", "恢复")
    val restoreDone get() = t("Backup restored.", "备份已恢复。")
    fun installedVersion(v: String) = t("Installed version: $v", "当前版本：$v")
    val checkForUpdates get() = t("Check for updates", "检查更新")
    val checkingUpdates get() = t("Checking…", "正在检查…")
    val upToDate get() = t("You have the latest version.", "已是最新版本。")
    fun updateAvailable(v: String) = t("Version $v is available.", "新版本 $v 可以更新。")
    val updateTitle get() = t("Update available", "发现新版本")
    val updateNow get() = t("Download and install", "下载并安装")
    val later get() = t("Later", "稍后")
    fun downloadingUpdate(pct: Int?) = t("Downloading… ${pct?.let { "$it%" } ?: ""}", "正在下载… ${pct?.let { "$it%" } ?: ""}")
    val installingUpdate get() = t(
        "Confirm the install on the system screen. The app closes and opens again on the new version.",
        "请在系统界面确认安装。应用会关闭，并以新版本重新打开。",
    )
    val updatePermission get() = t(
        "Android needs your permission for Pitstop Video to install updates. Turn on \"Allow from this source\", then come back and tap Continue.",
        "安卓需要你允许 Pitstop 视频安装更新。请打开“允许来自此来源的应用”，然后返回并点“继续”。",
    )
    val openSettings get() = t("Open settings", "打开设置")
    val continueLabel get() = t("Continue", "继续")
    val updateAuto get() = t("Check automatically", "自动检查")
    val updateAutoText get() = t("Once a day when the app opens; a new version is offered, never installed without you.", "每天打开应用时检查一次；有新版本时会提示，不会自动安装。")
    val updateBeta get() = t("Beta versions", "测试版")
    val updateBetaText get() = t(
        "Also offer test versions with features still being tried. Turning this off keeps the beta until the next final version.",
        "同时提供仍在试用新功能的测试版。关闭后会保留当前测试版，直到下一个正式版发布。",
    )
    // Mirror Video (nav build): Android Auto shows it only when the Play Store is recorded as its installer.
    val carSetup get() = t("Android Auto", "Android Auto")
    val carSetupReady get() = t(
        "Ready: Android Auto lists Mirror Video as a full-screen car app.",
        "已就绪：Android Auto 会把 Mirror 视频列为全屏车机应用。",
    )
    val carSetupNeeded get() = t(
        "Real cars' Android Auto hides this copy. Reinstall it with Shizuku running (the button shows here), or from a computer with tools/install-mirror-video (see the README); your data stays.",
        "真车上的 Android Auto 会隐藏这个副本。请启动 Shizuku 后在这里重新安装（按钮会显示在这里），或在电脑上用 tools/install-mirror-video 安装（见 README）；数据会保留。",
    )
    val carSetupFix get() = t("Reinstall with Shizuku", "用 Shizuku 重新安装")
    val shizukuDenied get() = t(
        "Shizuku didn't give permission. Open Shizuku, allow Mirror Video, then try again.",
        "Shizuku 没有授权。请打开 Shizuku，允许 Mirror 视频，然后重试。",
    )
    val mirrorUpdateHow get() = t(
        "Start Shizuku to update here, or install it from a computer with tools/install-mirror-video (see the README). A normal install on the phone would hide Mirror Video from Android Auto.",
        "启动 Shizuku 后可在这里更新，或在电脑上用 tools/install-mirror-video 安装（见 README）。在手机上直接安装会让 Android Auto 隐藏 Mirror 视频。",
    )
    fun updateCheckFailed(m: String) = t("Couldn't check for updates: $m", "检查更新失败：$m")
    val updateDownloadIncomplete get() = t("The download was incomplete. Try again.", "下载不完整，请重试。")
    val updateBadApk get() = t("The downloaded file isn't a valid app package.", "下载的文件不是有效的安装包。")
    fun updateOtherPackage(p: String) = t("The release is for another app ($p); this copy can't be updated from it.", "该版本属于另一个应用（$p），无法用它更新当前应用。")
    val updateNotNewer get() = t("The release isn't newer than the installed app.", "该版本不比已安装的版本新。")
    val updateWrongKey get() = t(
        "The new version is signed with a different key than the installed app, so Android won't install it over this one. Uninstall the app, then install the new version from the release page.",
        "新版本的签名与已安装的应用不同，安卓不允许覆盖安装。请先卸载应用，再从发布页面安装新版本。",
    )
    val updateNoSpace get() = t("Not enough storage to install the update.", "存储空间不足，无法安装更新。")
    fun updateInstallFailed(m: String) = t("The install failed: $m", "安装失败：$m")
    val releasePage get() = t("Release page", "发布页面")
    val carVideoOnly get() = t("Car screen: video only", "车机屏幕：仅显示视频")
    val carVideoOnlyText get() = t("The car screen shows just the video, as large as it fits; pick and control from the phone. Turn off to show the whole app on the car screen.", "车机屏幕只显示视频，画面尽可能大；在手机上选择和控制。关闭后车机屏幕显示完整应用。")
    val carShowApp get() = t("Show the whole app", "显示完整应用")
    val liveChat get() = t("Chat", "聊天弹幕")
    val add get() = t("Add", "添加")
    val chatBlockedWords get() = t("Blocked words", "屏蔽词")
    val chatBlockedText get() = t(
        "Chat messages containing any of these words are hidden, in every live room. Letter case, full-width characters and spaces don't matter.",
        "包含这些词的聊天消息会被隐藏，对所有直播间生效。不区分大小写、全角半角和空格。",
    )
    val chatBlockedAdd get() = t("Add a word", "添加屏蔽词")
    val chatBlockedNone get() = t("No blocked words yet.", "还没有屏蔽词。")
    fun chatHiddenCount(n: Int) = t("$n hidden", "已隐藏 $n 条")
    val liveChatNamesHidden get() = t("Sign in to Bilibili (Settings) to see viewers' names.", "在设置中登录哔哩哔哩后可看到观众昵称。")
    val liveFollowingTab get() = t("Following", "关注")
    val chatSettings get() = t("Chat settings", "聊天设置")
    val chatTextSize get() = t("Text size", "文字大小")
    val chatTextPreview get() = t("Preview: this is how chat looks", "预览：聊天文字会是这样")
    val noneLiveNow get() = t("None of the streamers you follow is live right now.", "你关注的主播现在都没有开播。")
    val liveChatConnecting get() = t("Connecting to the chat…", "正在连接聊天…")
    val liveChatQuiet get() = t("Connected. Messages appear here as they are sent.", "已连接，新的弹幕会显示在这里。")
    val liveChatRetrying get() = t("Chat disconnected, reconnecting…", "聊天已断开，正在重连…")
    val liveChatNew get() = t("New messages", "新消息")
    val liveChatNone get() = t("This platform's chat isn't available.", "该平台暂不支持查看聊天。")
    val carLyrics get() = t("Car", "车机")
    val carLyricsText get() = t(
        "Songs show their lyrics, looked up online (NetEase Cloud Music, LRCLIB). KTV shows the line being sung, colouring in as it is sung; scrolling shows the whole song and follows along (on the phone, tap a line to jump to it). The car screen shows lyrics only while parked.",
        "歌曲会显示歌词，歌词从网络获取（网易云音乐、LRCLIB）。KTV 歌词显示正在唱的一句，随演唱逐字变色；滚动歌词显示整首歌并跟着演唱滚动（在手机上点一句可跳到那里）。车机屏幕只在停车时显示歌词。",
    )
    val carPickOnPhone get() = t("Pick something on your phone", "请在手机上选择内容")
    val backgroundPlay get() = t("Background playback", "后台播放")
    val backgroundPlayText get() = t("Keep the sound playing with the screen off or in another app. Control it from the notification or the lock screen.", "锁屏或切到其他应用时继续播放声音，可在通知栏或锁屏控制。")
    val audioOnlyDriving get() = t("Audio only while driving", "行驶中，仅播放声音")
    val audioOnlyPark get() = t("The picture returns when you park.", "停车后恢复画面。")
    val audioOnlyPhone get() = t("Audio only while the car moves", "车辆行驶中，仅播放声音")
    val platforms get() = t("Platforms", "平台")
    val platformsText get() = t("Choose which platforms appear in the Video, Music and Live bars (and on the car screen), and in what order. At least one stays in each bar.", "选择在“视频”“音乐”和“直播”栏（以及车机屏幕）中显示哪些平台及其顺序。每栏至少保留一个。")
    fun movePlatformUp(platform: String) = t("Move $platform up", "将${platform}上移")
    fun movePlatformDown(platform: String) = t("Move $platform down", "将${platform}下移")
    val choosePlatforms get() = t("Choose platforms", "选择平台")
    val done get() = t("Done", "完成")
    val dataSaver get() = t("Video quality & data", "画质与流量")
    val dataSaverText get() = t("Lower quality uses less data. \"Audio only\" fetches just the sound of videos, great for music. On mobile data the app also streams music at about 128 kbps, buffers less ahead, skips preloading the next track and loads smaller thumbnails.", "画质越低越省流量。“仅音频”只获取视频的声音，适合听歌。使用移动数据时，还会以约 128 kbps 播放音乐、减少预缓冲、不预加载下一首，并加载较小的缩略图。")
    val onWifi get() = t("On Wi-Fi", "Wi-Fi 下")
    val onMobileData get() = t("On mobile data", "移动数据下")
    val qualityAuto get() = t("Auto", "自动")
    val qualityAudio get() = t("Audio only", "仅音频")
    val quality get() = t("Quality", "画质")
    fun qualityFor(metered: Boolean) = if (metered) t("Quality on mobile data", "移动数据画质") else t("Quality on Wi-Fi", "Wi-Fi 画质")

    // Errors shown as-is
    val needBiliLogin get() = t("Sign in to Bilibili on the phone first", "请先在手机上登录哔哩哔哩")

    // Search in playlists (and Watch later / Listen later)
    val searchMyLists get() = t("Search songs, videos and live rooms in your lists", "搜索列表里的歌曲、视频和直播")
    fun libraryHitCount(n: Int) = t(if (n == 1) "1 match" else "$n matches", "找到 $n 个")
    val libraryNoHits get() = t("Nothing in your lists matches.", "列表里没有找到匹配的内容。")

    // Watch later / Listen later (built-in lists, phone and desktop)
    val watchLaterList get() = t("Watch later", "稍后再看")
    val listenLaterList get() = t("Listen later", "稍后再听")
    /** The item-menu entry for [items]: the list(s) they would go to. */
    fun laterAction(items: List<VideoItem>, inList: Boolean): String {
        val music = items.isNotEmpty() && items.all { it.source.music }
        val video = items.none { it.source.music }
        val name = when {
            music -> listenLaterList
            video -> watchLaterList
            else -> "$watchLaterList / $listenLaterList"
        }
        return if (inList) t("Remove from $name", "从${name}移除") else name
    }
    fun addedToLater(name: String) = t("Added to $name", "已加入${name}")
    fun removedFromLater(name: String) = t("Removed from $name", "已从${name}移除")
    val laterEmpty get() = t(
        "Nothing here yet. Choose Watch later or Listen later in any video's or song's menu.",
        "还没有内容。在视频或歌曲的菜单中选择“稍后再看”或“稍后再听”即可加入。",
    )
    val laterClear get() = t("Clear list", "清空列表")
    val queueAutoRemove get() = t("Remove played items from the queue", "播完后自动移出播放队列")
    val queueAutoRemoveText get() = t(
        "A video or song leaves the queue once it has played to the end (or past 90%) and the next one starts. Not while repeat is on. Your saved playlists don't change.",
        "视频或歌曲播放到结尾（或超过 90%）、开始播下一个时，会从播放页的列表中移出。开启循环播放时不移出；你保存的播放列表不受影响。",
    )
    val laterAutoRemove get() = t("Remove finished items from Watch later and Listen later", "看完、听完后移出稍后再看和稍后再听")
    val laterAutoRemoveText get() = t(
        "A video or song leaves its list once it has played to the end, or past 90% of it.",
        "视频或歌曲播放到结尾（或超过 90%）后，会自动从列表中移出。",
    )

    // Desktop app: mostly unused here, but the separate desktop repo generates its text from this file.
    val vlcMissing get() = t("VLC media player is needed to play", "播放需要 VLC 媒体播放器")
    val vlcMissingText get() = t(
        "Install VLC 3 (64-bit) from videolan.org, then restart Pitstop Video. Browsing and search work without it.",
        "请从 videolan.org 安装 VLC 3（64 位）后重启 Pitstop Video。没有 VLC 也可以浏览和搜索。",
    )
    val neteaseQrTitle get() = t("NetEase Cloud Music QR login", "网易云音乐扫码登录")
    val signInDesktopHint get() = t(
        "Bilibili and NetEase sign in with a QR code from their phone apps. YouTube sign-in is only in the phone app.",
        "哔哩哔哩和网易云音乐可用手机 App 扫码登录。YouTube 登录仅在手机版中提供。",
    )
    val desktopQuality get() = t("Video quality", "画质")
    val loadMore get() = t("Load more", "加载更多")
    val mute get() = t("Mute", "静音")
    val openInBrowser get() = t("Open in browser", "在浏览器中打开")
    val minimize get() = t("Minimize", "最小化")
    val maximize get() = t("Maximize", "最大化")
    val restore get() = t("Restore", "还原")
    val onThisComputer get() = t("On this computer", "本机音乐")
    val desktopSelectHint get() = t(
        "Ctrl-click or Shift-click to select several. Drag to reorder.",
        "按住 Ctrl 或 Shift 点击可多选，拖动可调整顺序。",
    )
    val dropFilesHere get() = t("Drop songs or videos to play them, or a folder to add it to your music", "松开即可播放歌曲或视频；拖入文件夹则加入本机音乐")
    fun droppedFolders(n: Int) = t(if (n == 1) "Folder added to On this computer" else "$n folders added to On this computer", "已将 $n 个文件夹加入本机音乐")
    val droppedNothing get() = t("No songs or videos in what was dropped", "拖入的内容里没有歌曲或视频")
    val clearSelection get() = t("Clear selection", "取消选择")
    val closeTitle get() = t("Close Pitstop Video?", "关闭 Pitstop 视频？")
    val closeText get() = t("Minimized to the tray, it keeps playing and opens again from the tray icon.", "最小化到托盘后会继续播放，点击托盘图标即可重新打开。")
    val closeToTray get() = t("Minimize to tray", "最小化到托盘")
    val closeQuit get() = t("Quit", "彻底退出")
    val closeRemember get() = t("Don't ask again", "不再询问")
    val closeButtonSetting get() = t("Close button", "关闭按钮")
    val closeAsk get() = t("Ask each time", "每次询问")
    val trayShow get() = t("Open", "打开")
    val trayHint get() = t("Still running in the tray. Click the icon to open it.", "仍在托盘中运行，点击图标即可打开。")
    val removeFolder get() = t("Remove folder", "移除文件夹")
    val musicFoldersEmpty get() = t(
        "Add a folder with your music. Its songs and subfolders play from here.",
        "添加存放音乐的文件夹，其中的歌曲和子文件夹都可在这里播放。",
    )
    val driveSyncFolder get() = t("Google Drive for desktop", "Google Drive 电脑版")
    val driveSyncMissing get() = t(
        "Install Google Drive for desktop to play the songs in your Drive from its folder, or add that folder yourself.",
        "安装 Google Drive 电脑版后，可直接播放云端硬盘文件夹中的歌曲；也可以手动添加该文件夹。",
    )
    val googleSignIn get() = t("Sign in with Google", "使用 Google 登录")
    val finishInBrowser get() = t("Finish in the browser tab that opened.", "请在打开的浏览器标签页中完成。")
    val googleNotConfigured get() = t(
        "Google sign-in isn't set up in this build: it needs a desktop OAuth client (see desktop/README.md).",
        "此版本未配置 Google 登录：需要桌面版 OAuth 客户端（见 desktop/README.md）。",
    )
    val browserDone get() = t("Done. You can close this tab and go back to Pitstop Video.", "已完成。可以关闭此标签页，回到 Pitstop Video。")
    fun playbackError(code: String) = t("Playback error: $code", "播放出错：$code")
}

/** Current strings inside Compose; recomposes when the language changes. */
val S: Strings
    @androidx.compose.runtime.Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = LocalStrings.current
