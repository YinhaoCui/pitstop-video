package app.pitstop.video

import app.pitstop.video.core.BiliChatCodec
import app.pitstop.video.core.ChatBackoff
import app.pitstop.video.core.ChatMessage
import app.pitstop.video.core.ChatProtocolException
import app.pitstop.video.core.ChatWatchdog
import app.pitstop.video.core.DouyuStt
import app.pitstop.video.core.TwitchIrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.util.zip.Deflater

class LiveChatTest {
    private fun biliPacket(ver: Int, op: Int, body: ByteArray): ByteArray =
        ByteBuffer.allocate(16 + body.size).putInt(16 + body.size).putShort(16).putShort(ver.toShort()).putInt(op).putInt(0).put(body).array()

    @Test fun biliDecodesPlainAndZlibBatchesAndSkipsOtherCommands() {
        val danmu = """{"cmd":"DANMU_MSG","info":[[0,1,25,16777215],"打卡 ",[123,"七柠ouo"]]}"""
        val sc = """{"cmd":"SUPER_CHAT_MESSAGE","data":{"message":"加油","price":30,"user_info":{"uname":"阿明"}}}"""
        val gift = """{"cmd":"SEND_GIFT","data":{}}"""
        val inner = biliPacket(0, 5, danmu.toByteArray()) + biliPacket(0, 5, gift.toByteArray()) + biliPacket(0, 5, sc.toByteArray())
        val zipped = ByteArray(4096).let { buf ->
            val d = Deflater(); d.setInput(inner); d.finish(); val n = d.deflate(buf); d.end(); buf.copyOf(n)
        }
        val frame = biliPacket(2, 5, zipped) + biliPacket(1, 3, byteArrayOf(0, 0, 0, 9))
        assertEquals(
            listOf(ChatMessage("七柠ouo", "打卡"), ChatMessage("阿明", "加油", kind = ChatMessage.Kind.SUPER_CHAT, price = "¥30")),
            BiliChatCodec.decode(frame),
        )
    }

    @Test fun giftsAndEntriesAreNotChat() {
        for (cmd in listOf("""{"cmd":"SEND_GIFT","data":{"uname":"a","giftName":"辣条","num":1}}""", """{"cmd":"GUARD_BUY","data":{}}""", """{"cmd":"INTERACT_WORD_V2","data":{"pb":"CAE="}}""")) {
            assertNull(BiliChatCodec.message(org.json.JSONObject(cmd)))
        }
        assertNull(DouyuStt.message("type@=dgb/gfid@=24098/nn@=a/gfcnt@=3/"))
        assertNull(DouyuStt.message("type@=uenter/nn@=x/"))
    }

    @Test fun douyuHighlightedChat() {
        val comm = "type@=comm_chatmsg/btype@=pandora/chatmsg@=nn@A=韶华xy@Stype@A=chatmsg@Stxt@A=好@AS看@S/"
        assertEquals(ChatMessage("韶华xy", "好/看"), DouyuStt.message(comm))
    }

    @Test fun blockedWordsIgnoreCaseWidthAndSpaces() {
        val words = app.pitstop.video.core.ChatFilter.prepare(listOf("ABC", " 加 微信 ", "", "abc"))
        assertEquals(listOf("abc", "加微信"), words)
        fun hit(t: String) = app.pitstop.video.core.ChatFilter.blocked(ChatMessage("u", t), words)
        assertEquals(true, hit("xx ａｂｃ yy"))
        assertEquals(true, hit("快来加 微 信"))
        assertEquals(false, hit("ab c d? no: 'ab cd'".replace("ab c", "a-b-c")))
        assertEquals(false, app.pitstop.video.core.ChatFilter.blocked(ChatMessage("u", "abc"), emptyList()))
    }

    @Test fun biliPacketHeader() {
        val p = BiliChatCodec.heartbeat()
        val b = ByteBuffer.wrap(p)
        assertEquals(p.size, b.int)
        assertEquals(16, b.short.toInt())
        assertEquals(1, b.short.toInt())
        assertEquals(2, b.int)
    }

    @Test fun twitchReadsTagsActionsAndIgnoresOtherLines() {
        val line = "@badge-info=;color=#1E90FF;display-name=Jazz\\sOdessey;emotes= :jazz!jazz@jazz.tmi.twitch.tv PRIVMSG #xqc :hello : world"
        assertEquals(ChatMessage("Jazz Odessey", "hello : world", 0x1E90FF), TwitchIrc.parse(line))
        assertEquals("waves", TwitchIrc.parse(":a!a@a.tmi.twitch.tv PRIVMSG #x :\u0001ACTION waves\u0001")?.text)
        assertNull(TwitchIrc.parse(":tmi.twitch.tv 001 justinfan1 :Welcome, GLHF!"))
        assertNull(TwitchIrc.parse("PING :tmi.twitch.tv"))
    }

    @Test fun douyuRoundTripsPacketsAndUnescapes() {
        val chat = DouyuStt.packet("type@=chatmsg/nn@=若若/txt@=a@Sb@Ac/")
        val other = DouyuStt.packet("type@=uenter/nn@=x/")
        val (bodies, rest) = DouyuStt.split(chat + other + other.copyOf(7))
        assertEquals(2, bodies.size)
        assertEquals(7, rest.size)
        assertEquals(ChatMessage("若若", "a/b@c"), DouyuStt.message(bodies[0]))
        assertNull(DouyuStt.message(bodies[1]))
    }

    @Test(timeout = 5_000) fun biliZeroLengthHeaderIsAProtocolErrorNotAnEndlessLoop() {
        val zero = ByteArray(16)
        val bad = listOf(zero, ByteBuffer.allocate(16).putInt(8).putShort(8).putShort(0).putInt(5).putInt(0).array())
        for (frame in bad) {
            try { BiliChatCodec.decode(frame); throw AssertionError("expected a protocol error") } catch (_: ChatProtocolException) {}
        }
        // A packet cut off at the end of the frame is still just left out.
        assertEquals(emptyList<ChatMessage>(), BiliChatCodec.decode(biliPacket(0, 5, "{}".toByteArray()).copyOf(17)))
    }

    @Test fun douyuCorruptLengthIsAProtocolErrorNotAStall() {
        fun header(len: Int) = ByteBuffer.allocate(12).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(len).putInt(len).putShort(690).put(0).put(0).array()
        val good = DouyuStt.packet("type@=chatmsg/nn@=a/txt@=hi/")
        for (len in listOf(0, 4, Int.MAX_VALUE, DouyuStt.MAX_PACKET + 1)) {
            try { DouyuStt.split(good + header(len) + good); throw AssertionError("expected a protocol error for $len") } catch (_: ChatProtocolException) {}
        }
        // A packet still arriving is kept for the next frame.
        val (bodies, rest) = DouyuStt.split(good + good.copyOf(20))
        assertEquals(1, bodies.size)
        assertEquals(20, rest.size)
    }

    @Test fun chatBackoffOnlyStartsOverAfterAConnectionThatWorked() {
        val b = ChatBackoff()
        // Accepted then dropped at once, again and again: keeps growing up to a minute.
        val dropped = (1..8).map { b.next(ChatBackoff.proved(gotMessage = false, openMs = 1_500)) }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), dropped)
        assertEquals(2_000L, b.next(ChatBackoff.proved(gotMessage = true, openMs = 0)))
        assertEquals(4_000L, b.next(false))
        assertEquals(2_000L, b.next(ChatBackoff.proved(gotMessage = false, openMs = ChatBackoff.PROVEN_MS)))
    }

    @Test fun chatWatchdogPingsASilentSocketBeforeDroppingIt() {
        val w = ChatWatchdog(probeAfterMs = 240_000, graceMs = 60_000)
        assertEquals(ChatWatchdog.Action.WAIT, w.action(239_000, probed = false))
        assertEquals(ChatWatchdog.Action.PROBE, w.action(240_000, probed = false))
        assertEquals(ChatWatchdog.Action.WAIT, w.action(270_000, probed = true))
        assertEquals(ChatWatchdog.Action.DROP, w.action(300_000, probed = true))
        // Twitch's own ~5-minute PING comes well before a drop.
        assertEquals(ChatWatchdog.Action.WAIT, w.action(299_000, probed = true))
    }

    @Test fun aConnectionEndingOnAProtocolErrorDidNotProveItself() {
        assertEquals(false, ChatBackoff.proved(gotMessage = true, openMs = 60_000, protocolError = true))
        val b = ChatBackoff()
        val repeats = (1..4).map { b.next(ChatBackoff.proved(gotMessage = true, openMs = 500, protocolError = true)) }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L), repeats)
    }

    @Test fun biliBrokenZlibBatchIsSkippedNotADroppedConnection() {
        val danmu = """{"cmd":"DANMU_MSG","info":[[0,1,25,0],"hi",[1,"a"]]}"""
        // A batch whose inside has a zero-length header, a batch that isn't zlib, then a good packet.
        val zeroInside = ByteArray(64).let { buf ->
            val d = Deflater(); d.setInput(ByteArray(16)); d.finish(); val n = d.deflate(buf); d.end(); buf.copyOf(n)
        }
        val frame = biliPacket(2, 5, zeroInside) + biliPacket(2, 5, byteArrayOf(1, 2, 3, 4)) + biliPacket(0, 5, danmu.toByteArray())
        assertEquals(listOf("hi"), BiliChatCodec.decode(frame).map { it.text })
    }
}
