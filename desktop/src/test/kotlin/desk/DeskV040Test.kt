package desk

import com.qdmz.dsh.desktop.DeskCef
import com.qdmz.dsh.desktop.DeskWeb
import com.qdmz.dsh.desktop.DeskWebRouter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// 0.4.0：内嵌浏览器的路由代理、组件固定校验值、扩展页受限源。全部本机回环，不联网、不依赖时序。
class DeskV040Test {
    private val servers = mutableListOf<ServerSocket>()

    @Before fun setUp() { DeskWebRouter.systemProxyOverride = ""; DeskWebRouter.upstream = null }
    @After fun tearDown() { servers.forEach { it.close() }; DeskWebRouter.upstream = null; DeskWebRouter.systemProxyOverride = null }

    // 起一个本机 TCP 服务：把收到的请求头放进队列，回 [reply]；reply 为 null 时回显。
    private fun server(reply: String?): Pair<Int, LinkedBlockingQueue<String>> {
        val q = LinkedBlockingQueue<String>()
        val ss = ServerSocket(0, 10, InetAddress.getLoopbackAddress()); servers += ss
        Thread {
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (_: Exception) { break }
                Thread {
                    s.use {
                        val i = it.getInputStream(); val o = it.getOutputStream()
                        if (reply == null) { val b = ByteArray(1024); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); o.flush() } }
                        else {
                            val sb = StringBuilder()
                            while (!sb.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) break; sb.append(c.toChar()) }
                            q.put(sb.toString()); o.write(reply.toByteArray()); o.flush()
                        }
                    }
                }.start()
            }
        }.apply { isDaemon = true; start() }
        return ss.localPort to q
    }

    private fun viaRouter(req: String, then: ByteArray? = null): String {
        Socket("127.0.0.1", DeskWebRouter.port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write(req.toByteArray()); s.getOutputStream().flush()
            if (then != null) {
                val head = StringBuilder(); val i = s.getInputStream()
                while (!head.endsWith("\r\n\r\n")) head.append(i.read().toChar())
                s.getOutputStream().write(then); s.getOutputStream().flush()
                val b = ByteArray(then.size); var n = 0
                while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }
                return head.toString() + String(b, 0, n)
            }
            return s.getInputStream().readBytes().decodeToString()
        }
    }

    @Test fun directHttpIsRewrittenToOriginForm() {
        val (port, q) = server("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi")
        val r = viaRouter("GET http://127.0.0.1:$port/a/b?x=1 HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nProxy-Connection: keep-alive\r\nProxy-Authorization: Basic eA==\r\nUser-Agent: t\r\n\r\n")
        assertTrue(r, r.startsWith("HTTP/1.1 200") && r.endsWith("hi"))
        val h = q.poll(5, TimeUnit.SECONDS)!!
        assertTrue(h, h.startsWith("GET /a/b?x=1 HTTP/1.1\r\n"))
        assertFalse(h, h.contains("Proxy-", ignoreCase = true))
        assertTrue(h, h.contains("Connection: close") && h.contains("User-Agent: t"))
    }

    @Test fun directConnectTunnels() {
        val (port, _) = server(null)
        val r = viaRouter("CONNECT 127.0.0.1:$port HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n", "ping-через-туннель".toByteArray())
        assertTrue(r, r.startsWith("HTTP/1.1 200 Connection Established\r\n\r\n"))
        assertTrue(r, r.endsWith("ping-через-туннель"))
    }

    @Test fun upstreamGetsTheRequestVerbatim() {
        val (port, q) = server("HTTP/1.1 200 OK\r\nContent-Length: 3\r\nConnection: close\r\n\r\nvia")
        DeskWebRouter.upstream = InetSocketAddress("127.0.0.1", port)
        val req = "GET http://dsh-via-host.example/x HTTP/1.1\r\nHost: dsh-via-host.example\r\nProxy-Connection: keep-alive\r\n\r\n"
        val r = viaRouter(req)
        assertTrue(r, r.endsWith("via"))
        assertEquals(req, q.poll(5, TimeUnit.SECONDS))
    }

    @Test fun unreachableGives502() {
        val dead = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).let { val p = it.localPort; it.close(); p }
        DeskWebRouter.upstream = InetSocketAddress("127.0.0.1", dead)
        val r = viaRouter("GET http://example.org/ HTTP/1.1\r\nHost: example.org\r\n\r\n")
        assertTrue(r, r.startsWith("HTTP/1.1 502") && r.contains("proxy 127.0.0.1:$dead"))
        DeskWebRouter.upstream = null
        assertTrue(viaRouter("GET /relative HTTP/1.1\r\nHost: x\r\n\r\n").startsWith("HTTP/1.1 400"))
    }

    @Test fun systemProxyIsFollowedWhenDirect() {
        val (port, q) = server("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n")
        DeskWebRouter.systemProxyOverride = "127.0.0.1:$port"
        val req = "GET http://dsh-sys-proxy.example/ HTTP/1.1\r\nHost: dsh-sys-proxy.example\r\n\r\n"
        assertTrue(viaRouter(req).startsWith("HTTP/1.1 204"))
        assertEquals(req, q.poll(5, TimeUnit.SECONDS))
    }

    @Test fun cefPinsAndMirrors() {
        assertEquals(setOf("linux-amd64", "linux-arm64", "windows-amd64"), DeskCef.PINS.keys)
        DeskCef.PINS.values.forEach { (size, sha) -> assertTrue(size > 100_000_000); assertTrue(sha.matches(Regex("[0-9a-f]{64}"))) }
        val m = DeskCef.mirrors("windows-amd64")
        assertEquals(5, m.size)
        assertTrue(m[0].second.startsWith("https://maven.aliyun.com/repository/public/me/friwi/jcef-natives-windows-amd64/"))
        assertTrue(m.all { it.second.contains("jcef-d3de827%2Bcef-146.0.10%2Bg8219561%2Bchromium-146.0.7680.179") })
        assertTrue(m.last().second.startsWith("https://github.com/jcefmaven/jcefmaven/releases/download/146.0.10/"))
        assertTrue(DeskCef.TAG.contains(DeskCef.JCEF_MAVEN))
    }

    @Test fun extensionOriginIsRestricted() {
        val w = DeskWeb("http://127.0.0.1:4321/index.html", "http://127.0.0.1:4321")
        assertTrue(w.allowed("http://127.0.0.1:4321/index.html"))
        assertTrue(w.allowed("http://127.0.0.1:4321/sub/page.html?q=1"))
        assertTrue(w.allowed("about:blank"))
        assertFalse(w.allowed("http://127.0.0.1:43210/index.html"))
        assertFalse(w.allowed("http://localhost:4321/index.html"))
        assertFalse(w.allowed("https://example.org/"))
        assertTrue(DeskWeb("https://example.org/").allowed("https://anything.example/"))
    }
}
