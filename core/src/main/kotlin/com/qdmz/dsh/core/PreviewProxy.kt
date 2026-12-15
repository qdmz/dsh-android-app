package com.qdmz.dsh.core

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 内置浏览器的本机回环代理（契约 /api/mobile/v1/preview）。
 *
 * 宿主那侧是**字节管道**：一条 WebSocket = 一条到目标端口的 TCP 连接，帧里是原始字节，宿主不解析内容。
 * 所以 App 这边在 127.0.0.1 上开一个监听口，WebView 每建一条 TCP 连接，就对应开一条 /preview 升级连接，
 * 两头原样对拷。WebView 里的地址是 `http://localhost:<本机端口>`，尽量与目标端口同号，
 * dev server 生成的绝对地址（含 HMR 的 ws://）就能自然闭环。
 *
 * mode=webapp 时目标必须是宿主自己的 web 端口（宿主还会把 Host 头固定成 localhost）。
 */
class PreviewProxy(
    private val client: ApiClient,
    val targetPort: Int,
    val targetHost: String = "localhost",
    val scheme: String = "http",
    val webapp: Boolean = false,
    preferredLocalPort: Int = targetPort,
    private val onError: (String) -> Unit = {},
) : Closeable {
    private val server: ServerSocket = bind(preferredLocalPort)
    val localPort: Int get() = server.localPort
    private val closed = AtomicBoolean(false)
    private val pipes = ConcurrentHashMap.newKeySet<Closeable>()
    @Volatile var lastError: String? = null
        private set

    init {
        Thread({ acceptLoop() }, "dsh-preview-accept").apply { isDaemon = true }.start()
    }

    private fun bind(preferred: Int): ServerSocket {
        val lo = InetAddress.getByName("127.0.0.1")
        if (preferred in 1024..65535) {
            try {
                return ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(lo, preferred), 64) }
            } catch (_: Exception) { /* 被占就退回随机端口 */ }
        }
        return ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(lo, 0), 64) }
    }

    private fun query(): List<Pair<String, String>> = buildList {
        add("port" to targetPort.toString())
        add("host" to targetHost)
        add("scheme" to scheme)
        if (webapp) add("mode" to "webapp")
    }

    private fun acceptLoop() {
        while (!closed.get()) {
            val sock = try { server.accept() } catch (_: Exception) { break }
            Thread({ pipe(sock) }, "dsh-preview-pipe").apply { isDaemon = true }.start()
        }
    }

    /** 一条 TCP ⇄ 一条 WS。上游没握上之前浏览器已发出的字节先攒在队列里。 */
    private fun pipe(sock: Socket) {
        sock.tcpNoDelay = true
        val out: OutputStream = sock.getOutputStream()
        val input: InputStream = sock.getInputStream()
        val opened = CountDownLatch(1)
        val failed = AtomicBoolean(false)
        val done = AtomicBoolean(false)
        val writeQueue = LinkedBlockingQueue<ByteArray>()
        var wsRef: WebSocket? = null
        val handle = object : Closeable {
            override fun close() {
                if (!done.compareAndSet(false, true)) return
                try { wsRef?.close(1000, null) } catch (_: Exception) {}
                try { sock.close() } catch (_: Exception) {}
                writeQueue.offer(ByteArray(0))
            }
        }
        pipes += handle
        // WS → 浏览器：单独线程顺序写，避免 OkHttp 回调线程被慢客户端卡住
        val writer = Thread({
            try {
                while (!done.get()) {
                    val chunk = writeQueue.take()
                    if (chunk.isEmpty()) break
                    out.write(chunk); out.flush()
                }
            } catch (_: Exception) {}
            handle.close()
        }, "dsh-preview-write").apply { isDaemon = true }
        writer.start()
        val ws = client.openWebSocket("$API_PREFIX/preview", query(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { opened.countDown() }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { writeQueue.offer(bytes.toByteArray()) }
            override fun onMessage(webSocket: WebSocket, text: String) { writeQueue.offer(text.toByteArray()) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); handle.close() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { handle.close() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = response?.let { r -> "HTTP ${r.code} " + (try { r.body?.string()?.take(200) } catch (_: Exception) { null } ?: r.message) }
                    ?: (t.message ?: t.javaClass.simpleName)
                lastError = "预览管道失败：$msg"
                onError(lastError!!)
                failed.set(true); opened.countDown(); handle.close()
            }
        })
        if (ws == null) { lastError = "没有可用的连接地址"; handle.close(); pipes -= handle; return }
        wsRef = ws
        try {
            opened.await(20, TimeUnit.SECONDS)
            if (failed.get()) { pipes -= handle; return }
            val buf = ByteArray(64 * 1024)
            while (!done.get()) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0 && !ws.send(buf.toByteString(0, n))) break
                // OkHttp 发送队列上限 16MiB；超过 4MiB 就稍等，给上游背压
                while (ws.queueSize() > 4L * 1024 * 1024 && !done.get()) Thread.sleep(10)
            }
        } catch (_: Exception) {
        } finally {
            handle.close()
            pipes -= handle
        }
    }

    /** WebView 该打开的地址。 */
    fun url(path: String = "/"): String = "http://localhost:$localPort" + (if (path.startsWith("/")) path else "/$path")

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try { server.close() } catch (_: Exception) {}
        pipes.toList().forEach { try { it.close() } catch (_: Exception) {} }
        pipes.clear()
    }
}
