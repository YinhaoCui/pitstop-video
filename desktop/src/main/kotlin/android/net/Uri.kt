package android.net

import java.io.File

/** JVM stand-in for the one Uri call the shared code makes (subtitle files). */
class Uri private constructor(private val value: String) {
    override fun toString() = value

    companion object {
        @JvmStatic fun fromFile(file: File): Uri = Uri(file.toURI().toString())
    }
}
