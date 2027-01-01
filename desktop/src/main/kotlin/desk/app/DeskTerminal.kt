package com.qdmz.dsh.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jediterm.core.util.TermSize
import com.jediterm.terminal.TtyConnector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 桌面版内置终端的数据通道（v0.3.0）：扩展包终端模块（127.0.0.1:8933，PTY over WebSocket）经 DSH 加密预览管道
 * 映射到本机端口后，用 OkHttp WebSocket 直连 /term/ws，接到 JediTerm 的 TtyConnector 上——不再交给系统浏览器。
 *
 * 协议（host-tools/companion/hub/lib/terminal.cjs）：
 *  - 连接 ws://127.0.0.1:<映射端口>/term/ws?t=<票据>&s=<会话 id>&rows=&cols=
 *  - 服务器 → 客户端：二进制帧 = PTY 原始输出；文本帧 JSON {t:"exit",code} / {t:"err",msg}
 *  - 客户端 → 服务器：二进制帧 = 键盘输入；文本帧 {t:"r",rows,cols} 改尺寸、{t:"kill"} 结束会话
 *  - 同一会话 id 重连时服务器回放缓冲区（断开后保留约 KEEP_MS），所以「重新连接」用同一个 s 即可接上原 shell。
 */
class WsTtyConnector(
    private val sid: String,
    /** 每次连接前取一张新票据并返回完整 ws:// 地址（不含 rows/cols）。 */
    private val urlProvider: () -> String,
    private val onState: (State, String) -> Unit,
) : TtyConnector {
    enum class State { Connecting, Connected, Disconnected, Exited, Failed }

    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build()
    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    @Volatile var rows = 30; private set
    @Volatile var cols = 100; private set

    private val input = object : InputStream() {
        private var cur: ByteArray? = null
        private var pos = 0
        override fun read(): Int { val b = ByteArray(1); val n = read(b, 0, 1); return if (n <= 0) -1 else (b[0].toInt() and 0xff) }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var c = cur
            while (c == null || pos >= c.size) {
                c = queue.take()
                if (c.isEmpty()) { queue.put(c); return -1 } // 空数组 = 流结束标记
                cur = c; pos = 0
            }
            val n = minOf(len, c.size - pos)
            System.arraycopy(c, pos, b, off, n); pos += n
            return n
        }
        override fun available(): Int { val c = cur; return (if (c != null) c.size - pos else 0) + if (queue.isNotEmpty()) 1 else 0 }
    }
    // InputStreamReader 自己处理跨帧截断的 UTF-8 多字节字符
    private val reader = InputStreamReader(input, Charsets.UTF_8)

    /** 建立（或重建）WebSocket；同一会话 id 重连会拿到回放。 */
    fun connect() {
        if (closed) return
        onState(State.Connecting, "")
        val url = try { urlProvider() } catch (e: Exception) { onState(State.Failed, e.message ?: e.javaClass.simpleName); return }
        val full = url + (if (url.contains('?')) "&" else "?") + "s=" + sid + "&rows=" + rows + "&cols=" + cols
        ws?.cancel()
        ws = http.newWebSocket(Request.Builder().url(full).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (webSocket !== ws) return
                onState(State.Connected, "")
                webSocket.send("{\"t\":\"r\",\"rows\":$rows,\"cols\":$cols}")
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { if (webSocket === ws && bytes.size > 0) queue.put(bytes.toByteArray()) }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== ws) return
                val o = try { Json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null } ?: return
                when (o["t"]?.jsonPrimitive?.contentOrNull) {
                    "exit" -> {
                        val code = o["code"]?.jsonPrimitive?.contentOrNull ?: ""
                        queue.put("\r\n[进程已退出 / process exited${if (code.isNotEmpty()) " ($code)" else ""}]\r\n".toByteArray())
                        finish(State.Exited, code)
                    }
                    "err" -> onState(State.Failed, o["msg"]?.jsonPrimitive?.contentOrNull ?: text)
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket !== ws || closed) return
                // 4000 = 同一会话被别处接管；4001 = 票据无效（已用 err 帧报过）
                onState(if (code == 4001) State.Failed else State.Disconnected, if (code == 4000) "taken-over" else reason)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket !== ws || closed) return
                onState(State.Disconnected, t.message ?: t.javaClass.simpleName)
            }
        })
    }

    private fun finish(st: State, msg: String) {
        if (closed) return
        closed = true
        queue.put(ByteArray(0))
        onState(st, msg)
    }

    /** 结束远端 shell（发 kill）并关闭。 */
    fun kill() { try { ws?.send("{\"t\":\"kill\"}") } catch (_: Exception) {}; close() }

    override fun read(buf: CharArray, offset: Int, length: Int): Int = reader.read(buf, offset, length)
    override fun write(bytes: ByteArray) { ws?.send(bytes.toByteString()) }
    override fun write(string: String) = write(string.toByteArray(Charsets.UTF_8))
    override fun isConnected(): Boolean = !closed
    override fun resize(termSize: TermSize) {
        if (termSize.rows <= 0 || termSize.columns <= 0) return
        rows = termSize.rows; cols = termSize.columns
        ws?.send("{\"t\":\"r\",\"rows\":$rows,\"cols\":$cols}")
    }
    override fun waitFor(): Int { while (!closed) Thread.sleep(200); return 0 }
    override fun ready(): Boolean = input.available() > 0
    override fun getName(): String = "DSH $sid"
    override fun close() {
        if (closed) { ws?.close(1000, null); return }
        closed = true
        queue.put(ByteArray(0))
        ws?.close(1000, null)
        onState(State.Exited, "")
        http.dispatcher.executorService.shutdown()
    }
}

/** 桌面内置终端的会话表：程序运行期间保留（切到别的页面再回来还在），换宿主时全部关闭。 */
object DeskTerminals {
    class Session(val sid: String, val title: String, val instanceId: String) {
        var state by mutableStateOf(WsTtyConnector.State.Connecting)
        var message by mutableStateOf("")
        var connector: WsTtyConnector? = null
        /** JediTermWidget（Swing 组件），首次显示时才创建（无头环境不碰 Swing）。 */
        var widget: Any? = null
    }

    val sessions = mutableStateListOf<Session>()
    var selected by mutableStateOf(0)
    private var counter = 0

    fun newSid(): String = "d" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (++counter)
    fun nextTitle(): String = "shell " + (sessions.size + 1)

    fun keepOnly(instanceId: String?) {
        sessions.filter { it.instanceId != instanceId }.forEach { close(it, kill = false) }
    }

    fun close(s: Session, kill: Boolean) {
        val c = s.connector
        Thread { try { if (kill) c?.kill() else c?.close() } catch (_: Exception) {} }.start()
        (s.widget as? com.jediterm.terminal.ui.JediTermWidget)?.let { w -> javax.swing.SwingUtilities.invokeLater { try { w.close() } catch (_: Exception) {} } }
        sessions.remove(s)
        if (selected >= sessions.size) selected = (sessions.size - 1).coerceAtLeast(0)
    }

    /** 票据接口回的 JSON：{ticket, port}。 */
    fun ticketOf(o: JsonObject): Pair<String, Int?> =
        (o["ticket"]?.jsonPrimitive?.contentOrNull ?: "") to o["port"]?.jsonPrimitive?.intOrNull
}
