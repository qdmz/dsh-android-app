package com.qdmz.dsh.desktop

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit

// 内嵌浏览器的本机路由代理（只绑 127.0.0.1）。Chromium 启动时用 --proxy-server 指向它（回环地址本来就不走代理，
// 所以扩展页、映射到本机的端口都不受影响），它再按当前线路转发公网请求：
// - 「经 DSH 宿主」：转给宿主上的 HTTP 代理（已经经加密通道映射到本机的端口，[upstream]），与安卓版「经 DSH 宿主」线路一致；
// - 「本机直连」：跟随系统代理（Windows 的 Internet 设置 / Linux 的 https_proxy 等环境变量），没有就直接连。
// 这样切换线路不用重启内嵌浏览器（JCEF 的请求上下文代理偏好无法从 Java 侧设置，见 0.4.0 CHANGELOG）。
object DeskWebRouter {
    // 经宿主上网时的上游代理（本机映射端口）；null = 本机直连。
    @Volatile var upstream: InetSocketAddress? = null
    // 测试用：覆盖系统代理探测（"" = 强制无系统代理）。
    @Volatile var systemProxyOverride: String? = null

    private var server: ServerSocket? = null
    val port: Int @Synchronized get() = (server ?: start()).localPort

    private fun start(): ServerSocket {
        val ss = ServerSocket(0, 64, InetAddress.getLoopbackAddress())
        server = ss
        Thread({
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (_: Exception) { break }
                Thread({ handle(s) }, "dsh-web-route").apply { isDaemon = true; start() }
            }
        }, "dsh-web-router").apply { isDaemon = true; start() }
        return ss
    }

    @Synchronized fun stop() { try { server?.close() } catch (_: Exception) {}; server = null }

    private class Head(val raw: ByteArray, val rest: ByteArray) {
        val text = String(raw, Charsets.ISO_8859_1)
        val line = text.substringBefore("\r\n")
        val method = line.substringBefore(' ')
        val target = line.substringAfter(' ').substringBefore(' ')
    }

    private fun readHead(i: InputStream): Head? {
        val buf = java.io.ByteArrayOutputStream()
        val b = ByteArray(8192)
        while (buf.size() < 65536) {
            val n = i.read(b); if (n < 0) return null
            buf.write(b, 0, n)
            val all = buf.toByteArray()
            val end = indexOf(all, "\r\n\r\n".toByteArray())
            if (end >= 0) return Head(all.copyOfRange(0, end + 4), all.copyOfRange(end + 4, all.size))
        }
        return null
    }

    private fun indexOf(a: ByteArray, p: ByteArray): Int {
        outer@ for (i in 0..a.size - p.size) { for (j in p.indices) if (a[i + j] != p[j]) continue@outer; return i }
        return -1
    }

    private fun handle(c: Socket) {
        try {
            c.soTimeout = 60_000
            val ci = c.getInputStream(); val co = c.getOutputStream()
            val h = readHead(ci) ?: return c.close()
            val up = upstream ?: systemProxy(h)
            val connectTo: InetSocketAddress
            val first: ByteArray
            var reply200 = false
            if (up != null) {
                connectTo = up; first = h.raw + h.rest
            } else if (h.method == "CONNECT") {
                val hp = h.target
                val host = hp.substringBeforeLast(':').removePrefix("[").removeSuffix("]")
                val port = hp.substringAfterLast(':').toIntOrNull() ?: 443
                connectTo = InetSocketAddress(host, port); first = h.rest; reply200 = true
            } else {
                val u = try { URI(h.target) } catch (_: Exception) { null }
                if (u == null || u.scheme != "http" || u.host.isNullOrEmpty()) return fail(co, 400, "absolute http URL required")
                connectTo = InetSocketAddress(u.host, if (u.port > 0) u.port else 80)
                val path = (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
                val lines = h.text.removeSuffix("\r\n\r\n").split("\r\n")
                val hdrs = lines.drop(1).filterNot { val k = it.substringBefore(':').trim().lowercase(); k == "proxy-connection" || k == "proxy-authorization" || k == "connection" || k == "keep-alive" }
                val req = (listOf("${h.method} $path ${lines[0].substringAfterLast(' ')}") + hdrs + listOf("Connection: close")).joinToString("\r\n") + "\r\n\r\n"
                first = req.toByteArray(Charsets.ISO_8859_1) + h.rest
            }
            val s = Socket()
            try { s.connect(connectTo, 15_000) } catch (e: Exception) {
                return fail(co, 502, (if (up != null) "proxy ${up.hostString}:${up.port}" else connectTo.hostString) + ": " + (e.message ?: e.javaClass.simpleName))
            }
            if (reply200) { co.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); co.flush() }
            s.getOutputStream().apply { write(first); flush() }
            val t = Thread({ pump(s.getInputStream(), co); try { c.shutdownOutput() } catch (_: Exception) {} }, "dsh-web-route-down").apply { isDaemon = true; start() }
            pump(ci, s.getOutputStream())
            try { s.shutdownOutput() } catch (_: Exception) {}
            t.join(TimeUnit.MINUTES.toMillis(10))
            s.close()
        } catch (_: Exception) {
        } finally { try { c.close() } catch (_: Exception) {} }
    }

    private fun pump(i: InputStream, o: OutputStream) {
        val b = ByteArray(32768)
        try { while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); o.flush() } } catch (_: Exception) {}
    }

    private fun fail(o: OutputStream, code: Int, msg: String) {
        val body = "DSH Desktop: $msg".toByteArray()
        o.write("HTTP/1.1 $code ${if (code == 400) "Bad Request" else "Bad Gateway"}\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
        o.flush()
    }

    // ---------- 系统代理（本机直连线路下沿用它，和不加 --proxy-server 时 Chromium 的行为一致） ----------
    @Volatile private var sysCache: Pair<Long, String?> = 0L to null

    // "host:port" 或 null。Windows 读注册表 Internet Settings（每分钟最多一次），其它系统读 https_proxy / http_proxy / all_proxy。
    fun systemProxySpec(): String? {
        systemProxyOverride?.let { return it.ifEmpty { null } }
        val now = System.currentTimeMillis()
        if (now - sysCache.first < 60_000) return sysCache.second
        val v = try { if (DeskPaths.isWindows) windowsProxy() else envProxy() } catch (_: Exception) { null }
        sysCache = now to v
        return v
    }

    private fun envProxy(): String? {
        val raw = listOf("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY", "all_proxy", "ALL_PROXY").firstNotNullOfOrNull { System.getenv(it)?.takeIf { v -> v.isNotBlank() } } ?: return null
        if (raw.startsWith("socks", true)) return null
        val u = try { URI(if ("://" in raw) raw else "http://$raw") } catch (_: Exception) { return null }
        return if (u.host.isNullOrEmpty()) null else "${u.host}:${if (u.port > 0) u.port else 80}"
    }

    private fun windowsProxy(): String? {
        val p = ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); p.waitFor(5, TimeUnit.SECONDS)
        val enable = Regex("ProxyEnable\\s+REG_DWORD\\s+0x(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (enable == 0) return null
        val server = Regex("ProxyServer\\s+REG_SZ\\s+(\\S+)").find(out)?.groupValues?.get(1) ?: return null
        // 形如 host:port，或 http=host:port;https=host:port
        val pick = if ('=' in server) server.split(';').map { it.substringBefore('=') to it.substringAfter('=') }.let { l -> l.firstOrNull { it.first == "https" } ?: l.firstOrNull { it.first == "http" } }?.second else server
        return pick?.takeIf { ':' in it }
    }

    private fun systemProxy(h: Head): InetSocketAddress? {
        val spec = systemProxySpec() ?: return null
        val host = if (h.method == "CONNECT") h.target.substringBeforeLast(':') else (try { URI(h.target).host } catch (_: Exception) { null } ?: "")
        if (noProxy(host)) return null
        return InetSocketAddress.createUnresolved(spec.substringBeforeLast(':'), spec.substringAfterLast(':').toIntOrNull() ?: 80).let { InetSocketAddress(it.hostString, it.port) }
    }

    private fun noProxy(host: String): Boolean {
        val np = (System.getenv("no_proxy") ?: System.getenv("NO_PROXY") ?: "").split(',').map { it.trim().removePrefix("*").removePrefix(".") }.filter { it.isNotEmpty() }
        return np.any { it == "*" || host == it || host.endsWith(".$it") }
    }
}
