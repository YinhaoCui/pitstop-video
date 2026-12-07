package app.pitstop.video.car

import app.pitstop.video.core.followedWorks
import app.pitstop.video.core.FeedKind
import app.pitstop.video.core.feedKind
import app.pitstop.video.core.following
import app.pitstop.video.core.feedsFor
import app.pitstop.video.core.feedsWith
import app.pitstop.video.core.loadFeed
import app.pitstop.video.core.loadFeedPage
import app.pitstop.video.core.FeedPage

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.MapController
import androidx.car.app.navigation.model.NavigationTemplate
import app.pitstop.video.BuildConfig
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.pitstop.video.R
import app.pitstop.video.core.I18n
import app.pitstop.video.core.isBlocked
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import app.pitstop.video.core.formatDuration
import app.pitstop.video.graph
import app.pitstop.video.core.chapterAt
import app.pitstop.video.player.DisplayMode
import app.pitstop.video.player.PlaybackSpeed
import app.pitstop.video.player.PlaybackHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private fun CarContext.icon(@DrawableRes res: Int) = CarIcon.Builder(IconCompat.createWithResource(this, res)).build()

private fun backHeader(title: String) = Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK).build()

private fun CarContext.listLimit(default: Int = 6): Int = runCatching {
    getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
}.getOrDefault(default)

private fun CarContext.playPause(hub: PlaybackHub) = Action.Builder()
    .setIcon(icon(if (hub.state.value.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play))
    .setOnClickListener { hub.togglePause() }.build()

/** Lists open as a side panel beside the still-playing video (MapWithContentTemplate, car API 7+). */
private fun CarContext.panel(content: Template, hub: PlaybackHub, extra: List<Action> = emptyList()): Template {
    val strip = ActionStrip.Builder().addAction(playPause(hub))
    extra.forEach(strip::addAction)
    return MapWithContentTemplate.Builder().setContentTemplate(content).setActionStrip(strip.build()).build()
}

/** Screens that should refresh when playback state or the UI language changes. */
private fun Screen.refreshOn(hub: PlaybackHub, key: (app.pitstop.video.player.HubState) -> Any?) {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            combine(hub.state.map(key).distinctUntilChanged(), I18n.language) { _, _ -> Unit }
                .collect { invalidate() }
        }
    }
}

/**
 * Root screen. Its map surface is where [CarVideoRenderer] draws the video. Parked flavor (a POI app):
 * MapWithContentTemplate, with a small now-playing card beside the video. Nav flavor (a navigation app):
 * NavigationTemplate, the video full screen with only Android Auto's floating buttons over it.
 */
class PlayerScreen(carContext: CarContext, private val hub: PlaybackHub) : Screen(carContext) {
    init {
        refreshOn(hub) { listOf(it.wantsToPlay, it.mode, it.drivingLocked, it.subtitle != null, it.subtitleOptions.isNotEmpty(), it.soloLive) }
        // Any other screen on top of this one is a panel / list: shrink the video beside it.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = hub.setPanelOpen(false)
            override fun onStop(owner: LifecycleOwner) = hub.setPanelOpen(true)
        })
    }

    override fun onGetTemplate(): Template {
        val s = hub.state.value
        val t = I18n.s
        val strip = ActionStrip.Builder()
            .addAction(
                Action.Builder().setTitle(t.browse).setIcon(carContext.icon(R.drawable.ic_list))
                    .setOnClickListener { screenManager.push(BrowseScreen(carContext, hub)) }.build()
            )
            .addAction(carContext.playPause(hub))
            .addAction(
                Action.Builder()
                    .setTitle(if (s.mode == DisplayMode.FULL) t.split else t.full)
                    .setIcon(carContext.icon(if (s.mode == DisplayMode.FULL) R.drawable.ic_split else R.drawable.ic_fullscreen))
                    .setOnClickListener { hub.toggleMode() }.build()
            )
        // A stream picked from a live list plays alone: there is no queue to open.
        if (!s.soloLive) strip.addAction(
            Action.Builder().setTitle(t.queue).setIcon(carContext.icon(R.drawable.ic_playlist_play))
                .setOnClickListener { screenManager.push(QueueScreen(carContext, hub)) }.build()
        )
        val actions = strip.build()
        // Right column (max 4), also all that shows while the app sits in Android Auto's side slot: previous /
        // next video, subtitles on/off, shrink to Browse. Seeking within a video is a drag on the picture or a tap
        // on its progress bar. A lone live stream has no previous / next: it keeps -10 s / +10 s.
        // While driving there is no picture (see CarPresentation): previous / next only.
        val prevAction = Action.Builder().setIcon(carContext.icon(R.drawable.ic_skip_previous)).setOnClickListener { hub.previous() }.build()
        val nextAction = Action.Builder().setIcon(carContext.icon(R.drawable.ic_skip_next)).setOnClickListener { hub.next() }.build()
        val side = if (s.drivingLocked && !s.soloLive) ActionStrip.Builder().addAction(prevAction).addAction(nextAction).build()
        else ActionStrip.Builder()
            .apply {
                if (s.soloLive) {
                    addAction(Action.Builder().setIcon(carContext.icon(R.drawable.ic_replay_10)).setOnClickListener { hub.seekBy(-10_000) }.build())
                    addAction(Action.Builder().setIcon(carContext.icon(R.drawable.ic_forward_10)).setOnClickListener { hub.seekBy(10_000) }.build())
                } else {
                    addAction(prevAction)
                    addAction(nextAction)
                }
            }
            .addAction(
                Action.Builder()
                    .setIcon(carContext.icon(if (s.subtitle != null) R.drawable.ic_subtitles else R.drawable.ic_subtitles_off))
                    .setOnClickListener { hub.toggleSubtitles() }.build()
            )
            .addAction(Action.Builder().setIcon(carContext.icon(R.drawable.ic_close)).setOnClickListener {
                screenManager.push(BrowseScreen(carContext, hub))
            }.build())
            .build()
        // Navigation build: no content pane, so the video gets the whole map surface. Android Auto fades
        // the buttons out after a few seconds; a tap brings them back (and shows the title, see CarPresentation).
        if (BuildConfig.NAV_ROUTE) {
            return NavigationTemplate.Builder().setActionStrip(actions).setMapActionStrip(side).build()
        }
        val item = s.current
        val card = Row.Builder()
            .setTitle(item?.title ?: t.appName)
            .apply { (item?.author ?: t.carPickSomething).let { if (it.isNotEmpty()) addText(it) } }
            .build()
        val content = PaneTemplate.Builder(Pane.Builder().addRow(card).build())
            .setHeader(Header.Builder().setTitle(t.nowPlaying).build())
            .build()
        return MapWithContentTemplate.Builder()
            .setContentTemplate(content)
            .setActionStrip(actions)
            .setMapController(MapController.Builder().setMapActionStrip(side).build())
            .build()
    }
}

/**
 * The current playlist / queue (including Bilibili parts). Tap an entry to jump to it. Above it, short
 * one-tap rows: the speed (videos and podcasts), the sleep timer and, while parked, the chapters.
 */
class QueueScreen(carContext: CarContext, private val hub: PlaybackHub) : Screen(carContext) {
    init {
        refreshOn(hub) { listOf(it.queue, it.index, it.subtitle, it.subtitleOptions, it.wantsToPlay, it.sleep, it.speedApplies, it.chapters.size, it.drivingLocked) }
        // The sleep timer's minutes left.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    kotlinx.coroutines.delay(30_000)
                    if (hub.state.value.sleep.untilMs != null) invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val s = hub.state.value
        val t = I18n.s
        val list = ItemList.Builder().setNoItemsMessage(t.nothingQueued)
        var options = 0
        // Speed: each tap the next one (1× → 1.25× … 2× → 0.5× …); songs and live streams play at 1×.
        if (s.speedApplies) {
            val speed = app.pitstop.video.core.Settings.playbackSpeed.value
            list.addItem(
                Row.Builder().setTitle(t.playbackSpeed).addText(PlaybackSpeed.label(speed))
                    .setOnClickListener { hub.setSpeed(PlaybackSpeed.cycle(speed)); invalidate() }.build()
            )
            options++
        }
        // Sleep timer: each tap the next choice (off → 15 → 30 → 60 min → end of item → off).
        val now = android.os.SystemClock.elapsedRealtime()
        val sleepText = when {
            s.sleep.atEnd -> t.sleepAtEnd
            else -> s.sleep.minutesLeft(now)?.let(t::sleepMinutesLeft) ?: t.sleepOff
        }
        list.addItem(
            Row.Builder().setTitle(t.sleepTimer).addText(sleepText).setImage(carContext.icon(R.drawable.ic_schedule))
                .setOnClickListener { hub.setSleepTimer(s.sleep.choice.next()) }.build()
        )
        options++
        // Chapters (their titles are text to read): parked only.
        if (s.chapters.isNotEmpty() && !s.drivingLocked) {
            list.addItem(
                Row.Builder().setTitle(t.chapters).addText(s.chapters.size.toString()).setBrowsable(true)
                    .setImage(carContext.icon(R.drawable.ic_list))
                    .setOnClickListener { screenManager.push(CarChaptersScreen(carContext, hub)) }.build()
            )
            options++
        }
        val limit = (carContext.listLimit() - options).coerceAtLeast(2)
        // Show the window of the queue around what's playing (one before, then what's next).
        val start = (s.index - 1).coerceAtLeast(0).coerceAtMost((s.queue.size - limit).coerceAtLeast(0))
        s.queue.withIndex().drop(start).take(limit).forEach { (i, item) ->
            val row = Row.Builder().setTitle(item.title.ifBlank { "—" })
            val sub = listOfNotNull(
                if (i == s.index) "▶ ${t.nowPlaying}" else null,
                item.author?.takeIf { it.isNotBlank() },
                formatDuration(item.durationSec).ifEmpty { null },
            )
            if (sub.isNotEmpty()) row.addText(sub.joinToString(" · "))
            if (i == s.index) row.setImage(carContext.icon(R.drawable.ic_play))
            row.setOnClickListener {
                if (i != s.index) hub.playQueue(s.queue, i)
                screenManager.pop()
            }
            list.addItem(row.build())
        }
        val title = if (s.queue.isEmpty()) t.queue else t.queueCount(s.index + 1, s.queue.size)
        val content = ListTemplate.Builder().setHeader(backHeader(title)).setSingleList(list.build()).build()
        val extra = buildList {
            add(Action.Builder().setIcon(carContext.icon(R.drawable.ic_skip_next)).setOnClickListener { hub.next() }.build())
            if (s.subtitleOptions.isNotEmpty()) {
                // Language choice: Off -> each language -> Off.
                add(
                    Action.Builder().setTitle(t.cc(s.subtitle)).setIcon(carContext.icon(R.drawable.ic_subtitles))
                        .setOnClickListener { hub.cycleSubtitles() }.build()
                )
            }
        }
        return carContext.panel(content, hub, extra)
    }
}

/** The playing video's chapters, around the one playing; tap one to jump there. Empty while the car moves. */
class CarChaptersScreen(carContext: CarContext, private val hub: PlaybackHub) : Screen(carContext) {
    init {
        refreshOn(hub) { listOf(it.chapters, it.drivingLocked) }
    }

    override fun onGetTemplate(): Template {
        val s = hub.state.value
        val t = I18n.s
        val chapters = if (s.drivingLocked) emptyList() else s.chapters
        val limit = carContext.listLimit()
        val current = chapterAt(chapters, hub.player.currentPosition)
        val start = (current - 1).coerceAtLeast(0).coerceAtMost((chapters.size - limit).coerceAtLeast(0))
        val list = ItemList.Builder().setNoItemsMessage(t.nothingHere)
        chapters.withIndex().drop(start).take(limit).forEach { (i, c) ->
            val row = Row.Builder().setTitle(c.title).addText(formatDuration(c.startMs / 1000).ifEmpty { "0:00" })
            if (i == current) row.setImage(carContext.icon(R.drawable.ic_play))
            row.setOnClickListener {
                hub.seekToChapter(i)
                screenManager.pop()
            }
            list.addItem(row.build())
        }
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(t.chapters)).setSingleList(list.build()).build(), hub)
    }
}

/** Source picker: YouTube / Bilibili / On this device / Playlists, and Exit. */
class BrowseScreen(carContext: CarContext, private val hub: PlaybackHub) : Screen(carContext) {
    init {
        refreshOn(hub) { listOf(it.wantsToPlay, it.upNext.size) }
    }

    override fun onGetTemplate(): Template {
        val t = I18n.s
        val list = ItemList.Builder()
        val graph = carContext.graph
        (graph.shownVideoSources + graph.shownLiveSources + graph.shownMusicSources).forEach { src ->
            list.addItem(
                Row.Builder().setTitle(t.sourceName(src.id)).setBrowsable(true)
                    .setImage(carContext.icon(when { src.id.music -> R.drawable.ic_music; src.id == SourceId.LOCAL -> R.drawable.ic_folder; else -> R.drawable.ic_video }))
                    .setOnClickListener { screenManager.push(SourceScreen(carContext, hub, src)) }.build()
            )
        }
        list.addItem(
            Row.Builder().setTitle(t.playlists).setBrowsable(true)
                .setImage(carContext.icon(R.drawable.ic_playlist_play))
                .setOnClickListener { screenManager.push(CarPlaylistsScreen(carContext, hub)) }.build()
        )
        val upNext = hub.state.value.upNext
        if (upNext.isNotEmpty()) {
            list.addItem(
                Row.Builder().setTitle(t.upNextCount(upNext.size)).setBrowsable(true)
                    .setImage(carContext.icon(R.drawable.ic_list))
                    .setOnClickListener { screenManager.push(QueueScreen(carContext, hub)) }.build()
            )
        }
        // Android Auto keeps navigation-category apps alive in the map slot; this is the real way out.
        list.addItem(
            Row.Builder().setTitle(t.exitApp).setImage(carContext.icon(R.drawable.ic_close))
                .setOnClickListener {
                    hub.player.pause()
                    carContext.finishCarApp()
                }.build()
        )
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(t.browse)).setSingleList(list.build()).build(), hub)
    }
}

/** Search + feeds for one source. */
class SourceScreen(carContext: CarContext, private val hub: PlaybackHub, private val source: VideoSource) : Screen(carContext) {
    init {
        refreshOn(hub) { it.wantsToPlay }
    }

    override fun onGetTemplate(): Template {
        val t = I18n.s
        val name = t.sourceName(source.id)
        val list = ItemList.Builder()
        if (source.supportsSearch) {
            list.addItem(
                Row.Builder().setTitle(t.search).setImage(carContext.icon(R.drawable.ic_search)).setBrowsable(true)
                    .setOnClickListener { screenManager.push(CarSearchScreen(carContext, hub, source)) }.build()
            )
        }
        source.feedsWith(carContext.graph.creators).forEach { feed ->
            list.addItem(
                Row.Builder().setTitle(feed.title).setBrowsable(true)
                    .setOnClickListener {
                        val title = "$name · ${feed.title}"
                        when (source.feedKind(feed)) {
                            FeedKind.SAVED_CREATORS -> screenManager.push(CarCreatorsScreen(carContext, hub, source))
                            FeedKind.FOLLOWED_WORKS -> screenManager.push(
                                ResultsScreen(carContext, hub, title, pages = { FeedPage(source.followedWorks(carContext.graph.creators)) })
                            )
                            // Following on the car: only the rooms that are live now.
                            FeedKind.LIVE_FOLLOWING -> screenManager.push(
                                ResultsScreen(carContext, hub, title) {
                                    source.following(carContext.graph.creators).filter { it.live }.mapNotNull { it.item }
                                }
                            )
                            // Following feeds and collections (favourites, charts ...) play in their order;
                            // discovery feeds queue recommendations.
                            FeedKind.COLLECTION, FeedKind.IN_ORDER -> screenManager.push(
                                ResultsScreen(
                                    carContext, hub, title, browsed = source.feedKind(feed) != FeedKind.COLLECTION,
                                    pages = { source.loadFeedPage(feed, it) },
                                )
                            )
                            FeedKind.DISCOVERY -> screenManager.push(ResultsScreen(carContext, hub, title) { source.loadFeed(feed) })
                        }
                    }.build()
            )
        }
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(name)).setSingleList(list.build()).build(), hub)
    }
}

/** The saved creators of one source; picking one lists their videos. */
class CarCreatorsScreen(carContext: CarContext, private val hub: PlaybackHub, private val source: VideoSource) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val t = I18n.s
        val name = t.sourceName(source.id)
        val list = ItemList.Builder().setNoItemsMessage(t.noSavedCreators)
        carContext.graph.creators.feedsFor(source.id).take(carContext.listLimit()).forEach { feed ->
            list.addItem(
                Row.Builder().setTitle(feed.title).setBrowsable(true)
                    .setOnClickListener {
                        screenManager.push(ResultsScreen(carContext, hub, "$name · ${feed.title}", pages = { source.loadFeedPage(feed, it) }))
                    }.build()
            )
        }
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(t.savedCreators)).setSingleList(list.build()).build(), hub)
    }
}

/** On-screen keyboard search (Android Auto only offers the keyboard while parked). */
class CarSearchScreen(carContext: CarContext, private val hub: PlaybackHub, private val source: VideoSource) : Screen(carContext) {
    override fun onGetTemplate(): Template {
        val t = I18n.s
        return SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) = Unit
            override fun onSearchSubmitted(searchText: String) {
                val q = searchText.trim()
                if (q.isNotEmpty()) screenManager.push(ResultsScreen(carContext, hub, t.searchFor(q)) { source.search(q) })
            }
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint(t.searchIn(t.sourceName(source.id)))
            .setShowKeyboardByDefault(true)
            .setItemList(ItemList.Builder().setNoItemsMessage(t.typeSearch).build())
            .build()
    }
}

/** A list of videos; picking one plays it (and queues the rest) and returns to the full-size video. */
class ResultsScreen(
    carContext: CarContext,
    private val hub: PlaybackHub,
    private val title: String,
    /**
     * A discovery list (feed, search): picking plays the item with recommendations after it (a live
     * stream alone). False for playlists and collections, which become the queue as they are.
     */
    private val browsed: Boolean = true,
    /** A list played in its order, page after page ([playsInOrder]); replaces [loader]. */
    private val pages: (suspend (cursor: String?) -> FeedPage)? = null,
    private val loader: suspend () -> List<VideoItem> = { emptyList() },
) : Screen(carContext) {
    private var items: List<VideoItem>? = null
    /** Cursor of the page after [items] ([pages]). */
    private var next: String? = null
    private var error: String? = null
    private val thumbs = mutableMapOf<String, Bitmap>()

    init {
        refreshOn(hub) { it.wantsToPlay }
        lifecycleScope.launch {
            try {
                val found = pages?.invoke(null)?.also { next = it.next }?.items ?: loader()
                // Blocked creators never show in feeds and searches (the user's playlists keep everything).
                items = if (browsed) found.filterNot { carContext.graph.source(it.source).isBlocked(it) } else found
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            invalidate()
            val shown = items.orEmpty().take(carContext.listLimit())
            val loader = carContext.graph.thumbnails
            shown.map { item -> async { loader.load(item, 240)?.let { thumbs[item.id] = it } } }.awaitAll()
            if (thumbs.isNotEmpty()) invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        error?.let {
            return carContext.panel(MessageTemplate.Builder(it).setHeader(backHeader(title)).build(), hub)
        }
        val loaded = items
            ?: return carContext.panel(ListTemplate.Builder().setHeader(backHeader(title)).setLoading(true).build(), hub)

        val list = ItemList.Builder().setNoItemsMessage(I18n.s.nothingHere)
        val shown = loaded.take(carContext.listLimit())
        shown.forEachIndexed { i, item ->
            val row = Row.Builder()
                .setTitle(item.title.ifBlank { "—" })
                .setOnClickListener {
                    when {
                        pages != null -> hub.playInOrder(loaded, i, next, own = !browsed, pages)
                        browsed -> hub.playBrowsed(loaded, i)
                        else -> hub.playQueue(loaded, i)
                    }
                    screenManager.popToRoot()
                }
            val sub = listOfNotNull(item.author?.takeIf { it.isNotBlank() }, formatDuration(item.durationSec).ifEmpty { null })
            if (sub.isNotEmpty()) row.addText(sub.joinToString(" · "))
            thumbs[item.id]?.let {
                row.setImage(CarIcon.Builder(IconCompat.createWithBitmap(it)).build(), Row.IMAGE_TYPE_LARGE)
            }
            list.addItem(row.build())
        }
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(title)).setSingleList(list.build()).build(), hub)
    }
}

/** The user's playlists (created on the phone). Picking one lists its videos and songs; tapping one plays from there. */
class CarPlaylistsScreen(carContext: CarContext, private val hub: PlaybackHub) : Screen(carContext) {
    init {
        refreshOn(hub) { it.wantsToPlay }
    }

    override fun onGetTemplate(): Template {
        val t = I18n.s
        val store = carContext.graph.playlists
        val list = ItemList.Builder().setNoItemsMessage(t.noPlaylistsCar)
        store.playlists.value.take(carContext.listLimit()).forEach { p ->
            val row = Row.Builder().setTitle(p.name).addText(t.itemCount(p.items))
            if (p.items.isEmpty()) {
                row.setOnClickListener { }
            } else {
                row.setBrowsable(true).setOnClickListener {
                    screenManager.push(ResultsScreen(carContext, hub, p.name, browsed = false) { store.get(p.id)?.items.orEmpty() })
                }
            }
            list.addItem(row.build())
        }
        return carContext.panel(ListTemplate.Builder().setHeader(backHeader(t.playlists)).setSingleList(list.build()).build(), hub)
    }
}
