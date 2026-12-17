package app.pitstop.video.bilibili

import android.content.SharedPreferences
import app.pitstop.video.core.SiteCookieJar
import kotlinx.coroutines.flow.StateFlow

/**
 * Persists bilibili.com cookies (login session SESSDATA/bili_jct, device id buvid3) in app-private prefs.
 * Cookies for any other host are not stored.
 */
class BiliCookieJar(prefs: SharedPreferences) : SiteCookieJar(prefs, DOMAIN, SESSDATA) {
    val loggedIn: StateFlow<Boolean> get() = signedIn

    /** Signs out but keeps the anonymous device id cookies. */
    fun logout() {
        putAll(SESSION_KEYS.associateWith { "" })
    }

    companion object {
        const val DOMAIN = "bilibili.com"
        const val SESSDATA = "SESSDATA"
        private val SESSION_KEYS = listOf(SESSDATA, "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid")
    }
}
