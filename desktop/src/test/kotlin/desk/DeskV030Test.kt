package desk

import com.jediterm.core.util.TermSize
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
}
