package desk

import com.jediterm.core.util.TermSize
import com.qdmz.dsh.desktop.VncClient
import com.qdmz.dsh.desktop.WsTtyConnector
import com.qdmz.dsh.ui.components.DeskAuthStore
import com.qdmz.dsh.ui.components.WindowsHello
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 0.3.0 新增：保护密码、Windows Hello 输出解析、内置终端 WebSocket 通道。 */
class DeskV030Test {
    companion object {
        @BeforeClass @JvmStatic fun home() {
            System.setProperty("dsh.desktop.home", Files.createTempDirectory("dshdesk-test030").toFile().absolutePath)
        }
    }

    @Test fun protectionPassword() {
        DeskAuthStore.useFile(File(Files.createTempDirectory("a").toFile(), "auth.enc"))
        assertFalse(DeskAuthStore.hasPin)
        DeskAuthStore.setPin("2468")
        assertTrue(DeskAuthStore.hasPin)
        assertFalse(DeskAuthStore.check("1111"))
        assertTrue(DeskAuthStore.check("2468"))
        val t0 = System.currentTimeMillis()
        repeat(5) { assertFalse(DeskAuthStore.check("0000", t0)) }
        assertTrue(DeskAuthStore.lockedMs(t0) > 25_000)
        assertFalse("locked even with the right one", DeskAuthStore.check("2468", t0 + 1000))
        assertTrue(DeskAuthStore.check("2468", t0 + 31_000))
        DeskAuthStore.clearPin()
        assertFalse(DeskAuthStore.hasPin)
    }

    @Test fun helloOutput() {
        assertEquals(WindowsHello.Result.Verified, WindowsHello.parse("noise\r\nRESULT:Verified\r\n").first)
        assertEquals(WindowsHello.Result.Canceled, WindowsHello.parse("RESULT:Canceled").first)
        assertEquals(WindowsHello.Result.Failed, WindowsHello.parse("RESULT:RetriesExhausted").first)
        assertEquals(WindowsHello.Result.Unavailable to "NotConfiguredForUser", WindowsHello.parse("AVAIL:NotConfiguredForUser"))
        assertEquals(WindowsHello.Result.Unavailable, WindowsHello.parse("ERROR:boom").first)
        assertEquals(WindowsHello.Result.Unavailable, WindowsHello.parse("").first)
    }

    @Test fun terminalChannel() {
        val fromClient = LinkedBlockingQueue<String>()
        var server: WebSocket? = null
        val opened = java.util.concurrent.CountDownLatch(1)
        val mws = MockWebServer()
        mws.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { server = webSocket; opened.countDown() }
            override fun onMessage(webSocket: WebSocket, text: String) { fromClient.put("T:$text") }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { fromClient.put("B:" + bytes.utf8()) }
        }))
        mws.start()
        val states = LinkedBlockingQueue<WsTtyConnector.State>()
        val url = mws.url("/term/ws").toString().replace("http://", "ws://") + "?t=tk"
        val c = WsTtyConnector("s1", { url }, { st, _ -> states.put(st) })
        c.resize(TermSize(120, 40))
        c.connect()
        assertTrue(opened.await(5, TimeUnit.SECONDS))
        val req = mws.takeRequest(5, TimeUnit.SECONDS)!!
        assertTrue(req.path!!.contains("t=tk") && req.path!!.contains("s=s1") && req.path!!.contains("rows=40") && req.path!!.contains("cols=120"))
        assertEquals("T:{\"t\":\"r\",\"rows\":40,\"cols\":120}", fromClient.poll(5, TimeUnit.SECONDS))
        // 一个中文字符（3 字节）被拆在两帧里
        val bytes = "你好 ok".toByteArray()
        server!!.send(bytes.copyOfRange(0, 2).toByteString())
        server!!.send(bytes.copyOfRange(2, bytes.size).toByteString())
        val buf = CharArray(64); val sb = StringBuilder()
        while (sb.length < 5) { val n = c.read(buf, 0, buf.size); if (n < 0) break; sb.append(buf, 0, n) }
        assertEquals("你好 ok", sb.toString())
        c.write("ls\r")
        assertEquals("B:ls\r", fromClient.poll(5, TimeUnit.SECONDS))
        c.resize(TermSize(80, 24))
        assertEquals("T:{\"t\":\"r\",\"rows\":24,\"cols\":80}", fromClient.poll(5, TimeUnit.SECONDS))
        server!!.send("{\"t\":\"exit\",\"code\":0}")
        val rest = StringBuilder()
        while (true) { val n = c.read(buf, 0, buf.size); if (n < 0) break; rest.append(buf, 0, n) }
        assertTrue(rest.contains("exited"))
        assertFalse(c.isConnected)
        mws.shutdown()
    }

    /** 假 RFB 服务器（经 WebSocket）：握手 → Raw + ZRLE（单色、2 色调色板、普通 RLE，跨消息共用一条 zlib 流）→ 校验像素与鼠标消息。 */
    @Test fun vncDecoder() {
        val got = java.io.ByteArrayOutputStream()
        val deflater = java.util.zip.Deflater()
        fun z(b: ByteArray): ByteArray { deflater.setInput(b); val out = ByteArray(4096); val n = deflater.deflate(out, 0, out.size, java.util.zip.Deflater.SYNC_FLUSH); return out.copyOf(n) }
        fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
        fun u32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
        fun cp(rgb: Int) = byteArrayOf(rgb.toByte(), (rgb shr 8).toByte(), (rgb shr 16).toByte())
        fun rect(x: Int, y: Int, w: Int, h: Int, enc: Int) = u16(x) + u16(y) + u16(w) + u16(h) + u32(enc)
        val pointerMsg = LinkedBlockingQueue<ByteArray>()
        val serverClosed = java.util.concurrent.CountDownLatch(1)
        var stage = 0
        val mws = MockWebServer()
        mws.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("RFB 003.008\n".toByteArray().toByteString()) }
            // 服务端回关闭帧：否则 MockWebServer.shutdown() 只等 5 秒，会和客户端的断开时机赛跑（CI 上偶发 IOException）
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { serverClosed.countDown() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { serverClosed.countDown() }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                synchronized(got) {
                    got.write(bytes.toByteArray())
                    val n = got.size()
                    if (stage == 0 && n >= 12) { stage = 1; webSocket.send(byteArrayOf(1, 1).toByteString()) }
                    else if (stage == 1 && n >= 13) { stage = 2; webSocket.send(u32(0).toByteString()) }
                    else if (stage == 2 && n >= 14) {
                        stage = 3
                        webSocket.send((u16(8) + u16(4) + ByteArray(16) + u32(4) + "fake".toByteArray()).toByteString())
                    } else if (stage == 3 && n >= 14 + 20 + 20 + 10) {
                        stage = 4
                        val raw = byteArrayOf(0, 0, 0xff.toByte(), 0, 0, 0xff.toByte(), 0, 0) // 红、绿（B G R X）
                        val solid = z(byteArrayOf(1) + cp(0x0000ff))
                        val rle = z(byteArrayOf(128.toByte()) + cp(0x123456) + byteArrayOf(3))
                        webSocket.send((byteArrayOf(0, 0) + u16(3) + rect(0, 0, 2, 1, 0) + raw + rect(0, 1, 8, 1, 16) + u32(solid.size) + solid +
                            rect(4, 0, 4, 1, 16) + u32(rle.size) + rle).toByteString())
                    } else if (stage == 4 && n >= 64 + 10) {
                        stage = 5
                        val pal = z(byteArrayOf(2) + cp(0xffffff) + cp(0x000000) + byteArrayOf(0xaa.toByte(), 0x55))
                        webSocket.send((byteArrayOf(0, 0) + u16(1) + rect(0, 2, 8, 2, 16) + u32(pal.size) + pal).toByteString())
                    } else if (stage == 5 && bytes.size == 6 && bytes[0].toInt() == 5) pointerMsg.put(bytes.toByteArray())
                }
            }
        }))
        mws.start()
        val frames = java.util.concurrent.atomic.AtomicInteger()
        val states = LinkedBlockingQueue<VncClient.State>()
        val c = VncClient(mws.url("/websockify").toString().replace("http://", "ws://"), null, { st, _ -> states.put(st) }, { frames.incrementAndGet() })
        c.start()
        val deadline = System.currentTimeMillis() + 8000
        while (frames.get() < 2 && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals(2, frames.get())
        assertEquals("fake", c.desktopName)
        val img = c.image
        assertEquals(8, img.width); assertEquals(4, img.height)
        assertEquals(0xff0000, img.getRGB(0, 0) and 0xffffff)
        assertEquals(0x00ff00, img.getRGB(1, 0) and 0xffffff)
        for (x in 4 until 8) assertEquals(0x123456, img.getRGB(x, 0) and 0xffffff)
        for (x in 0 until 8) assertEquals(0x0000ff, img.getRGB(x, 1) and 0xffffff)
        assertEquals(0x000000, img.getRGB(0, 2) and 0xffffff) // 0xaa = 1010… → 黑白黑白
        assertEquals(0xffffff, img.getRGB(1, 2) and 0xffffff)
        assertEquals(0xffffff, img.getRGB(0, 3) and 0xffffff) // 0x55 = 0101… → 白黑白黑
        assertEquals(0x000000, img.getRGB(1, 3) and 0xffffff)
        c.pointer(3, 2, 1)
        val pm = pointerMsg.poll(5, TimeUnit.SECONDS)!!
        assertEquals(listOf(5, 1, 0, 3, 0, 2), pm.map { it.toInt() and 0xff })
        c.close()
        assertTrue("server saw the close handshake", serverClosed.await(5, TimeUnit.SECONDS))
        mws.shutdown()
    }

    /** 对端不回关闭帧（某些代理 / websockify 版本）时，close() 也要在宽限期内断开 TCP，而不是等 OkHttp 的 60 秒。 */
    @Test fun vncCloseWithoutPeerReply() {
        val gotClose = java.util.concurrent.CountDownLatch(1)
        var serverWs: WebSocket? = null
        val mws = MockWebServer()
        mws.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { serverWs = webSocket; webSocket.send("RFB 003.008\n".toByteArray().toByteString()) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { gotClose.countDown() } // 故意不回关闭帧
        }))
        mws.start()
        val c = VncClient(mws.url("/websockify").toString().replace("http://", "ws://"), null, { _, _ -> }, {})
        c.start()
        mws.takeRequest(5, TimeUnit.SECONDS)!!
        val t0 = System.currentTimeMillis()
        while (serverWs == null && System.currentTimeMillis() - t0 < 5000) Thread.sleep(20)
        c.close()
        assertTrue(gotClose.await(5, TimeUnit.SECONDS))
        assertFalse("not before the grace period", c.awaitDisconnected(VncClient.CLOSE_GRACE_MS / 3))
        assertTrue("client dropped TCP within the grace period", c.awaitDisconnected(VncClient.CLOSE_GRACE_MS + 3000))
        serverWs!!.close(1000, null) // 客户端已断开；让 MockWebServer 自己那半边也结束，shutdown() 才不会等满 5 秒
        mws.shutdown()
    }
}
