package android.webkit

/** JVM stand-in: the desktop app has no WebView cookie store, so clearing it does nothing. */
class CookieManager private constructor() {
    fun removeAllCookies(callback: Any?) {}

    companion object {
        private val instance = CookieManager()
        @JvmStatic fun getInstance(): CookieManager = instance
    }
}
