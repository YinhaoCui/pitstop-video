package app.pitstop.video.desktop

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Disk cache for streamed files, used by [StreamProxy]: each file keeps its start, from byte 0 up to as
 * far as it was played or preloaded (one contiguous piece, so there is no bookkeeping of holes). A song
 * played again, or the next one preloaded ([StreamProxy.precache]), starts from disk; the rest streams
 * in behind it and is added on. Least recently used files go first once [maxBytes] is passed.
 *
 * Keys come from [app.pitstop.video.player.MediaCacheKeys] (item + file, not the signed link).
 */
class MediaDiskCache(private val dir: File, private val maxBytes: Long) {
    /** The file's full size and type, learned from the server's first answer. */
    data class Meta(val total: Long, val contentType: String?)

    init { dir.mkdirs() }

    private val writers = ConcurrentHashMap.newKeySet<String>()

    private fun name(key: String) = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun data(key: String) = File(dir, name(key) + ".data")
    private fun metaFile(key: String) = File(dir, name(key) + ".meta")

    fun meta(key: String): Meta? = runCatching {
        val lines = metaFile(key).readLines()
        Meta(lines[0].toLong(), lines.getOrNull(1)?.ifEmpty { null })
    }.getOrNull()

    /** False when the stored start belongs to a file of another size and can't be removed (in use): don't cache then. */
    fun setMeta(key: String, meta: Meta): Boolean {
        val old = meta(key)
        // A different size means a different file under the same key: start over.
        if (old != null && old.total != meta.total) {
            val f = data(key)
            if (f.exists() && !f.delete()) return false
        }
        metaFile(key).writeText("${meta.total}\n${meta.contentType.orEmpty()}")
        return true
    }

    /** Bytes stored from the start of the file. */
    fun length(key: String): Long = data(key).length()

    /** Reads stored bytes [from, from + count). Marks the file as recently used. */
    fun read(key: String, from: Long, count: Int, into: ByteArray): Int {
        val f = data(key)
        RandomAccessFile(f, "r").use { raf ->
            raf.seek(from)
            return raf.read(into, 0, count)
        }
    }

    fun touch(key: String) { data(key).setLastModified(System.currentTimeMillis()) }

    /**
     * A writer that adds bytes at [offset], which must be where the stored start ends; null when that
     * isn't so or another download is already adding to this file. [Writer.close] when done.
     */
    fun writer(key: String, offset: Long): Writer? {
        if (!writers.add(key)) return null
        val f = data(key)
        if (f.length() != offset) { writers.remove(key); return null }
        return Writer(key, FileOutputStream(f, true))
    }

    inner class Writer(private val key: String, private val out: FileOutputStream) : AutoCloseable {
        private var failed = false
        fun write(bytes: ByteArray, count: Int) {
            if (failed) return
            runCatching { out.write(bytes, 0, count) }.onFailure { failed = true }
        }
        override fun close() {
            runCatching { out.close() }
            writers.remove(key)
            trim()
        }
    }

    /** Deletes least recently used files until the cache fits in [maxBytes]. */
    @Synchronized fun trim() {
        val files = dir.listFiles { f -> f.name.endsWith(".data") }?.toList() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            val size = f.length()
            // A file being written or read right now can't be deleted on Windows: it is skipped.
            if (f.delete()) {
                total -= size
                File(dir, f.name.removeSuffix(".data") + ".meta").delete()
            }
        }
    }

    companion object {
        /** Parses `Content-Range: bytes 0-99/1234` into (first byte, total); total null when "*". */
        fun contentRange(header: String?): Pair<Long, Long?>? {
            val m = Regex("""bytes\s+(\d+)-\d+/(\d+|\*)""").find(header ?: return null) ?: return null
            return m.groupValues[1].toLong() to m.groupValues[2].toLongOrNull()
        }

        /** Parses a request's `Range: bytes=a-` / `bytes=a-b` (one range only); null when absent or other. */
        fun requestRange(header: String?): Pair<Long, Long?>? {
            val m = Regex("""^bytes=(\d+)-(\d*)$""").find(header?.trim() ?: return null) ?: return null
            return m.groupValues[1].toLong() to m.groupValues[2].toLongOrNull()
        }
    }
}
