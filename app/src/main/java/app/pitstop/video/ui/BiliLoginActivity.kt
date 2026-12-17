package app.pitstop.video.ui

import android.webkit.CookieManager
import app.pitstop.video.bilibili.BiliCookieJar
import app.pitstop.video.graph

/** Bilibili's own mobile login page (password / SMS / captcha) in a WebView; cookies are copied on success. */
class BiliLoginActivity : BaseWebLoginActivity() {
    override val loginUrl = "https://passport.bilibili.com/h5-app/passport/login?gourl=https%3A%2F%2Fm.bilibili.com%2F"

    override fun onPageFinishedCheck(url: String, cookies: CookieManager): Boolean {
        val header = cookies.getCookie("https://www.bilibili.com") ?: return false
        if ("${BiliCookieJar.SESSDATA}=" !in header) return false
        graph.biliCookies.importCookieHeader(header)
        return true
    }
}
