package app.pitstop.video.core

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

fun buildHttpClient(cookieJar: CookieJar, cacheDir: File? = null): OkHttpClient = OkHttpClient.Builder()
    .cookieJar(cookieJar)
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .apply { if (cacheDir != null) cache(Cache(File(cacheDir, "http_cache"), 20L * 1024 * 1024)) }
    .addInterceptor { chain -> chain.proceed(withBiliHeaders(chain.request())) }
    .build()

/**
 * Bilibili rejects API/CDN requests without a browser UA + Referer. Its video servers (bilivideo.com,
 * seen Nov 2026 on upos-sz-mirrorcosov) also answer HTTP 567 to a request for a whole file without a
 * Range header, which is how the player starts a stream; asking for "bytes=0-" gets the same file.
 */
fun withBiliHeaders(req: Request): Request {
    val host = req.url.host
    val cdn = hostMatchesDomain(host, "bilivideo.com") || hostMatchesDomain(host, "bilivideo.cn")
    if (!(cdn || hostMatchesDomain(host, "bilibili.com") || hostMatchesDomain(host, "hdslb.com"))) return req
    return req.newBuilder().apply {
        if (req.header("User-Agent") == null) header("User-Agent", DESKTOP_UA)
        if (req.header("Referer") == null) header("Referer", "https://www.bilibili.com/")
        if (cdn && req.method == "GET" && req.header("Range") == null) header("Range", "bytes=0-")
    }.build()
}

/** Executes this OkHttp [Call] and cancels the underlying socket immediately if the coroutine is cancelled. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}

/** Like [runCatching], but always rethrows [CancellationException] so structured concurrency is preserved. */
inline fun <R> runCatchingCancellable(block: () -> R): Result<R> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

suspend fun OkHttpClient.getString(request: Request): String = newCall(request).await().use { resp ->
    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for ${request.url.encodedPath}")
    withContext(Dispatchers.IO) { resp.body?.string() ?: throw IOException("Empty body") }
}
