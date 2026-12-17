package app.pitstop.video.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import app.pitstop.video.core.hostMatchesDomain
import app.pitstop.video.graph

/**
 * Google's own sign-in page in a WebView; when it lands back on YouTube, the youtube.com session
 * cookies are handed to [app.pitstop.video.youtube.YouTubeAccount]. No OAuth client is involved.
 *
 * Google refuses sign-in in pages it detects as embedded ("This browser or app may not be secure"),
 * so the page gets a plain mobile Chrome user agent and no `X-Requested-With` app header.
 */
class YouTubeLoginActivity : BaseWebLoginActivity() {
    override val loginUrl = LOGIN_URL

    // RestrictedApi: lint takes the WebViewFeature constant for a library-internal one; it is public.
    @SuppressLint("RestrictedApi")
    override fun configureWebView(webView: WebView, cookies: CookieManager) {
        webView.settings.userAgentString = browserUserAgent(webView.settings.userAgentString)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(webView.settings, emptySet())
        }
    }

    override fun onPageFinishedCheck(url: String, cookies: CookieManager): Boolean {
        val host = Uri.parse(url).host.orEmpty()
        if (!hostMatchesDomain(host, "youtube.com")) return false
        val header = cookies.getCookie("https://www.youtube.com") ?: return false
        if ("SAPISID=" !in header) return false
        cookies.flush()
        graph.youTubeAccount.completeWebSignIn(header)
        return true
    }

    private companion object {
        /** Google sign-in for the YouTube service; YouTube then sets its own session cookies and opens m.youtube.com. */
        val LOGIN_URL = "https://accounts.google.com/ServiceLogin?service=youtube&passive=true&continue=" +
            Uri.encode("https://www.youtube.com/signin?action_handle_signin=true&app=m&next=" + Uri.encode("https://m.youtube.com/"))

        private val VERSION_MARKER = Regex("""Version/\d+(\.\d+)* """)

        /** The WebView's own UA minus the WebView markers ("; wv", "Version/4.0"), i.e. what Chrome sends. */
        fun browserUserAgent(webViewUa: String) =
            webViewUa.replace("; wv)", ")").replace(VERSION_MARKER, "")
    }
}
