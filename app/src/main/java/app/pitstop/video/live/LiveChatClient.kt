package app.pitstop.video.live

import app.pitstop.video.bilibili.BiliApi
import app.pitstop.video.core.BiliChatCodec
import app.pitstop.video.core.ChatBackoff
import app.pitstop.video.core.ChatMessage
import app.pitstop.video.core.ChatProtocolException
import app.pitstop.video.core.ChatWatchdog
import app.pitstop.video.core.DESKTOP_UA
import app.pitstop.video.core.DouyuStt
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.TwitchIrc
import app.pitstop.video.core.VideoItem
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/** What the chat panel shows besides messages. */
sealed interface ChatEvent {
    data object Connecting : ChatEvent
    data object Connected : ChatEvent
    /** The connection dropped or failed; a retry follows. */
    data object Retrying : ChatEvent
    data class Message(val message: ChatMessage) : ChatEvent
}

/**
 * Reads a live room's chat (弹幕) as a viewer, without signing in: Bilibili's danmaku server,
 * Twitch's IRC, Douyu's STT server. Reconnects (with a growing pause) until the collector stops.
 */
class LiveChatClient(http: OkHttpClient, private val bili: BiliApi) {
    // Chat sockets stay open; no read timeout (the heartbeats keep them alive, a `watchdog` notices a dead one).
    private val ws = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(0, TimeUnit.SECONDS).build()

    fun supports(item: VideoItem) = item.source in setOf(SourceId.BILI_LIVE, SourceId.TWITCH, SourceId.DOUYU)

    fun events(item: VideoItem): Flow<ChatEvent> = flow {
        val backoff = ChatBackoff()
        var attempt = 0
        while (true) {
            emit(ChatEvent.Connecting)
            var openedAt = 0L
            var gotMessage = false
            var protocolError = false
            try {
                connect(item, attempt++).collect { e ->
                    if (e is ChatEvent.Connected) openedAt = System.nanoTime()
                    if (e is ChatEvent.Message) gotMessage = true
                    emit(e)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ChatProtocolException) {
                protocolError = true
            } catch (_: Exception) {
            }
            emit(ChatEvent.Retrying)
            // An open socket alone proves nothing (Bilibili opens it before checking the token).
            val openMs = if (openedAt == 0L) 0L else (System.nanoTime() - openedAt) / 1_000_000
            delay(backoff.next(ChatBackoff.proved(gotMessage, openMs, protocolError)))
        }
    }

    /** One connection ([attempt] picks the next server after a failure): ends when the socket closes. */
    private suspend fun connect(item: VideoItem, attempt: Int): Flow<ChatEvent> = when (item.source) {
        SourceId.BILI_LIVE -> {
            val info = bili.danmuInfo(item.id)
            socket(info.urls[attempt % info.urls.size], origin = "https://live.bilibili.com", heartbeatMs = 30_000,
                onOpen = { it.send(BiliChatCodec.auth(info.roomId, info.token, info.buvid, info.uid).toByteString()); it.send(BiliChatCodec.heartbeat().toByteString()) },
                heartbeat = { it.send(BiliChatCodec.heartbeat().toByteString()) },
                onBinary = { _, bytes -> BiliChatCodec.decode(bytes) },
            )
        }
        // Twitch only PINGs about every 5 minutes: after 4 quiet ones we ping it, and drop a socket
        // (half-open after sleep or a network change) that doesn't answer within a minute.
        SourceId.TWITCH -> socket("wss://irc-ws.chat.twitch.tv:443", origin = null, heartbeatMs = 0,
            watchdog = ChatWatchdog(probeAfterMs = 4 * 60_000L, graceMs = 60_000L), probe = { it.send(TwitchIrc.PING) },
            onOpen = { s -> TwitchIrc.login(item.id).forEach(s::send) },
            onText = { s, text ->
                text.split("\r\n").mapNotNull { line ->
                    if (line.startsWith("PING")) { s.send("PONG :tmi.twitch.tv"); null } else TwitchIrc.parse(line)
                }
            },
        )
        SourceId.DOUYU -> {
            var pending = ByteArray(0)
            // The proxy listens on several ports; move on to the next after a failure.
            socket("wss://danmuproxy.douyu.com:${DOUYU_PORTS[attempt % DOUYU_PORTS.size]}/", origin = "https://www.douyu.com", heartbeatMs = 40_000,
                onOpen = { s -> DouyuStt.login(item.id).forEach { s.send(it.toByteString()) } },
                heartbeat = { it.send(DouyuStt.heartbeat().toByteString()) },
                onBinary = { _, bytes ->
                    val (bodies, rest) = DouyuStt.split(pending + bytes)
                    pending = rest
                    bodies.mapNotNull(DouyuStt::message)
                },
            )
        }
        else -> throw IllegalArgumentException("no chat for ${item.source}")
    }

    private companion object {
        val DOUYU_PORTS = listOf(8506, 8505, 8504, 8503, 8502, 8501)
    }

    private fun socket(
        url: String,
        origin: String?,
        heartbeatMs: Long,
        /** Pings ([probe]) a silent socket and drops it when that gets no answer; null = never. */
        watchdog: ChatWatchdog? = null,
        probe: (WebSocket) -> Unit = {},
        onOpen: (WebSocket) -> Unit,
        heartbeat: (WebSocket) -> Unit = {},
        onText: (WebSocket, String) -> List<ChatMessage> = { _, _ -> emptyList() },
        onBinary: (WebSocket, ByteArray) -> List<ChatMessage> = { _, _ -> emptyList() },
    ): Flow<ChatEvent> = callbackFlow {
        val lastHeard = AtomicLong(System.nanoTime())
        val probed = AtomicBoolean(false)
        val req = Request.Builder().url(url).header("User-Agent", DESKTOP_UA).apply { origin?.let { header("Origin", it) } }.build()
        val socket = ws.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runCatching { onOpen(webSocket) }
                trySend(ChatEvent.Connected)
                if (heartbeatMs > 0) launch {
                    while (isActive) { delay(heartbeatMs); runCatching { heartbeat(webSocket) } }
                }
                lastHeard.set(System.nanoTime())
                if (watchdog != null) launch {
                    while (isActive) {
                        delay(15_000)
                        val silentMs = (System.nanoTime() - lastHeard.get()) / 1_000_000
                        when (watchdog.action(silentMs, probed.get())) {
                            ChatWatchdog.Action.WAIT -> {}
                            ChatWatchdog.Action.PROBE -> { probed.set(true); runCatching { probe(webSocket) } }
                            ChatWatchdog.Action.DROP -> {
                                webSocket.cancel()
                                close(SocketTimeoutException("no chat data for ${silentMs / 1000} s"))
                            }
                        }
                    }
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) = deliver(webSocket) { onText(webSocket, text) }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = deliver(webSocket) { onBinary(webSocket, bytes.toByteArray()) }
            /** A message that can't be read is skipped; a broken stream ([ChatProtocolException]) reconnects. */
            private fun deliver(webSocket: WebSocket, read: () -> List<ChatMessage>) {
                lastHeard.set(System.nanoTime())
                probed.set(false)
                val messages = try { read() } catch (e: ChatProtocolException) {
                    webSocket.cancel(); close(e); return
                } catch (_: Exception) { return }
                messages.forEach { trySend(ChatEvent.Message(it)) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { close(t) }
        })
        awaitClose { socket.cancel() }
    }.buffer(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
}
