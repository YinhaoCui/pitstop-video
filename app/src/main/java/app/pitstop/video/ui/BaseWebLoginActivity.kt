package app.pitstop.video.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Shared base for WebView-based site logins (Bilibili, NetEase, YouTube): handles edge-to-edge insets,
 * cookie manager setup, in-page Back navigation (for 2FA / captcha steps), and proper WebView teardown.
 */
abstract class BaseWebLoginActivity : ComponentActivity() {
    private var webView: WebView? = null

    protected abstract val loginUrl: String

    protected open fun configureWebView(webView: WebView, cookies: CookieManager) = Unit

    /** Called on every page finish; return true once sign-in cookies have been captured to finish with RESULT_OK. */
    protected abstract fun onPageFinishedCheck(url: String, cookies: CookieManager): Boolean

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val cookies = CookieManager.getInstance().apply { setAcceptCookie(true) }
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            cookies.setAcceptThirdPartyCookies(this, true)
            configureWebView(this, cookies)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (onPageFinishedCheck(url, cookies)) {
                        setResult(RESULT_OK)
                        finish()
                    }
                }
            }
        }
        webView = web
        ViewCompat.setOnApplyWindowInsetsListener(web) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = webView
                if (w != null && w.canGoBack()) w.goBack()
                else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        setContentView(web)
        web.loadUrl(loginUrl)
    }

    override fun onDestroy() {
        webView?.let { w ->
            w.stopLoading()
            w.webViewClient = WebViewClient()
            w.destroy()
        }
        webView = null
        super.onDestroy()
    }
}
