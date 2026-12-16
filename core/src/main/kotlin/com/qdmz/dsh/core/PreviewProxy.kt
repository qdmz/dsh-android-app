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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 内置浏览器的本机回环代理（契约 /api/mobile/v1/preview）。
 *
 * 宿主那侧是**字节管道**：一条 WebSocket = 一条到目标端口的 TCP 连接，帧里是原始字节，宿主不解析内容。
 * 所以 App 这边在 127.0.0.1（以及尽量在 ::1）上开一个监听口，WebView 每建一条 TCP 连接，就对应开一条
 * /preview 升级连接，两头原样对拷。WebView 里的地址是 `http://localhost:<本机端口>`，尽量与目标端口同号，
 * dev server 生成的绝对地址（含 HMR 的 ws://）就能自然闭环。
 *
 * mode=webapp 时目标必须是宿主自己的 web 端口；宿主把 Host 头固定成 `localhost:<web 端口>`，而宿主网页版
 * 会拿浏览器的 Origin 去比它（不等就 403，主脚本/样式全挂 → 白屏），所以本机端口**必须**与 web 端口同号，
 * 绑不上就直接报错，不悄悄换随机端口（v1.0.4）。
 *
 * v1.0.4 修复白屏：宿主发完响应紧接着关 WS（HTTP/1.0 / Connection: close / 宿主失败页都是这样）时，
 * 旧实现收到关闭就立刻关 TCP，写队列里还没写给浏览器的字节被丢掉 → ERR_CONTENT_LENGTH_MISMATCH /
 * ERR_EMPTY_RESPONSE → 整页空白。现在关闭是「排空写队列 → 半关(FIN) → 等浏览器收尾」；管道没建起来时
 * 由 App 自己写一张 502 诊断页给浏览器，而不是空连接。
 */
class PreviewProxy(
    private val client: ApiClient,
    val targetPort: Int,
    val targetHost: String = "localhost",
    val scheme: String = "http",
    val webapp: Boolean = false,
    preferredLocalPort: Int = targetPort,
    /** 测试缝：默认 127.0.0.1（另尽量绑 ::1 同号）。 */
    bindHost: String = "127.0.0.1",
    /** 本机端口必须等于 preferredLocalPort（webapp 默认必须）。 */
    strictLocalPort: Boolean = webapp,
    private val onError: (String) -> Unit = {},
) : Closeable {
    private val servers: List<ServerSocket> = bindAll(bindHost, preferredLocalPort, strictLocalPort)
    val localPort: Int get() = servers.first().localPort
    private val closed = AtomicBoolean(false)
    private val pipes = ConcurrentHashMap.newKeySet<Closeable>()

    @Volatile var lastError: String? = null
        private set
    /** 最近一次管道握手失败时宿主/中转回的 HTTP 码（0 = 网络层失败，没有响应）。 */
    @Volatile var lastHttpStatus: Int = 0
        private set
    /** 最近一次失败时宿主回的错误码 / 标题。 */
    @Volatile var lastHostCode: String = ""
        private set
    private val opened = AtomicInteger(0)
    private val failedCount = AtomicInteger(0)
    private val bytesUp = AtomicLong(0)
    private val bytesDown = AtomicLong(0)

    init {
        servers.forEach { s -> Thread({ acceptLoop(s) }, "dsh-preview-accept").apply { isDaemon = true }.start() }
    }

    private fun bindAll(bindHost: String, preferred: Int, strict: Boolean): List<ServerSocket> {
        val lo = InetAddress.getByName(bindHost)
        fun tryBind(addr: InetAddress, port: Int): ServerSocket? = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(addr, port), 64) }
        } catch (_: Exception) { null }
        var main: ServerSocket? = null
        if (preferred in 1..65535) {
            // 刚关掉的上一条代理可能还没完全释放：短暂重试几次
            for (i in 0 until (if (strict) 10 else 2)) {
                main = tryBind(lo, preferred)
                if (main != null) break
                Thread.sleep(100)
            }
        }
        if (main == null) {
            if (strict) throw ApiError(0, "preview-local-port-busy",
                Tr.t("手机本机端口 $preferred 被占用，无法打开网页版（网页版要求本机端口与电脑 web 端口一致）。请关闭占用该端口的应用或重启 App 后重试。", "Local port $preferred on the phone is busy, so the web UI can't open (it requires the phone's local port to match the computer's web port). Close the app using that port or restart DSH Mobile and retry."))
            main = tryBind(lo, 0) ?: throw ApiError(0, "preview-bind-failed", Tr.t("无法在手机本机开预览端口", "Can't open a preview port on the phone"))
        }
        val out = mutableListOf(main)
        // Chromium 解析 localhost 可能先试 ::1；同号也挂上，省得多一次失败回退
        if (bindHost == "127.0.0.1") try {
            tryBind(InetAddress.getByName("::1"), main.localPort)?.let { out += it }
        } catch (_: Exception) {}
        return out
    }

    private fun query(): List<Pair<String, String>> = buildList {
        add("port" to targetPort.toString())
        add("host" to targetHost)
        add("scheme" to scheme)
        if (webapp) add("mode" to "webapp")
    }

    /** 契约端点（诊断用）。 */
    val endpoint: String get() = "$API_PREFIX/preview?" + query().joinToString("&") { "${it.first}=${it.second}" }

    private fun acceptLoop(server: ServerSocket) {
        while (!closed.get()) {
            val sock = try { server.accept() } catch (_: Exception) { break }
            Thread({ pipe(sock) }, "dsh-preview-pipe").apply { isDaemon = true }.start()
        }
    }

    private fun route(): String = client.activeCandidate()?.let { "${it.kind} ${it.url}" } ?: Tr.t("（无连接地址）", "(no connection address)")

    /** 一条 TCP ⇄ 一条 WS。上游没握上之前浏览器已发出的字节，由 OkHttp 的发送队列排着，握上后按序发出。 */
    private fun pipe(sock: Socket) {
        try { sock.tcpNoDelay = true } catch (_: Exception) {}
        val out: OutputStream = sock.getOutputStream()
        val input: InputStream = sock.getInputStream()
        val openLatch = CountDownLatch(1)
        val wsOpen = AtomicBoolean(false)
        val failed = AtomicBoolean(false)
        val done = AtomicBoolean(false)
        val writeQueue = LinkedBlockingQueue<ByteArray>()
        val eof = ByteArray(0)
        var wsRef: WebSocket? = null
        val handle = object : Closeable {
            override fun close() {
                if (!done.compareAndSet(false, true)) return
                try { wsRef?.close(1000, null) } catch (_: Exception) {}
                try { sock.close() } catch (_: Exception) {}
                writeQueue.offer(eof)
            }
        }
        pipes += handle
        /** 体面收尾：写完 → 半关 → 给浏览器一点时间读完，再关。直接 close() 可能发 RST 把未读响应冲掉。 */
        fun gracefulClose() {
            try { out.flush() } catch (_: Exception) {}
            try { sock.shutdownOutput() } catch (_: Exception) {}
            try { sock.soTimeout = 3000; val sink = ByteArray(4096); while (input.read(sink) >= 0) { /* 丢弃 */ } } catch (_: Exception) {}
            handle.close()
        }
        // WS → 浏览器：单独线程顺序写，避免 OkHttp 回调线程被慢客户端卡住；收到 eof 标记 = 上游写完
        val writer = Thread({
            var graceful = false
            try {
                while (true) {
                    val chunk = writeQueue.take()
                    if (chunk === eof) { graceful = !done.get(); break }
                    out.write(chunk); out.flush()
                    bytesDown.addAndGet(chunk.size.toLong())
                }
            } catch (_: Exception) {}
            if (graceful) gracefulClose() else handle.close()
        }, "dsh-preview-write").apply { isDaemon = true }
        writer.start()
        val ws = client.openWebSocket("$API_PREFIX/preview", query(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { wsOpen.set(true); opened.incrementAndGet(); openLatch.countDown() }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { writeQueue.offer(bytes.toByteArray()) }
            override fun onMessage(webSocket: WebSocket, text: String) { writeQueue.offer(text.toByteArray()) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // 宿主说写完了：不立刻关 TCP，先把队列里的字节写给浏览器
                try { webSocket.close(1000, null) } catch (_: Exception) {}
                writeQueue.offer(eof)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { writeQueue.offer(eof) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (wsOpen.get()) {
                    // 已经在搬运中：上游断了，已收到的字节照样写完
                    writeQueue.offer(eof)
                    return
                }
                val status = response?.code ?: 0
                val body = try { response?.body?.string()?.take(4000) } catch (_: Exception) { null } ?: ""
                val hostCode = hostCodeOf(body)
                lastHttpStatus = status; lastHostCode = hostCode
                val msg = if (response != null) "HTTP $status" + (if (hostCode.isNotBlank()) " · $hostCode" else "") +
                        (response.message.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                    else (t.message ?: t.javaClass.simpleName)
                lastError = Tr.t("预览管道失败：$msg", "Preview pipe failed: $msg")
                failedCount.incrementAndGet()
                onError(Tr.t("$lastError（$endpoint）", "$lastError ($endpoint)"))
                failed.set(true)
                writeQueue.offer(errorResponse(status, hostCode, msg))
                writeQueue.offer(eof)
                openLatch.countDown()
            }
        })
        if (ws == null) {
            lastError = Tr.t("没有可用的连接地址", "No connection address available"); lastHttpStatus = 0; lastHostCode = "no-route"
            failedCount.incrementAndGet()
            writeQueue.offer(errorResponse(0, "no-route", Tr.t("没有可用的连接地址（未配对或连接候选为空）", "No connection address available (not paired, or no connection candidates)")))
            writeQueue.offer(eof)
            writer.join(5000); pipes -= handle; return
        }
        wsRef = ws
        try {
            if (!openLatch.await(HANDSHAKE_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                lastError = Tr.t("预览管道握手超时（${HANDSHAKE_TIMEOUT_SEC} 秒）", "Preview pipe handshake timed out (${HANDSHAKE_TIMEOUT_SEC} s)"); lastHttpStatus = 0; lastHostCode = "timeout"
                failedCount.incrementAndGet()
                onError(Tr.t("$lastError（$endpoint）", "$lastError ($endpoint)"))
                ws.cancel()
                writeQueue.offer(errorResponse(0, "timeout", Tr.t("连接宿主的预览管道 ${HANDSHAKE_TIMEOUT_SEC} 秒没有握手成功：中转线路可能不支持 WebSocket 升级", "The preview pipe to the host didn't complete its handshake within ${HANDSHAKE_TIMEOUT_SEC} seconds: the relay route may not support WebSocket upgrades")))
                writeQueue.offer(eof)
                writer.join(5000); return
            }
            if (failed.get()) { writer.join(5000); return }
            val buf = ByteArray(64 * 1024)
            while (!done.get()) {
                val n = input.read(buf)
                if (n < 0) break // 浏览器关了连接
                if (n > 0) {
                    if (!ws.send(buf.toByteString(0, n))) break
                    bytesUp.addAndGet(n.toLong())
                }
                // OkHttp 发送队列上限 16MiB；超过 4MiB 就稍等，给上游背压
                while (ws.queueSize() > 4L * 1024 * 1024 && !done.get()) Thread.sleep(10)
            }
            // 浏览器读端结束（浏览器只会整条关）：通知宿主收尾，给写线程一点时间
            if (!done.get()) { try { ws.close(1000, null) } catch (_: Exception) {}; writer.join(3000) }
        } catch (_: Exception) {
        } finally {
            handle.close()
            pipes -= handle
        }
    }

    /** 宿主拒绝升级时回的是一张 HTML（<h1>原因</h1>）或 JSON（code）。取出最能说明问题的一行。 */
    private fun hostCodeOf(body: String): String {
        if (body.isBlank()) return ""
        Regex("\"code\"\\s*:\\s*\"([^\"]{1,80})\"").find(body)?.let { return it.groupValues[1] }
        Regex("<h1>([^<]{1,120})</h1>").find(body)?.let { return it.groupValues[1].trim() }
        Regex("\"(?:error|message)\"\\s*:\\s*\"([^\"]{1,120})\"").find(body)?.let { return it.groupValues[1] }
        return body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(120)
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** 管道建不起来时 App 自己写给浏览器的 502 诊断页（标题里带 `DSH-PREVIEW-ERROR`，界面据此识别）。 */
    private fun errorResponse(status: Int, hostCode: String, detail: String): ByteArray {
        val hint = when {
            status == 401 -> Tr.t("宿主认为这台手机的凭据无效：请在「设备」里重新配对。", "The host considers this phone's credential invalid: pair again under Devices.")
            status == 403 -> Tr.t("宿主拒绝了预览：可能这台设备没有「查看/管理」权限，或这个端口属于 DSH 自身（打开网页版请用「DSH 网页版」入口）。", "The host refused the preview: this device may lack the View/Manage permission, or the port belongs to DSH itself (use the \"DSH web UI\" entry for the web UI).")
            status == 404 -> Tr.t("宿主或中转不认识 /preview：电脑上的 dsh-mobile-plugin 太旧，或中转不转发 WebSocket 升级。请把插件升级到最新版。", "The host or relay doesn't know /preview: dsh-mobile-plugin on the computer is too old, or the relay doesn't forward WebSocket upgrades. Upgrade the plugin to the latest version.")
            status == 400 -> Tr.t("参数不被接受（端口/主机/协议）。", "Parameters not accepted (port/host/scheme).")
            status == 503 -> Tr.t("宿主预览服务不可用或连接数已满，稍后刷新。", "Host preview service unavailable or connection limit reached; refresh later.")
            status in 500..599 -> Tr.t("中转或宿主内部错误，稍后刷新；持续出现请看电脑端日志。", "Relay or host internal error; refresh later. If it persists, check the logs on the computer.")
            hostCode == "timeout" -> Tr.t("当前线路可能不支持 WebSocket，或电脑离线。", "The current route may not support WebSocket, or the computer is offline.")
            hostCode == "no-route" -> Tr.t("请先在 App 里连上电脑。", "Connect to a computer in the app first.")
            else -> Tr.t("网络层失败（没有 HTTP 响应）：检查手机网络与电脑是否在线。", "Network-level failure (no HTTP response): check the phone's network and whether the computer is online.")
        }
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val html = Tr.t("""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>DSH-PREVIEW-ERROR 预览没打开</title>
<style>body{margin:0;padding:24px 18px;font:15px/1.65 sans-serif;background:#14161a;color:#e6e8ec}h1{font-size:18px;margin:0 0 12px}p{color:#b8bec8;margin:0 0 10px}code,pre{font-family:monospace;color:#f0b849;white-space:pre-wrap;word-break:break-all}pre{background:#1d2026;padding:12px;border-radius:8px;font-size:12.5px}</style></head><body>
<h1>预览没打开</h1><p>${esc(hint)}</p>
<pre>HTTP: ${if (status > 0) status else "—（无响应）"}
宿主错误: ${esc(hostCode.ifBlank { "—" })}
详情: ${esc(detail)}
端点: ${esc(endpoint)}
线路: ${esc(route())}
目标: ${esc("$scheme://$targetHost:$targetPort")}${if (webapp) "（网页版）" else ""}
时间: $time</pre>
<p>可在 App 顶部错误卡片里「复制诊断」。</p></body></html>""", """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>DSH-PREVIEW-ERROR Preview failed</title>
<style>body{margin:0;padding:24px 18px;font:15px/1.65 sans-serif;background:#14161a;color:#e6e8ec}h1{font-size:18px;margin:0 0 12px}p{color:#b8bec8;margin:0 0 10px}code,pre{font-family:monospace;color:#f0b849;white-space:pre-wrap;word-break:break-all}pre{background:#1d2026;padding:12px;border-radius:8px;font-size:12.5px}</style></head><body>
<h1>Preview failed</h1><p>${esc(hint)}</p>
<pre>HTTP: ${if (status > 0) status else "— (no response)"}
Host error: ${esc(hostCode.ifBlank { "—" })}
Detail: ${esc(detail)}
Endpoint: ${esc(endpoint)}
Route: ${esc(route())}
Target: ${esc("$scheme://$targetHost:$targetPort")}${if (webapp) " (web UI)" else ""}
Time: $time</pre>
<p>Use "Copy diagnostics" on the error card at the top of the app.</p></body></html>""")
        val body = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nX-Dsh-Preview-Error: ${status}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    /**
     * v1.0.5：先试握一条管道（不经浏览器），确认 /preview 升级能在 [timeoutMs] 内建立。
     * 成功返回 null；失败返回带 HTTP 码 / 宿主错误码的 ApiError（code：preview-timeout / preview-eof / preview-http-<码> / preview-no-route）。
     * 中转对升级请求不回任何响应时 OkHttp 报 EOFException —— 这正是用户线路上看到的那种。
     */
    fun probe(timeoutMs: Long = HANDSHAKE_TIMEOUT_SEC * 1000L): ApiError? {
        val latch = CountDownLatch(1)
        var result: ApiError? = null
        val t0 = System.currentTimeMillis()
        val ws = client.openWebSocket("$API_PREFIX/preview", query(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.incrementAndGet(); probeMs = System.currentTimeMillis() - t0
                try { webSocket.close(1000, null) } catch (_: Exception) {}
                latch.countDown()
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code ?: 0
                val body = try { response?.body?.string()?.take(4000) } catch (_: Exception) { null } ?: ""
                val hostCode = hostCodeOf(body)
                lastHttpStatus = status; lastHostCode = hostCode
                val raw = if (response != null) "HTTP $status" + (if (hostCode.isNotBlank()) " · $hostCode" else "") +
                        (response.message.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                    else "${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}"
                lastError = Tr.t("预览管道失败：$raw", "Preview pipe failed: $raw")
                failedCount.incrementAndGet()
                val code = when { response != null -> "preview-http-$status"; t is java.io.EOFException || (t.message ?: "").contains("EOF", true) -> "preview-eof"; else -> "preview-network" }
                result = ApiError(status, code, lastError!!).also { it.endpoint = endpoint }
                latch.countDown()
            }
        }) ?: return ApiError(0, "preview-no-route", Tr.t("没有可用的连接地址（未配对或连接候选为空）", "No connection address available (not paired, or no connection candidates)")).also { it.endpoint = endpoint }
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            ws.cancel()
            lastError = Tr.t("预览管道握手超时（${timeoutMs / 1000} 秒）", "Preview pipe handshake timed out (${timeoutMs / 1000} s)"); lastHttpStatus = 0; lastHostCode = "timeout"
            failedCount.incrementAndGet()
            return ApiError(0, "preview-timeout", lastError!!).also { it.endpoint = endpoint }
        }
        return result
    }

    /**
     * 「经 DSH 宿主」线路用：本代理指向宿主本机的 HTTP 代理端口时，经本机端口发一条绝对地址的 HEAD 请求，
     * 确认宿主那头真有代理在听。返回 null = 代理有应答（任何 HTTP 响应都算）；否则返回给人看的原因。
     */
    fun checkHttpProxy(timeoutMs: Int = 12_000, testUrl: String = "http://www.gstatic.com/generate_204"): String? {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(servers.first().inetAddress, localPort), 3000)
                s.soTimeout = timeoutMs
                val host = java.net.URI(testUrl).host
                s.getOutputStream().write("HEAD $testUrl HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                s.getOutputStream().flush()
                val buf = java.io.ByteArrayOutputStream()
                val b = ByteArray(8192)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (buf.size() < 16384 && System.currentTimeMillis() < deadline) {
                    val n = try { s.getInputStream().read(b) } catch (_: java.net.SocketTimeoutException) { break }
                    if (n < 0) break
                    buf.write(b, 0, n)
                    if (buf.toString("UTF-8").contains("\r\n\r\n") && !buf.toString("UTF-8").contains("DSH-PREVIEW-ERROR") && buf.size() > 12 && !buf.toString("UTF-8").startsWith("HTTP/1.1 502")) break
                }
                val text = buf.toString("UTF-8")
                when {
                    text.isEmpty() -> Tr.t("宿主上 localhost:$targetPort 没有回任何数据（不是 HTTP 代理，或代理没响应）", "localhost:$targetPort on the host returned nothing (not an HTTP proxy, or it didn't respond)")
                    text.contains("DSH-PREVIEW-ERROR") -> lastError ?: Tr.t("预览管道没建起来", "Preview pipe didn't open")
                    text.contains("电脑上这个端口没有服务") || text.contains("ECONNREFUSED") -> Tr.t("宿主上 localhost:$targetPort 没有服务在监听：请确认代理软件已启动、端口填对", "Nothing is listening on localhost:$targetPort on the host: make sure the proxy is running and the port is right")
                    !text.startsWith("HTTP/") -> Tr.t("宿主上 localhost:$targetPort 回的不是 HTTP（${text.take(40).replace(Regex("[\\r\\n]"), " ")}）", "localhost:$targetPort on the host didn't answer with HTTP (${text.take(40).replace(Regex("[\\r\\n]"), " ")})")
                    else -> { proxyCheckLine = text.lineSequence().first().take(80); null }
                }
            }
        } catch (e: Exception) { Tr.t("检查宿主代理失败：", "Checking the host proxy failed: ") + (e.message ?: e.javaClass.simpleName) }
    }

    /** 最近一次宿主代理检查拿到的状态行。 */
    @Volatile var proxyCheckLine: String = ""
        private set

    /** 最近一次试握耗时（毫秒，-1 = 未试握或失败）。 */
    @Volatile var probeMs: Long = -1
        private set

    companion object { const val HANDSHAKE_TIMEOUT_SEC = 15L }

    /** 给界面「复制诊断」用的一段纯文本。 */
    fun diagnostics(): String = buildString {
        appendLine(Tr.t("DSH 内置浏览器诊断", "DSH browser diagnostics"))
        appendLine(Tr.t("目标: $scheme://$targetHost:$targetPort${if (webapp) "（网页版）" else ""}", "Target: $scheme://$targetHost:$targetPort${if (webapp) " (web UI)" else ""}"))
        appendLine(Tr.t("本机: http://localhost:$localPort（监听 ${servers.joinToString { it.inetAddress.hostAddress ?: "?" }}）", "Local: http://localhost:$localPort (listening on ${servers.joinToString { it.inetAddress.hostAddress ?: "?" }})"))
        appendLine(Tr.t("端点: $endpoint", "Endpoint: $endpoint"))
        appendLine(Tr.t("线路: ${route()}", "Route: ${route()}"))
        appendLine(Tr.t("管道: 成功 ${opened.get()} / 失败 ${failedCount.get()}，上行 ${bytesUp.get()} B，下行 ${bytesDown.get()} B", "Pipes: ok ${opened.get()} / failed ${failedCount.get()}, up ${bytesUp.get()} B, down ${bytesDown.get()} B"))
        if (proxyCheckLine.isNotBlank()) appendLine(Tr.t("宿主代理应答: $proxyCheckLine", "Host proxy answered: $proxyCheckLine"))
        if (probeMs >= 0) appendLine(Tr.t("试握耗时: $probeMs ms", "Probe handshake: $probeMs ms"))
        if (lastError != null) appendLine(Tr.t("最近错误: $lastError（HTTP ${lastHttpStatus.takeIf { it > 0 } ?: "—"} · ${lastHostCode.ifBlank { "—" }}）", "Last error: $lastError (HTTP ${lastHttpStatus.takeIf { it > 0 } ?: "—"} · ${lastHostCode.ifBlank { "—" }})"))
    }

    /** WebView 该打开的地址。 */
    fun url(path: String = "/"): String = "http://localhost:$localPort" + (if (path.startsWith("/")) path else "/$path")

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        servers.forEach { try { it.close() } catch (_: Exception) {} }
        pipes.toList().forEach { try { it.close() } catch (_: Exception) {} }
        pipes.clear()
    }
}
