package app.pitstop.video.desktop

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Where the desktop app keeps its settings, cookies, playlists and follows. */
object DataDirs {
    val root: File by lazy {
        val os = System.getProperty("os.name").lowercase()
        val home = System.getProperty("user.home")
        val base = when {
            os.contains("win") -> System.getenv("APPDATA")?.let(::File) ?: File(home, "AppData/Roaming")
            os.contains("mac") -> File(home, "Library/Application Support")
            else -> System.getenv("XDG_CONFIG_HOME")?.let(::File) ?: File(home, ".config")
        }
        File(base, "PitstopVideo").apply { mkdirs() }
    }
    val prefs: File get() = File(root, "prefs").apply { mkdirs() }
    val cache: File get() = File(root, "cache").apply { mkdirs() }

    /** Streamed media ([MediaDiskCache]): on Windows in Local, not Roaming, AppData (it can be large). */
    val mediaCache: File by lazy {
        val local = System.getenv("LOCALAPPDATA")?.let { File(it, "PitstopVideo") }
        File(local ?: root, "media-cache").apply { mkdirs() }
    }
}

/**
 * A SharedPreferences kept as one JSON file per name. Values are typed by the JSON value (string
 * sets as arrays); writes go to a temporary file first so a crash never leaves half a file.
 */
class FilePrefs(private val file: File) : SharedPreferences {
    private val values: MutableMap<String, Any> = load()

    private fun load(): MutableMap<String, Any> {
        val text = runCatching { file.readText() }.getOrNull() ?: return mutableMapOf()
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return mutableMapOf()
        return o.keySet().associateWithTo(mutableMapOf()) { k ->
            when (val v = o.get(k)) {
                is JSONArray -> (0 until v.length()).map { v.getString(it) }.toSet()
                else -> v
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        values.forEach { (k, v) -> o.put(k, if (v is Set<*>) JSONArray(v.toList()) else v) }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    override val all: Map<String, *> @Synchronized get() = values.toMap()
    @Synchronized override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    @Synchronized override fun getStringSet(key: String, defValues: Set<String>?) = values[key] as? Set<String> ?: defValues
    @Synchronized override fun getInt(key: String, defValue: Int) = (values[key] as? Number)?.toInt() ?: defValue
    @Synchronized override fun getLong(key: String, defValue: Long) = (values[key] as? Number)?.toLong() ?: defValue
    @Synchronized override fun getFloat(key: String, defValue: Float) = (values[key] as? Number)?.toFloat() ?: defValue
    @Synchronized override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
    @Synchronized override fun contains(key: String) = key in values
    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val puts = mutableMapOf<String, Any?>()
        private var clear = false
        override fun putString(key: String, value: String?) = apply { puts[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { puts[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = apply { puts[key] = value }
        override fun putLong(key: String, value: Long) = apply { puts[key] = value }
        override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
        override fun remove(key: String) = apply { puts[key] = null }
        override fun clear() = apply { clear = true }
        override fun apply() {
            commit()
        }
        override fun commit(): Boolean {
            synchronized(this@FilePrefs) {
                if (clear) values.clear()
                puts.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                runCatching { save() }
            }
            return true
        }
    }
}

/** The Context the shared sources get: named preference files in [DataDirs]. */
object DesktopContext : Context() {
    private val open = mutableMapOf<String, FilePrefs>()
    @Synchronized override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        open.getOrPut(name) { FilePrefs(File(DataDirs.prefs, "$name.json")) }
    override val cacheDir: File get() = DataDirs.cache
    override val filesDir: File get() = DataDirs.root
}
