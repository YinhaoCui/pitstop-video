package app.pitstop.video.core

import java.io.File
import org.json.JSONObject

/** Where playback was: [related] = the queue goes on with the platform's recommendations. */
data class QueuePlace(val index: Int, val positionMs: Long, val related: Boolean = false)

/**
 * The play queue on disk, so it is still there after the app was closed. The place in it changes all the
 * time and is a file of its own: a long queue isn't rewritten every few seconds.
 */
class QueueStore(private val queueFile: File, private val placeFile: File) {
    fun load(): Pair<List<VideoItem>, QueuePlace>? = runCatching {
        if (!queueFile.exists()) return null
        val queue = PlaylistOps.fromJson(queueFile.readText()).single().items
        val place = runCatching {
            JSONObject(placeFile.readText()).let { QueuePlace(it.getInt("index"), it.getLong("position"), it.optBoolean("related")) }
        }.getOrDefault(QueuePlace(0, 0))
        if (place.index in queue.indices) queue to place else null
    }.getOrNull()

    fun saveQueue(queue: List<VideoItem>) = write(queueFile, PlaylistOps.toJson(listOf(Playlist("queue", "queue", queue))))

    fun savePlace(p: QueuePlace) = write(
        placeFile, JSONObject().put("index", p.index).put("position", p.positionMs).put("related", p.related).toString(),
    )

    fun clear() {
        queueFile.delete()
        placeFile.delete()
    }

    private fun write(file: File, text: String) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
