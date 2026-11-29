package app.pitstop.video.desktop

import android.content.SharedPreferences
import app.pitstop.video.core.AudioFiles
import app.pitstop.video.core.I18n
import app.pitstop.video.core.PlayableStream
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.UserFacingException
import app.pitstop.video.core.VideoItem
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Desktop
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties

/**
 * Build-time Google settings (desktop/build.gradle.kts writes them from local.properties / -P /
 * environment): a "Desktop app" OAuth client of the pitstop-video Cloud project and a browser API key
 * for Google's picker. Without them Drive sign-in is hidden behind a "not set up" note.
 */
object GoogleConfig {
    private val props = Properties().apply {
        GoogleConfig::class.java.getResourceAsStream("/pitstop-google.properties")?.use { load(it) }
    }
    val clientId: String = props.getProperty("clientId").orEmpty()
    val clientSecret: String = props.getProperty("clientSecret").orEmpty()
    val apiKey: String = props.getProperty("apiKey").orEmpty()
    val appId: String = props.getProperty("appId").orEmpty()
    val configured get() = clientId.isNotEmpty() && apiKey.isNotEmpty() && appId.isNotEmpty()
}

data class PickedFile(val id: String, val name: String, val mimeType: String)

/**
 * Google Drive through the user's Google account: sign-in in the browser (OAuth for installed apps:
 * loopback redirect + PKCE), then Google's own Drive picker in a local page. Only `drive.file` is
 * asked for, so the app sees just the songs picked there, as on the phone.
 */
class DriveCloud(private val prefs: SharedPreferences, private val http: OkHttpClient) {
    private val _signedIn = MutableStateFlow(prefs.getString(REFRESH, null) != null)
    val signedIn: StateFlow<Boolean> = _signedIn
    private val _picked = MutableStateFlow(readPicked())
    val picked: StateFlow<List<PickedFile>> = _picked

    @Volatile private var access: Pair<String, Long>? = null

    fun item(f: PickedFile) = VideoItem(SourceId.GDRIVE, "drive:" + f.id, f.name.substringBeforeLast('.'), author = "Google Drive")

    suspend fun resolve(item: VideoItem): PlayableStream {
        val id = item.id.removePrefix("drive:")
        return PlayableStream(
            "$API/files/$id?alt=media&acknowledgeAbuse=true&supportsAllDrives=true",
            headers = mapOf("Authorization" to "Bearer ${token()}"),
            audioOnly = true,
        )
    }

    /** Opens Google's sign-in page in the browser and waits (up to 5 minutes) for the redirect back. */
    suspend fun signIn() {
        if (!GoogleConfig.configured) throw UserFacingException(I18n.s.googleNotConfigured)
        val verifier = randomToken(48)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = randomToken(16)
        val code = CompletableDeferred<String>()
        val server = loopback { ex ->
            val q = queryOf(ex.requestURI.rawQuery)
            if (q["state"] == state && q["code"] != null) {
                respond(ex, page(I18n.s.browserDone))
                code.complete(q["code"]!!)
            } else {
                respond(ex, page(q["error"] ?: "?"))
                code.completeExceptionally(UserFacingException(I18n.s.googleFailed(q["error"])))
            }
        }
        try {
            val redirect = "http://127.0.0.1:${server.address.port}/"
            browse(
                "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&access_type=offline&prompt=consent" +
                    "&client_id=${enc(GoogleConfig.clientId)}&redirect_uri=${enc(redirect)}&scope=${enc(SCOPE)}" +
                    "&code_challenge=$challenge&code_challenge_method=S256&state=$state",
            )
            val got = withTimeout(5 * 60_000) { code.await() }
            val json = tokenCall(
                FormBody.Builder().add("code", got).add("client_id", GoogleConfig.clientId)
                    .add("client_secret", GoogleConfig.clientSecret).add("redirect_uri", redirect)
                    .add("grant_type", "authorization_code").add("code_verifier", verifier).build(),
            )
            val refresh = json.optString("refresh_token").ifEmpty { throw UserFacingException(I18n.s.googleFailed("no refresh token")) }
            prefs.edit().putString(REFRESH, refresh).apply()
            access = json.getString("access_token") to System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000
            _signedIn.value = true
        } finally {
            server.stop(0)
        }
    }

    /** Google's Drive picker in a local page; returns how many songs were added. */
    suspend fun pick(): Int {
        val token = token()
        val state = randomToken(16)
        val result = CompletableDeferred<List<PickedFile>>()
        val lang = I18n.s.language.tag
        val server = loopback { ex ->
            when {
                ex.requestURI.path == "/picked" && queryOf(ex.requestURI.rawQuery)["s"] == state -> {
                    val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
                    respond(ex, "ok", "text/plain")
                    val arr = runCatching { JSONArray(body) }.getOrElse { JSONArray() }
                    result.complete((0 until arr.length()).map { arr.getJSONObject(it) }.map {
                        PickedFile(it.getString("id"), it.optString("name"), it.optString("mimeType"))
                    })
                }
                ex.requestURI.path == "/" && queryOf(ex.requestURI.rawQuery)["s"] == state ->
                    respond(ex, pickerPage(token, state, lang))
                else -> respond(ex, "", "text/plain", 404)
            }
        }
        try {
            browse("http://127.0.0.1:${server.address.port}/?s=$state")
            val files = withTimeout(15 * 60_000) { result.await() }.filter { AudioFiles.isAudio(it.name, it.mimeType) }
            val have = _picked.value.map { it.id }.toSet()
            val fresh = files.filter { it.id !in have }
            savePicked(_picked.value + fresh)
            return fresh.size
        } finally {
            server.stop(0)
        }
    }

    fun clearPicked() = savePicked(emptyList())

    fun signOut() {
        val refresh = prefs.getString(REFRESH, null)
        prefs.edit().remove(REFRESH).apply()
        access = null
        _signedIn.value = false
        if (refresh != null) Thread {
            runCatching { http.newCall(Request.Builder().url("https://oauth2.googleapis.com/revoke?token=${enc(refresh)}").post(FormBody.Builder().build()).build()).execute().close() }
        }.start()
    }

    /** A fresh access token (kept until 5 minutes before it runs out). */
    suspend fun token(): String {
        access?.let { (t, until) -> if (System.currentTimeMillis() < until - 5 * 60_000) return t }
        val refresh = prefs.getString(REFRESH, null) ?: throw UserFacingException(I18n.s.needDriveLogin)
        val json = tokenCall(
            FormBody.Builder().add("refresh_token", refresh).add("client_id", GoogleConfig.clientId)
                .add("client_secret", GoogleConfig.clientSecret).add("grant_type", "refresh_token").build(),
        )
        val t = json.getString("access_token")
        access = t to System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000
        return t
    }

    private suspend fun tokenCall(body: FormBody): JSONObject = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build()).execute().use { resp ->
            val json = JSONObject(resp.body?.string().orEmpty().ifEmpty { "{}" })
            if (!resp.isSuccessful) {
                if (json.optString("error") == "invalid_grant") signOut()
                throw UserFacingException(I18n.s.googleFailed(json.optString("error_description").ifEmpty { json.optString("error") }))
            }
            json
        }
    }

    private fun loopback(handler: (HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { ex -> runCatching { handler(ex) }; ex.close() }
            start()
        }

    private fun respond(ex: HttpExchange, body: String, type: String = "text/html; charset=utf-8", code: Int = 200) {
        val bytes = body.toByteArray()
        ex.responseHeaders.set("Content-Type", type)
        ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
    }

    private fun page(text: String) =
        "<!doctype html><meta charset=utf-8><title>Pitstop Video</title><body style=\"font:16px system-ui;margin:48px\">${esc(text)}</body>"

    /** Google's picker: Drive files (folders open, songs get picked), several at once. */
    private fun pickerPage(token: String, state: String, lang: String) = """
        <!doctype html><meta charset=utf-8><title>Pitstop Video · Google Drive</title>
        <body style="font:16px system-ui;margin:48px"><p id=msg></p>
        <script>
        function build() {
          var view = new google.picker.DocsView(google.picker.ViewId.DOCS).setIncludeFolders(true).setSelectFolderEnabled(false);
          new google.picker.PickerBuilder()
            .addView(view)
            .enableFeature(google.picker.Feature.MULTISELECT_ENABLED)
            .setOAuthToken(${js(token)})
            .setDeveloperKey(${js(GoogleConfig.apiKey)})
            .setAppId(${js(GoogleConfig.appId)})
            .setLocale(${js(lang)})
            .setCallback(function (data) {
              var a = data[google.picker.Response.ACTION];
              if (a !== google.picker.Action.PICKED && a !== google.picker.Action.CANCEL) return;
              var docs = (data[google.picker.Response.DOCUMENTS] || []).map(function (d) {
                return { id: d[google.picker.Document.ID], name: d[google.picker.Document.NAME], mimeType: d[google.picker.Document.MIME_TYPE] };
              });
              fetch('/picked?s=$state', { method: 'POST', body: JSON.stringify(docs) })
                .then(function () { document.getElementById('msg').textContent = ${js(I18n.s.browserDone)}; });
            })
            .build().setVisible(true);
        }
        </script>
        <script src="https://apis.google.com/js/api.js" onload="gapi.load('picker', { callback: build })"></script>
    """.trimIndent()

    private fun savePicked(list: List<PickedFile>) {
        prefs.edit().putString(PICKED, JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("mime", it.mimeType) }).toString()).apply()
        _picked.value = list
    }

    private fun readPicked(): List<PickedFile> {
        val arr = runCatching { JSONArray(prefs.getString(PICKED, "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { PickedFile(it.getString("id"), it.optString("name"), it.optString("mime")) }
    }

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val API = "https://www.googleapis.com/drive/v3"
        const val REFRESH = "refresh_token"
        const val PICKED = "picked"

        fun randomToken(bytes: Int): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun js(s: String) = JSONObject.quote(s).replace("</", "<\\/")

        fun queryOf(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { '=' in it }.associate {
            val (k, v) = it.split('=', limit = 2)
            java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
        }

        fun browse(url: String) {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(url))
            else Runtime.getRuntime().exec(arrayOf("cmd", "/c", "start", "", url))
        }
    }
}
