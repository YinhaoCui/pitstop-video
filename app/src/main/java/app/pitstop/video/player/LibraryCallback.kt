package app.pitstop.video.player

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import app.pitstop.video.AppGraph
import app.pitstop.video.core.CreatorStore
import app.pitstop.video.core.FeedPage
import app.pitstop.video.core.HistoryEntry
import app.pitstop.video.core.I18n
import app.pitstop.video.core.LaterItems
import app.pitstop.video.core.Playlist
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's stores and the shown music platforms, as the media library reads them. */
internal class GraphLibraryData(private val graph: AppGraph) : LibraryData {
    override val playlists: List<Playlist> get() = graph.playlists.playlists.value
    override val later: LaterItems get() = graph.later.items.value
    override val history: List<HistoryEntry> get() = graph.history.entries.value
    override val musicSources: List<VideoSource> get() = graph.shownMusicSources
    override val creators: CreatorStore get() = graph.creators
}

/**
 * Answers media browsers (Android Auto's media app, Assistant, ...) from [library] and plays what they
 * pick through [hub], the same way the phone plays the same list. Callbacks arrive on the main thread;
 * lists and searches are worked out on an IO thread and answered with futures. [scope] runs on main.
 */
@OptIn(UnstableApi::class)
internal class LibraryCallback(
    private val library: MediaLibrary,
    private val hub: PlaybackHub,
    private val scope: CoroutineScope,
) : MediaLibrarySession.Callback {

    override fun onGetLibraryRoot(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        // Android Auto says how many root rows it shows (as tabs); the rest go under More.
        params?.extras?.getInt(MediaConstants.EXTRAS_KEY_ROOT_CHILDREN_LIMIT, 0)?.takeIf { it > 0 }?.let { library.rootLimit = it }
        val style = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
        }
        val root = library.nodeEntry(LibraryNode.Root).toMediaItem()
        return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(style).build()))
    }

    override fun onGetItem(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = future {
        val entry = MediaIds.decode(mediaId)?.let { library.entry(it) }
        if (entry == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(entry.toMediaItem(), null)
    }

    override fun onGetChildren(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
        page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val node = (MediaIds.decode(parentId) as? LibraryRef.Node)?.node
        if (node == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        else LibraryResult.ofItemList(library.page(node, page, pageSize).map { it.toMediaItem() }, params)
    }

    override fun onSearch(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> {
        scope.launch {
            val count = try {
                withContext(Dispatchers.IO) { library.search(query).size }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                0
            }
            session.notifySearchResultChanged(browser, query, count, params)
        }
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
        page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        LibraryResult.ofItemList(MediaLibrary.slice(library.search(query), page, pageSize).map { it.toMediaItem() }, params)
    }

    /**
     * A row was picked, or "play ..." was said (an item with only a search query). The hub plays it; the
     * items handed back are ignored by [HubPlayer], which leaves the queue to the hub.
     */
    override fun onSetMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        startIndex: Int, startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val picked = mediaItems.getOrNull(startIndex) ?: mediaItems.firstOrNull()
            ?: return Futures.immediateFailedFuture(UnsupportedOperationException())
        val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        scope.launch {
            val started = try {
                start(picked)
            } catch (e: CancellationException) {
                result.cancel(false)
                throw e
            } catch (e: Exception) {
                false
            }
            if (started) result.set(MediaSession.MediaItemsWithStartPosition(mediaItems, C.INDEX_UNSET, C.TIME_UNSET))
            else result.setException(UnsupportedOperationException(I18n.s.nothingHere))
        }
        return result
    }

    /** "Add to queue" from a media browser: the picked rows go after the queue. */
    override fun onAddMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        val result = SettableFuture.create<MutableList<MediaItem>>()
        scope.launch {
            val items = try {
                withContext(Dispatchers.IO) { mediaItems.flatMap { m -> MediaIds.decode(m.mediaId)?.let { itemsOf(it) }.orEmpty() } }
            } catch (e: CancellationException) {
                result.cancel(false)
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (items.isEmpty()) result.setException(UnsupportedOperationException(I18n.s.nothingHere))
            else {
                hub.addToQueue(items)
                result.set(mediaItems)
            }
        }
        return result
    }

    private suspend fun itemsOf(ref: LibraryRef): List<VideoItem> {
        val r = library.request(ref) ?: return emptyList()
        return if (ref is LibraryRef.Item) listOf(r.items[r.index]) else r.items
    }

    /** Plays what [item] asks for; false when there is nothing to play. */
    private suspend fun start(item: MediaItem): Boolean {
        val query = item.requestMetadata.searchQuery
        if (item.mediaId.isEmpty() && query != null) {
            val s = hub.state.value
            return when (val v = withContext(Dispatchers.IO) { library.voice(query, hasQueue = s.restored || s.current != null) }) {
                // The session presses play next; HubPlayer.play starts a restored queue.
                VoicePlay.Resume -> true
                is VoicePlay.Play -> { play(v.request); true }
                VoicePlay.NotFound -> false
            }
        }
        val ref = MediaIds.decode(item.mediaId) ?: return false
        val request = withContext(Dispatchers.IO) { library.request(ref) } ?: return false
        play(request)
        return true
    }

    /** The same hub calls the phone and car screen make for the same kind of list. */
    private fun play(r: PlayRequest) {
        when {
            r.shuffle -> hub.playShuffled(r.items)
            r.play == ListPlay.QUEUE -> hub.playQueue(r.items, r.index)
            r.play == ListPlay.BROWSED -> hub.playBrowsed(r.items, r.index)
            else -> hub.playInOrder(r.items, r.index, r.next, own = r.play == ListPlay.OWN_IN_ORDER) { cursor ->
                r.pages?.invoke(cursor) ?: FeedPage(emptyList())
            }
        }
    }

    /** Runs [block] on an IO thread; a failure answers "I/O error". */
    private fun <T : Any> future(block: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> {
        val result = SettableFuture.create<LibraryResult<T>>()
        scope.launch {
            val answer: LibraryResult<T> = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                result.cancel(false)
                throw e
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
            result.set(answer)
        }
        return result
    }
}

/** A library row as a media browser item; artwork is the item's (or folder's) thumbnail. */
@OptIn(UnstableApi::class)
internal fun LibraryEntry.toMediaItem(): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setArtworkUri(artUri?.let(Uri::parse))
        .setIsBrowsable(browsable)
        .setIsPlayable(!browsable)
        .setMediaType(
            when {
                browsable -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                item != null && !item.source.music -> MediaMetadata.MEDIA_TYPE_VIDEO
                else -> MediaMetadata.MEDIA_TYPE_MUSIC
            },
        )
    item?.let { metadata.setArtist(it.author) }
    group?.let { metadata.setExtras(Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }) }
    return MediaItem.Builder().setMediaId(MediaIds.encode(ref)).setMediaMetadata(metadata.build()).build()
}
