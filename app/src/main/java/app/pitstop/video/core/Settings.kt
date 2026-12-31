package app.pitstop.video.core

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** How subtitles look and which language is preferred. Applied on the phone and the car screen. */
data class SubtitleStyle(
    val showByDefault: Boolean = false,
    /** BCP-47 language ("en", "zh-Hans", ...); empty = follow the app language. */
    val language: String = "",
    val sizePercent: Int = 100,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val textOpacity: Int = 100,
    val backgroundOpacity: Int = 50,
    val edge: Edge = Edge.OUTLINE,
) {
    enum class Edge { NONE, OUTLINE, SHADOW }

    /** Colour with the given opacity percentage applied to its alpha channel. */
    fun withOpacity(rgb: Int, opacityPercent: Int): Int =
        (rgb and 0x00FFFFFF) or ((opacityPercent.coerceIn(0, 100) * 255 / 100) shl 24)

    val foregroundArgb: Int get() = withOpacity(textColor, textOpacity)
    val backgroundArgb: Int get() = withOpacity(0x000000, backgroundOpacity)
}

/** Persistent user settings (besides the UI language, see [I18n]). */
enum class ThemeMode { LIGHT, DARK, SYSTEM }

/** Narrow phones: the player as its own page (mini bar under the library) or a draggable floating window. */
enum class PlayerStyle { PAGE, FLOATING }

/** How songs show their lyrics on one screen; the phone and the car each have their own choice. */
enum class LyricsStyle {
    OFF, KTV, SCROLLING;

    companion object {
        /** A saved style by name, else the old on/off switch (on = KTV), else [default]. */
        fun saved(name: String?, oldSwitch: Boolean?, default: LyricsStyle): LyricsStyle =
            entries.firstOrNull { it.name == name } ?: oldSwitch?.let { if (it) KTV else OFF } ?: default
    }
}

object Settings {
    private var prefs: SharedPreferences? = null

    private val _subtitles = MutableStateFlow(SubtitleStyle())
    val subtitles: StateFlow<SubtitleStyle> = _subtitles.asStateFlow()

    private val _audioOnlyWhileDriving = MutableStateFlow(true)
    /** While driving: keep the sound playing with the picture hidden (true) or pause completely (false). */
    val audioOnlyWhileDriving: StateFlow<Boolean> = _audioOnlyWhileDriving.asStateFlow()

    private val _backgroundPlay = MutableStateFlow(true)
    /** Phone: keep the sound playing when the screen turns off or another app is opened. */
    val backgroundPlay: StateFlow<Boolean> = _backgroundPlay.asStateFlow()

    private val _removeLaterWhenDone = MutableStateFlow(true)
    /** Watch later / Listen later: an item leaves its list once it has been played to the end (or past 90%). */
    val removeLaterWhenDone: StateFlow<Boolean> = _removeLaterWhenDone.asStateFlow()

    private val _removePlayedFromQueue = MutableStateFlow(false)
    /** The queue: an item played to the end (or past 90%) leaves it when the next one starts. Not while repeating. */
    val removePlayedFromQueue: StateFlow<Boolean> = _removePlayedFromQueue.asStateFlow()

    private val _historyEnabled = MutableStateFlow(true)
    /** Recently played and resume positions are recorded (see HistoryStore); off keeps what is there. */
    val historyEnabled: StateFlow<Boolean> = _historyEnabled.asStateFlow()

    fun setHistoryEnabled(value: Boolean) {
        _historyEnabled.value = value
        prefs?.edit()?.putBoolean("history_enabled", value)?.apply()
    }

    fun setRemoveLaterWhenDone(value: Boolean) {
        _removeLaterWhenDone.value = value
        prefs?.edit()?.putBoolean("later_auto_remove", value)?.apply()
    }

    fun setRemovePlayedFromQueue(value: Boolean) {
        _removePlayedFromQueue.value = value
        prefs?.edit()?.putBoolean("queue_remove_played", value)?.apply()
    }

    fun setBackgroundPlay(value: Boolean) {
        _backgroundPlay.value = value
        prefs?.edit()?.putBoolean("background_play", value)?.apply()
    }

    /** True exactly once: the phone then asks for notification permission (see MainActivity). */
    fun takeNotificationAsk(): Boolean {
        val p = prefs ?: return false
        if (p.getBoolean("asked_notifications", false)) return false
        p.edit().putBoolean("asked_notifications", true).apply()
        return true
    }

    /** True exactly once: the caller then follows the creators of everything that was starred (see creatorsOf). */
    fun takeStarredImport(): Boolean {
        val p = prefs ?: return false
        if (p.getBoolean("starred_followed", false)) return false
        p.edit().putBoolean("starred_followed", true).apply()
        return true
    }

    private val _carVideoOnly = MutableStateFlow(true)
    /** Car screen (parked app): show only the video, or the whole app. The phone works as the remote either way. */
    val carVideoOnly: StateFlow<Boolean> = _carVideoOnly.asStateFlow()

    fun setCarVideoOnly(value: Boolean) {
        _carVideoOnly.value = value
        prefs?.edit()?.putBoolean("car_video_only", value)?.apply()
    }

    private val _chatTextScale = MutableStateFlow(1f)
    /** Live chat text size, relative to normal (0.8–1.8). */
    val chatTextScale: StateFlow<Float> = _chatTextScale.asStateFlow()

    fun setChatTextScale(value: Float) {
        val v = value.coerceIn(CHAT_SCALE_MIN, CHAT_SCALE_MAX)
        _chatTextScale.value = v
        prefs?.edit()?.putFloat("chat_text_scale", v)?.apply()
    }

    const val CHAT_SCALE_MIN = 0.8f
    const val CHAT_SCALE_MAX = 1.8f

    private val _playbackSpeed = MutableStateFlow(1f)
    /** Speed of videos (0.5×–2×); songs and live streams always play at 1× (see PlaybackSpeed). */
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    fun setPlaybackSpeed(value: Float) {
        val v = value.coerceIn(SPEED_MIN, SPEED_MAX)
        _playbackSpeed.value = v
        prefs?.edit()?.putFloat("playback_speed", v)?.apply()
    }

    const val SPEED_MIN = 0.5f
    const val SPEED_MAX = 2f

    private val _danmakuArea = MutableStateFlow(0.5f)
    /** The share of the picture bullet comments over a video may cover ([DANMAKU_AREAS]); 0: off. */
    val danmakuArea: StateFlow<Float> = _danmakuArea.asStateFlow()

    fun setDanmakuArea(value: Float) {
        if (value !in DANMAKU_AREAS) return
        _danmakuArea.value = value
        prefs?.edit()?.putFloat("danmaku_area", value)?.apply()
    }

    val DANMAKU_AREAS = listOf(0f, 0.25f, 0.5f, 1f)

    private val _chatBlockedWords = MutableStateFlow<List<String>>(emptyList())
    /** Live chat messages containing any of these are hidden (see ChatFilter). */
    val chatBlockedWords: StateFlow<List<String>> = _chatBlockedWords.asStateFlow()

    fun setChatBlockedWords(words: List<String>) {
        val clean = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        _chatBlockedWords.value = clean
        prefs?.edit()?.putString("chat_blocked_words", clean.joinToString("\n"))?.apply()
    }

    private val _phoneLyrics = MutableStateFlow(LyricsStyle.KTV)
    /** How songs show their lyrics on the phone's player page. */
    val phoneLyrics: StateFlow<LyricsStyle> = _phoneLyrics.asStateFlow()

    fun setPhoneLyrics(value: LyricsStyle) {
        _phoneLyrics.value = value
        prefs?.edit()?.putString("phone_lyrics_style", value.name)?.apply()
    }

    private val _carLyrics = MutableStateFlow(LyricsStyle.KTV)
    /** How songs show their lyrics on car screens, while parked only (never while driving). */
    val carLyrics: StateFlow<LyricsStyle> = _carLyrics.asStateFlow()

    fun setCarLyrics(value: LyricsStyle) {
        _carLyrics.value = value
        prefs?.edit()?.putString("car_lyrics_style", value.name)?.apply()
    }

    private val _themeMode = MutableStateFlow(ThemeMode.LIGHT)
    /** Light (pastel) by default; dark "night" look or follow the system on request. */
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _background = MutableStateFlow<String?>(null)
    /** Optional picture from the user's own gallery shown behind the app (content:// URI). */
    val background: StateFlow<String?> = _background.asStateFlow()

    private val _playerStyle = MutableStateFlow(PlayerStyle.PAGE)
    val playerStyle: StateFlow<PlayerStyle> = _playerStyle.asStateFlow()

    fun setPlayerStyle(value: PlayerStyle) {
        _playerStyle.value = value
        prefs?.edit()?.putString("player_style", value.name)?.apply()
    }

    fun setThemeMode(value: ThemeMode) {
        _themeMode.value = value
        prefs?.edit()?.putString("theme_mode", value.name)?.apply()
    }

    fun setBackground(uri: String?) {
        _background.value = uri
        prefs?.edit()?.putString("background_uri", uri)?.apply()
    }

    fun init(p: SharedPreferences) {
        prefs = p
        _playerStyle.value = runCatching { PlayerStyle.valueOf(p.getString("player_style", null)!!) }.getOrDefault(PlayerStyle.PAGE)
        val d = SubtitleStyle()
        _subtitles.value = SubtitleStyle(
            showByDefault = p.getBoolean("sub_show", d.showByDefault),
            language = p.getString("sub_lang", d.language) ?: "",
            sizePercent = p.getInt("sub_size", d.sizePercent),
            textColor = p.getInt("sub_color", d.textColor),
            textOpacity = p.getInt("sub_text_opacity", d.textOpacity),
            backgroundOpacity = p.getInt("sub_bg_opacity", d.backgroundOpacity),
            edge = runCatching { SubtitleStyle.Edge.valueOf(p.getString("sub_edge", d.edge.name)!!) }.getOrDefault(d.edge),
        )
        _audioOnlyWhileDriving.value = p.getBoolean("audio_only_driving", true)
        _backgroundPlay.value = p.getBoolean("background_play", true)
        _removeLaterWhenDone.value = p.getBoolean("later_auto_remove", true)
        _removePlayedFromQueue.value = p.getBoolean("queue_remove_played", false)
        _historyEnabled.value = p.getBoolean("history_enabled", true)
        _carVideoOnly.value = p.getBoolean("car_video_only", true)
        _phoneLyrics.value = LyricsStyle.saved(p.getString("phone_lyrics_style", null), null, LyricsStyle.KTV)
        // Before the styles there was one on/off switch for the car (car_lyrics): on was KTV.
        _carLyrics.value = LyricsStyle.saved(
            p.getString("car_lyrics_style", null),
            if (p.contains("car_lyrics")) p.getBoolean("car_lyrics", true) else null,
            LyricsStyle.KTV,
        )
        _danmakuArea.value = p.getFloat("danmaku_area", 0.5f).takeIf { it in DANMAKU_AREAS } ?: 0.5f
        _chatTextScale.value = p.getFloat("chat_text_scale", 1f).coerceIn(CHAT_SCALE_MIN, CHAT_SCALE_MAX)
        _playbackSpeed.value = p.getFloat("playback_speed", 1f).coerceIn(SPEED_MIN, SPEED_MAX)
        _chatBlockedWords.value = p.getString("chat_blocked_words", null).orEmpty().split('\n').filter { it.isNotBlank() }
        _themeMode.value = runCatching { ThemeMode.valueOf(p.getString("theme_mode", null)!!) }.getOrDefault(ThemeMode.LIGHT)
        _background.value = p.getString("background_uri", null)
        _searchHistory.value = p.getString("search_history", null).orEmpty().split('\n').filter { it.isNotBlank() }
        _hiddenSources.value = p.getStringSet("hidden_sources", emptySet()).orEmpty()
            .mapNotNull { n -> SourceId.entries.firstOrNull { it.name == n } }.toSet()
        _sourceOrder.value = fullSourceOrder(
            p.getString("source_order", null).orEmpty().split(',')
                .mapNotNull { n -> SourceId.entries.firstOrNull { it.name == n } }
        )
        _qualityWifi.value = runCatching { VideoQuality.valueOf(p.getString("quality_wifi", null)!!) }.getOrDefault(VideoQuality.AUTO)
        _qualityMobile.value = runCatching { VideoQuality.valueOf(p.getString("quality_mobile", null)!!) }.getOrDefault(VideoQuality.AUTO)
    }

    @Synchronized
    fun updateSubtitles(f: (SubtitleStyle) -> SubtitleStyle) {
        val s = f(_subtitles.value)
        _subtitles.value = s
        prefs?.edit()
            ?.putBoolean("sub_show", s.showByDefault)
            ?.putString("sub_lang", s.language)
            ?.putInt("sub_size", s.sizePercent)
            ?.putInt("sub_color", s.textColor)
            ?.putInt("sub_text_opacity", s.textOpacity)
            ?.putInt("sub_bg_opacity", s.backgroundOpacity)
            ?.putString("sub_edge", s.edge.name)
            ?.apply()
    }

    private val _qualityWifi = MutableStateFlow(VideoQuality.AUTO)
    /** Video quality on unmetered networks (Wi-Fi). */
    val qualityWifi: StateFlow<VideoQuality> = _qualityWifi.asStateFlow()

    private val _qualityMobile = MutableStateFlow(VideoQuality.AUTO)
    /** Video quality on metered networks (mobile data, phone hotspot). */
    val qualityMobile: StateFlow<VideoQuality> = _qualityMobile.asStateFlow()

    fun quality(metered: Boolean): VideoQuality = if (metered) _qualityMobile.value else _qualityWifi.value

    fun setQuality(metered: Boolean, value: VideoQuality) {
        if (metered) _qualityMobile.value = value else _qualityWifi.value = value
        prefs?.edit()?.putString(if (metered) "quality_mobile" else "quality_wifi", value.name)?.apply()
    }

    private val _hiddenSources = MutableStateFlow<Set<SourceId>>(emptySet())
    /** Platforms the user turned off: left out of the Video / Music bars on the phone and the car. */
    val hiddenSources: StateFlow<Set<SourceId>> = _hiddenSources.asStateFlow()

    @Synchronized
    fun setSourceShown(id: SourceId, shown: Boolean) {
        val s = if (shown) _hiddenSources.value - id else _hiddenSources.value + id
        _hiddenSources.value = s
        prefs?.edit()?.putStringSet("hidden_sources", s.mapTo(HashSet()) { it.name })?.apply()
    }

    private val _sourceOrder = MutableStateFlow(SourceId.entries.toList())
    /** Every platform in the user's order (Settings → Platforms); each bar lists its platforms in this order. */
    val sourceOrder: StateFlow<List<SourceId>> = _sourceOrder.asStateFlow()

    /** Moves a platform one step up (-1) or down (+1) within its own bar (Video, Music or Live). */
    @Synchronized
    fun moveSource(id: SourceId, delta: Int) {
        val o = app.pitstop.video.core.moveSource(_sourceOrder.value, id, delta) { id.sameBar(it) }
        _sourceOrder.value = o
        prefs?.edit()?.putString("source_order", o.joinToString(",") { it.name })?.apply()
    }

    private val _searchHistory = MutableStateFlow<List<String>>(emptyList())
    /** Recent searches, newest first (shared by every platform), at most [MAX_HISTORY]. */
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()
    private const val MAX_HISTORY = 12

    @Synchronized
    fun addSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        saveHistory((listOf(q) + _searchHistory.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_HISTORY))
    }

    fun clearSearchHistory() = saveHistory(emptyList())

    private fun saveHistory(list: List<String>) {
        _searchHistory.value = list
        // Newlines can't appear in a single-line search, so they separate the entries.
        prefs?.edit()?.putString("search_history", list.joinToString("\n"))?.apply()
    }

    fun setAudioOnlyWhileDriving(value: Boolean) {
        _audioOnlyWhileDriving.value = value
        prefs?.edit()?.putBoolean("audio_only_driving", value)?.apply()
    }

    private fun setHiddenSources(s: Set<SourceId>) {
        _hiddenSources.value = s
        prefs?.edit()?.putStringSet("hidden_sources", s.mapTo(HashSet()) { it.name })?.apply()
    }

    private fun setSourceOrder(saved: List<SourceId>) {
        val o = fullSourceOrder(saved)
        _sourceOrder.value = o
        prefs?.edit()?.putString("source_order", o.joinToString(",") { it.name })?.apply()
    }

    /**
     * The user's choices for a backup file, with named keys, plus the app language. Sign-ins, the
     * background picture and search history are not part of it.
     */
    fun exportJson(): JSONObject {
        val s = _subtitles.value
        return JSONObject()
            .put("language", I18n.language.value.name)
            .put("theme", _themeMode.value.name)
            .put("playerStyle", _playerStyle.value.name)
            .put("subtitles", JSONObject()
                .put("show", s.showByDefault)
                .put("language", s.language)
                .put("size", s.sizePercent)
                .put("color", s.textColor)
                .put("textOpacity", s.textOpacity)
                .put("backgroundOpacity", s.backgroundOpacity)
                .put("edge", s.edge.name))
            .put("qualityWifi", _qualityWifi.value.name)
            .put("qualityMobile", _qualityMobile.value.name)
            .put("sourceOrder", JSONArray(_sourceOrder.value.map { it.name }))
            .put("hiddenSources", JSONArray(_hiddenSources.value.map { it.name }.sorted()))
            .put("audioOnlyWhileDriving", _audioOnlyWhileDriving.value)
            .put("backgroundPlay", _backgroundPlay.value)
            .put("removeLaterWhenDone", _removeLaterWhenDone.value)
            .put("removePlayedFromQueue", _removePlayedFromQueue.value)
            .put("historyEnabled", _historyEnabled.value)
            .put("carVideoOnly", _carVideoOnly.value)
            .put("phoneLyricsStyle", _phoneLyrics.value.name)
            .put("carLyricsStyle", _carLyrics.value.name)
            // The old on/off switch, for older versions of the app reading this file.
            .put("carLyrics", _carLyrics.value != LyricsStyle.OFF)
            .put("danmakuArea", _danmakuArea.value.toDouble())
            .put("chatTextScale", _chatTextScale.value.toDouble())
            .put("chatBlockedWords", JSONArray(_chatBlockedWords.value))
    }

    /** Applies what [o] holds (see [exportJson]); unknown keys and values of the wrong type or range are ignored. */
    fun importJson(o: JSONObject) {
        fun bool(k: String, set: (Boolean) -> Unit) { (o.opt(k) as? Boolean)?.let(set) }
        fun <E : Enum<E>> enum(k: String, values: Array<E>, set: (E) -> Unit) {
            (o.opt(k) as? String)?.let { n -> values.firstOrNull { it.name == n } }?.let(set)
        }
        fun sources(k: String): List<SourceId>? = (o.opt(k) as? JSONArray)?.let { a ->
            (0 until a.length()).mapNotNull { i -> (a.opt(i) as? String)?.let { n -> SourceId.entries.firstOrNull { it.name == n } } }
        }
        enum("language", AppLanguage.entries.toTypedArray()) { I18n.set(it) }
        enum("theme", ThemeMode.entries.toTypedArray(), ::setThemeMode)
        enum("playerStyle", PlayerStyle.entries.toTypedArray(), ::setPlayerStyle)
        (o.opt("subtitles") as? JSONObject)?.let { j ->
            fun int(k: String, range: IntRange) = (j.opt(k) as? Number)?.toInt()?.takeIf { it in range }
            updateSubtitles { s ->
                s.copy(
                    showByDefault = j.opt("show") as? Boolean ?: s.showByDefault,
                    language = (j.opt("language") as? String)?.takeIf { it.length <= 20 } ?: s.language,
                    sizePercent = int("size", 50..200) ?: s.sizePercent,
                    textColor = (j.opt("color") as? Number)?.toInt() ?: s.textColor,
                    textOpacity = int("textOpacity", 0..100) ?: s.textOpacity,
                    backgroundOpacity = int("backgroundOpacity", 0..100) ?: s.backgroundOpacity,
                    edge = (j.opt("edge") as? String)?.let { n -> SubtitleStyle.Edge.entries.firstOrNull { it.name == n } } ?: s.edge,
                )
            }
        }
        enum("qualityWifi", VideoQuality.entries.toTypedArray()) { setQuality(false, it) }
        enum("qualityMobile", VideoQuality.entries.toTypedArray()) { setQuality(true, it) }
        sources("sourceOrder")?.let(::setSourceOrder)
        sources("hiddenSources")?.let { setHiddenSources(it.toSet()) }
        bool("audioOnlyWhileDriving", ::setAudioOnlyWhileDriving)
        bool("backgroundPlay", ::setBackgroundPlay)
        bool("removeLaterWhenDone", ::setRemoveLaterWhenDone)
        bool("removePlayedFromQueue", ::setRemovePlayedFromQueue)
        bool("historyEnabled", ::setHistoryEnabled)
        bool("carVideoOnly", ::setCarVideoOnly)
        // Older files have only the car's on/off switch; a style, when there is one, wins.
        bool("carLyrics") { setCarLyrics(if (it) LyricsStyle.KTV else LyricsStyle.OFF) }
        enum("carLyricsStyle", LyricsStyle.entries.toTypedArray(), ::setCarLyrics)
        enum("phoneLyricsStyle", LyricsStyle.entries.toTypedArray(), ::setPhoneLyrics)
        (o.opt("danmakuArea") as? Number)?.toFloat()?.let(::setDanmakuArea)
        (o.opt("chatTextScale") as? Number)?.toFloat()?.takeIf { it in CHAT_SCALE_MIN..CHAT_SCALE_MAX }?.let(::setChatTextScale)
        (o.opt("chatBlockedWords") as? JSONArray)?.let { a ->
            setChatBlockedWords((0 until a.length()).mapNotNull { a.opt(it) as? String })
        }
    }

    /** Preferred subtitle language: the explicit choice, else the app's UI language. */
    fun subtitleLanguage(): String = _subtitles.value.language.ifEmpty {
        if (I18n.language.value == AppLanguage.ZH) "zh-Hans" else "en"
    }
}
