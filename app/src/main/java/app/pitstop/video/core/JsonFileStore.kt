package app.pitstop.video.core

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Writes [text] to [file] via a sibling `.tmp` file with `fsync` and atomic replacement so a crash or
 * power loss mid-write never leaves a truncated file. Never deletes [file] before the replacement succeeds.
 */
internal fun atomicWriteText(file: File, text: String) {
    val parent = file.parentFile
    if (parent != null && !parent.exists()) parent.mkdirs()
    val tmp = File(parent, file.name + ".tmp")
    try {
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (e: Exception) {
        runCatching { tmp.delete() }
        throw e
    }
}

/**
 * Reads and parses [file]. If the file exists but fails to parse, copies it aside to `<name>.corrupt`
 * and logs the failure so the next save does not silently destroy the only copy of the user's data.
 */
internal fun <T> readJsonOrBackup(file: File, tag: String, default: () -> T, decode: (String) -> T): T {
    if (!file.exists()) return default()
    return try {
        decode(file.readText())
    } catch (e: Exception) {
        runCatching {
            val backup = File(file.parentFile, file.name + ".corrupt")
            if (!backup.exists()) file.copyTo(backup, overwrite = false)
        }
        ErrorLog.record(tag, "load", e)
        default()
    }
}

/**
 * Thread-safe, debounced, atomic JSON store backed by a [StateFlow].
 * Mutations update memory immediately under a lock and coalesce disk writes on [Dispatchers.IO].
 */
internal class JsonFileStore<T>(
    private val file: File,
    private val tag: String,
    default: () -> T,
    private val encode: (T) -> String,
    decode: (String) -> T,
    private val debounceMs: Long = 200L,
) {
    private val _state = MutableStateFlow(readJsonOrBackup(file, tag, default, decode))
    val state: StateFlow<T> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val stateLock = Any()
    private var pending: Job? = null

    val value: T get() = _state.value

    fun mutate(transform: (T) -> T): Boolean {
        val changed = synchronized(stateLock) {
            val before = _state.value
            val next = transform(before)
            if (next === before || next == before) {
                false
            } else {
                _state.value = next
                true
            }
        }
        if (changed) scheduleWrite()
        return changed
    }

    private fun scheduleWrite() {
        synchronized(stateLock) {
            if (pending?.isActive == true) return
            pending = scope.launch {
                if (debounceMs > 0L) delay(debounceMs)
                synchronized(stateLock) { pending = null }
                writeNow()
            }
        }
    }

    /** Immediately writes the latest in-memory snapshot to disk on [Dispatchers.IO]. */
    fun flushAsync() {
        synchronized(stateLock) {
            pending?.cancel()
            pending = null
        }
        scope.launch { writeNow() }
    }

    /** Synchronously flushes any pending write (for tests or shutdown hooks). */
    fun flushBlocking() {
        synchronized(stateLock) {
            pending?.cancel()
            pending = null
        }
        kotlinx.coroutines.runBlocking { writeNow() }
    }

    private suspend fun writeNow() {
        writeLock.withLock {
            val snapshot = _state.value
            runCatching { atomicWriteText(file, encode(snapshot)) }
                .onFailure { ErrorLog.record(tag, "save", it.javaClass.simpleName) }
        }
    }
}
