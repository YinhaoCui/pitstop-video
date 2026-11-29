package android.util

/** JVM stand-in for android.util.Log: prints to stderr. */
object Log {
    @JvmStatic fun d(tag: String, msg: String): Int = print("D", tag, msg, null)
    @JvmStatic fun i(tag: String, msg: String): Int = print("I", tag, msg, null)
    @JvmStatic fun w(tag: String, msg: String): Int = print("W", tag, msg, null)
    @JvmStatic fun w(tag: String, msg: String, tr: Throwable?): Int = print("W", tag, msg, tr)
    @JvmStatic fun e(tag: String, msg: String): Int = print("E", tag, msg, null)
    @JvmStatic fun e(tag: String, msg: String, tr: Throwable?): Int = print("E", tag, msg, tr)

    private fun print(level: String, tag: String, msg: String, tr: Throwable?): Int {
        System.err.println("$level/$tag: $msg" + (tr?.let { " ($it)" } ?: ""))
        return 0
    }
}
