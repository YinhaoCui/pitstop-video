package app.pitstop.video.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/** One line of a live room's chat (弹幕). [color] is 0xRRGGBB when the site gives one. */
data class ChatMessage(
    val user: String,
    val text: String,
    val color: Int? = null,
    val kind: Kind = Kind.CHAT,
    /** Super Chat / paid message amount as the site shows it ("¥30"). */
    val price: String? = null,
) {
    enum class Kind { CHAT, SUPER_CHAT }
}

/**
 * Blocked words: a message containing any of them is hidden. Case, full-width / half-width forms
 * and spaces don't matter ("ＡＢＣ", "a b c" and "abc" all match "abc").
 */
object ChatFilter {
    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).lowercase().filterNot { it.isWhitespace() }

    /** [words] already normalised (see [prepare]). */
    fun blocked(m: ChatMessage, words: List<String>): Boolean {
        if (words.isEmpty()) return false
        val text = normalize(m.text)
        return words.any { it.isNotEmpty() && text.contains(it) }
    }

    fun prepare(words: Collection<String>): List<String> = words.map(::normalize).filter { it.isNotEmpty() }.distinct()
}

/** The chat server sent bytes that can't be a packet: the connection is dropped and made again. */
class ChatProtocolException(message: String) : java.io.IOException(message)

/**
 * The pause before reconnecting to a chat server: 2 s, doubling up to a minute. It starts over only
 * after a connection that proved itself ([proved]); a server that accepts the socket and then drops
 * it (rejected token, risk control, rate limit) keeps backing off.
 */
class ChatBackoff(private val first: Long = 2_000L, private val max: Long = 60_000L) {
    private var pause = first

    /** The pause before the next try, after a connection that [proved] itself or not. */
    fun next(proved: Boolean): Long {
        if (proved) pause = first
        return pause.also { pause = (pause * 2).coerceAtMost(max) }
    }

    companion object {
        const val PROVEN_MS = 30_000L

        /**
         * A connection worked if a chat message came through or it stayed open [PROVEN_MS] (a quiet
         * room), and it didn't end on a [ChatProtocolException] (a server repeating a corrupt packet
         * would otherwise be reconnected to every 2 s).
         */
        fun proved(gotMessage: Boolean, openMs: Long, protocolError: Boolean = false) =
            !protocolError && (gotMessage || openMs >= PROVEN_MS)
    }
}

/**
 * Notices a dead (half-open) chat socket: after [probeAfterMs] of silence it asks the server for a
 * sign of life (a ping); if nothing at all arrives [graceMs] after that, the socket is dropped.
 */
class ChatWatchdog(private val probeAfterMs: Long, private val graceMs: Long) {
    enum class Action { WAIT, PROBE, DROP }

    /** What to do after [silentMs] without data; [probed] = a ping went out since the last data. */
    fun action(silentMs: Long, probed: Boolean): Action = when {
        silentMs >= probeAfterMs + graceMs -> Action.DROP
        silentMs >= probeAfterMs && !probed -> Action.PROBE
        else -> Action.WAIT
    }
}

/**
 * Bilibili live danmaku: binary packets (16-byte big-endian header: length, header length,
 * protocol version, operation, sequence) carrying JSON; version 2 bodies are zlib batches of packets.
 */
object BiliChatCodec {
    const val OP_HEARTBEAT = 2
    const val OP_MESSAGE = 5
    const val OP_AUTH = 7

    fun packet(op: Int, body: String): ByteArray {
        val b = body.toByteArray()
        return ByteBuffer.allocate(16 + b.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(16 + b.size).putShort(16).putShort(1).putInt(op).putInt(1).put(b).array()
    }

    /** [uid] 0 = signed out (Bilibili then hides other viewers' names). */
    fun auth(roomId: Long, token: String, buvid: String?, uid: Long = 0): ByteArray = packet(
        OP_AUTH,
        JSONObject().put("uid", uid).put("roomid", roomId).put("protover", 2).put("platform", "web").put("type", 2)
            .put("key", token).apply { buvid?.let { put("buvid", it) } }.toString(),
    )

    fun heartbeat(): ByteArray = packet(OP_HEARTBEAT, "[object Object]")

    /**
     * Chat lines in one WebSocket frame (several packets, possibly a zlib batch of more). A header
     * shorter than 16 bytes can't be skipped safely (a length of 0 would loop forever): it throws
     * [ChatProtocolException]. A body that can't be read (a broken zlib batch) is skipped.
     */
    fun decode(frame: ByteArray): List<ChatMessage> = decode(frame, depth = 0)

    private fun decode(frame: ByteArray, depth: Int): List<ChatMessage> {
        if (depth > MAX_DECODE_DEPTH) return emptyList()
        val out = mutableListOf<ChatMessage>()
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)
        while (buf.remaining() >= 16) {
            val start = buf.position()
            val len = buf.getInt()
            val headerLen = buf.getShort().toInt()
            val ver = buf.getShort().toInt()
            val op = buf.getInt()
            buf.getInt()
            if (len < 16 || headerLen < 16 || len < headerLen) throw ChatProtocolException("bad danmaku header: length $len, header $headerLen")
            if (start + len > frame.size) break
            val body = frame.copyOfRange(start + headerLen, start + len)
            if (op == OP_MESSAGE) {
                if (ver == 2) out += runCatching { decode(inflate(body), depth + 1) }.getOrDefault(emptyList())
                else runCatching { message(JSONObject(String(body))) }.getOrNull()?.let(out::add)
            }
            buf.position(start + len)
        }
        return out
    }

    /** Chat only: DANMU_MSG and SUPER_CHAT_MESSAGE. Gifts, entries, likes and ranks are left out. */
    fun message(o: JSONObject): ChatMessage? {
        val cmd = o.optString("cmd")
        return when {
            cmd.startsWith("DANMU_MSG") -> {
                val info = o.optJSONArray("info") ?: return null
                val text = info.optString(1).takeIf { it.isNotBlank() } ?: return null
                val user = (info.opt(2) as? JSONArray)?.optString(1).orEmpty()
                val color = (info.opt(0) as? JSONArray)?.optInt(3)?.takeIf { it != 0 && it != 0xFFFFFF }
                ChatMessage(user, text.trim(), color)
            }
            cmd == "SUPER_CHAT_MESSAGE" -> {
                val d = o.optJSONObject("data") ?: return null
                ChatMessage(
                    d.optJSONObject("user_info")?.optString("uname").orEmpty(), d.optString("message"),
                    kind = ChatMessage.Kind.SUPER_CHAT, price = "¥" + d.optInt("price"),
                )
            }
            else -> null
        }
    }

    private const val MAX_DECODE_DEPTH = 3
    private const val MAX_INFLATE_BYTES = 4 * 1024 * 1024

    private fun inflate(data: ByteArray): ByteArray {
        val inf = Inflater()
        inf.setInput(data)
        val out = ByteArrayOutputStream((data.size * 4).coerceAtMost(64 * 1024))
        val chunk = ByteArray(16 * 1024)
        var total = 0
        try {
            while (!inf.finished()) {
                val n = inf.inflate(chunk)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                total += n
                if (total > MAX_INFLATE_BYTES) throw ChatProtocolException("danmaku payload exceeded $MAX_INFLATE_BYTES bytes")
                out.write(chunk, 0, n)
            }
        } finally { inf.end() }
        return out.toByteArray()
    }
}

/** Twitch chat is IRC over WebSocket; an anonymous "justinfan" login can read any channel. */
object TwitchIrc {
    /** A client ping; the server answers with PONG. */
    const val PING = "PING :tmi.twitch.tv"

    fun login(channel: String) = listOf(
        "CAP REQ :twitch.tv/tags", "PASS SCHMOOPIIE", "NICK justinfan${(10_000..99_999).random()}", "JOIN #${channel.lowercase()}",
    )

    /** A PRIVMSG line as a chat message; null for everything else (PING is answered by the caller). */
    fun parse(line: String): ChatMessage? {
        var rest = line
        val tags = mutableMapOf<String, String>()
        if (rest.startsWith("@")) {
            val sp = rest.indexOf(' ')
            if (sp < 0) return null
            rest.substring(1, sp).split(';').forEach { kv ->
                val i = kv.indexOf('=')
                if (i > 0) tags[kv.substring(0, i)] = kv.substring(i + 1)
            }
            rest = rest.substring(sp + 1)
        }
        // ":nick!nick@nick.tmi.twitch.tv PRIVMSG #channel :text"
        val parts = rest.split(' ', limit = 4)
        if (parts.size < 4 || parts[1] != "PRIVMSG") return null
        var text = parts[3].removePrefix(":")
        // /me actions arrive wrapped in CTCP ACTION.
        if (text.startsWith("\u0001ACTION ")) text = text.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
        val nick = parts[0].removePrefix(":").substringBefore('!')
        val user = tags["display-name"]?.replace("\\s", " ")?.takeIf { it.isNotEmpty() } ?: nick
        val color = tags["color"]?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)
        return ChatMessage(user, text, color)
    }
}

/**
 * Douyu's "STT" chat protocol: each packet is two little-endian lengths, type 689 (client) / 690,
 * then `key@=value/` pairs ending in a NUL. In values, "@S" is "/" and "@A" is "@".
 */
object DouyuStt {
    fun packet(body: String): ByteArray {
        val b = body.toByteArray() + 0
        val n = b.size + 8
        return ByteBuffer.allocate(4 + n).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(n).putInt(n).putShort(689).put(0).put(0).put(b).array()
    }

    fun login(roomId: String) = listOf(packet("type@=loginreq/roomid@=$roomId/"), packet("type@=joingroup/rid@=$roomId/gid@=-9999/"))

    fun heartbeat() = packet("type@=mrkl/")

    /** Douyu's packets are a few KB; a length beyond this is garbage, not a packet to wait for. */
    const val MAX_PACKET = 1 shl 20

    /**
     * Splits [buffer] into packet bodies; returns them and the unfinished bytes left over. A length
     * that can't be right (under 8, or over [MAX_PACKET]) throws [ChatProtocolException]: nothing
     * after it could be read, so the connection is made again.
     */
    fun split(buffer: ByteArray): Pair<List<String>, ByteArray> {
        val bodies = mutableListOf<String>()
        var i = 0
        while (buffer.size - i >= 12) {
            val len = ByteBuffer.wrap(buffer, i, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (len < 8 || len > MAX_PACKET) throw ChatProtocolException("bad Douyu packet length $len")
            if (buffer.size - i < len + 4) break
            bodies += String(buffer, i + 12, len - 8).trimEnd('\u0000')
            i += len + 4
        }
        return bodies to buffer.copyOfRange(i, buffer.size)
    }

    fun fields(body: String): Map<String, String> = body.split('/').mapNotNull { pair ->
        val i = pair.indexOf("@=")
        if (i <= 0) null else pair.substring(0, i) to unescape(pair.substring(i + 2))
    }.toMap()

    private fun unescape(s: String) = s.replace("@S", "/").replace("@A", "@")

    /**
     * Chat only: chatmsg and comm_chatmsg (highlighted chat, a chatmsg packed one level deeper).
     * Gifts (dgb), entries (uenter) and the rest are left out.
     */
    fun message(body: String): ChatMessage? {
        val f = fields(body)
        return when (f["type"]) {
            "chatmsg" -> chat(f)
            "comm_chatmsg" -> f["chatmsg"]?.let { chat(fields(it)) }
            else -> null
        }
    }

    private fun chat(f: Map<String, String>): ChatMessage? {
        val text = f["txt"]?.takeIf { it.isNotBlank() && it != "-" } ?: return null
        return ChatMessage(f["nn"].orEmpty(), text)
    }
}
