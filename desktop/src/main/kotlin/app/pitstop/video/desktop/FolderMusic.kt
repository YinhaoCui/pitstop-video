package app.pitstop.video.desktop

import android.content.SharedPreferences
import app.pitstop.video.core.AudioFiles
import app.pitstop.video.core.Feed
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.VideoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/** Music folders the user added, kept in a preference file. */
class FolderList(private val prefs: SharedPreferences) {
    private val _folders = MutableStateFlow(read())
    val folders: StateFlow<List<File>> = _folders

    fun add(dir: File) {
        if (_folders.value.any { it.absolutePath == dir.absolutePath }) return
        save(_folders.value + dir)
    }

    fun remove(dir: File) = save(_folders.value.filterNot { it.absolutePath == dir.absolutePath })

    private fun save(list: List<File>) {
        prefs.edit().putString(KEY, JSONArray(list.map { it.absolutePath }).toString()).apply()
        _folders.value = list
    }

    private fun read(): List<File> {
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { File(arr.getString(it)) }
    }

    private companion object { const val KEY = "folders" }
}

/**
 * Songs in folders on this computer, browsed like the phone's Drive folders: each folder row opens
 * its subfolders and songs. Files play straight from disk.
 */
object FolderBrowse {
    const val DIR = "dir:"
    const val FILE = "file:"

    fun folderItem(source: SourceId, dir: File, title: String = dir.name.ifEmpty { dir.path }) =
        VideoItem(source, DIR + dir.absolutePath, title, author = dir.parentFile?.name)

    fun isFolder(item: VideoItem) = item.id.startsWith(DIR)

    /** Subfolders (that hold songs somewhere below) first, then songs, both by name. */
    suspend fun children(source: SourceId, dir: File): List<VideoItem> = withContext(Dispatchers.IO) {
        val entries = dir.listFiles().orEmpty().filter { !it.isHidden }
        val dirs = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }.map { folderItem(source, it) }
        val songs = entries.filter { it.isFile && AudioFiles.isAudio(it.name, "") }.sortedBy { it.name.lowercase() }.map { f ->
            VideoItem(source, FILE + f.absolutePath, f.nameWithoutExtension, author = dir.name)
        }
        dirs + songs
    }

    fun resolve(item: VideoItem): PlayableStream {
        val file = File(item.id.removePrefix(FILE))
        if (!item.id.startsWith(FILE) || !file.isFile) throw UserFacingException(I18n.s.noAudioStream)
        // Songs are audio only; a video file dropped on the window plays with its picture.
        return PlayableStream(file.toURI().toString(), audioOnly = AudioFiles.isAudio(file.name, ""))
    }
}

/** "On this computer": the user's music folders (the system Music folder until others are added). */
class ComputerMusicSource(prefs: SharedPreferences) : VideoSource {
    override val id = SourceId.LOCAL_MUSIC
    override val displayName get() = I18n.s.onThisComputer
    override val supportsSearch get() = true
    val folders = FolderList(prefs)

    /** The added folders, or the system Music folder while none are added. */
    fun shownFolders(): List<File> = folders.folders.value.ifEmpty {
        listOfNotNull(File(System.getProperty("user.home"), "Music").takeIf { it.isDirectory })
    }

    override fun feeds() = listOf(Feed(FEED, I18n.s.driveFolders))

    override suspend fun load(feed: Feed): List<VideoItem> {
        val roots = shownFolders()
        // One folder: show what is inside it straight away.
        return if (roots.size == 1) FolderBrowse.children(id, roots[0]) else roots.map { FolderBrowse.folderItem(id, it) }
    }

    override suspend fun search(query: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val q = query.lowercase()
        shownFolders().asSequence()
            .flatMap { root -> root.walkTopDown().maxDepth(8) }
            .filter { it.isFile && AudioFiles.isAudio(it.name, "") && it.name.lowercase().contains(q) }
            .take(300)
            .map { VideoItem(id, FolderBrowse.FILE + it.absolutePath, it.nameWithoutExtension, author = it.parentFile?.name) }
            .toList()
    }

    override fun isFolder(item: VideoItem) = FolderBrowse.isFolder(item)
    override suspend fun browse(item: VideoItem) = FolderBrowse.children(id, File(item.id.removePrefix(FolderBrowse.DIR)))
    override suspend fun resolve(item: VideoItem) = FolderBrowse.resolve(item)

    companion object { const val FEED = "folders" }
}

/**
 * Google Drive on the desktop, two ways:
 * - The folder Google Drive for desktop syncs ([syncFolder], found by itself or added by hand):
 *   plain files, no sign-in.
 * - Google sign-in with Google's own picker ([cloud]): the songs picked there stream from Drive
 *   (drive.file scope, like the phone).
 */
class DesktopDriveSource(prefs: SharedPreferences, val cloud: DriveCloud) : VideoSource {
    override val id = SourceId.GDRIVE
    override val displayName get() = I18n.s.googleDrive
    override val supportsSearch get() = false
    val folders = FolderList(prefs)

    /** "My Drive" of Google Drive for desktop: a drive letter (stream mode) or a folder in the profile (mirror mode). */
    val detected: File? by lazy {
        val names = listOf("My Drive", "我的云端硬盘", "我的雲端硬碟")
        val candidates = File.listRoots().flatMap { root -> names.map { File(root, it) } } +
            names.map { File(System.getProperty("user.home"), it) }
        candidates.firstOrNull { runCatching { it.isDirectory }.getOrDefault(false) }
    }

    fun syncFolders(): List<File> = listOfNotNull(detected) + folders.folders.value.filter { it.absolutePath != detected?.absolutePath }

    override fun feeds() = buildList {
        add(Feed(SYNC_FEED, I18n.s.driveSyncFolder))
        if (cloud.signedIn.value) add(Feed(PICKED_FEED, I18n.s.drivePicked))
    }

    override suspend fun load(feed: Feed): List<VideoItem> = when (feed.key) {
        PICKED_FEED -> cloud.picked.value.map { cloud.item(it) }
        else -> {
            val roots = syncFolders()
            if (roots.size == 1) FolderBrowse.children(id, roots[0]) else roots.map { FolderBrowse.folderItem(id, it) }
        }
    }

    override suspend fun search(query: String): List<VideoItem> = emptyList()
    override fun isFolder(item: VideoItem) = FolderBrowse.isFolder(item)
    override suspend fun browse(item: VideoItem) = FolderBrowse.children(id, File(item.id.removePrefix(FolderBrowse.DIR)))

    override suspend fun resolve(item: VideoItem): PlayableStream =
        if (item.id.startsWith(FolderBrowse.FILE)) FolderBrowse.resolve(item) else cloud.resolve(item)

    companion object {
        const val SYNC_FEED = "sync"
        const val PICKED_FEED = "picked"
    }
}
