package android.content

import java.io.File

/** JVM stand-in: only what the shared sources ask of a Context (named preference files). */
abstract class Context {
    abstract fun getSharedPreferences(name: String, mode: Int): SharedPreferences
    abstract val cacheDir: File
    abstract val filesDir: File

    companion object { const val MODE_PRIVATE = 0 }
}
