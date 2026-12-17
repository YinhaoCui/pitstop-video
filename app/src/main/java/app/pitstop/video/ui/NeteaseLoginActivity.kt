package app.pitstop.video.ui

import android.webkit.CookieManager
import app.pitstop.video.graph

/** NetEase Cloud Music's own mobile login page (phone + SMS / password) in a WebView; cookies are copied on success. */
class NeteaseLoginActivity : BaseWebLoginActivity() {
    override val loginUrl = "https://y.music.163.com/m/login"

    override fun onPageFinishedCheck(url: String, cookies: CookieManager): Boolean {
        val header = cookies.getCookie("https://music.163.com") ?: return false
        if ("MUSIC_U=" !in header) return false
        graph.neteaseCookies.importCookieHeader(header)
        return true
    }
}
