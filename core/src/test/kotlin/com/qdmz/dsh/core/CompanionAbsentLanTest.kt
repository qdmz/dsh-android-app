package com.qdmz.dsh.core

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * v1.1.3 端到端（默认跳过，需 build/companion-absent.flag + 局域网测试宿主）：
 * 宿主上 8932 没有服务时，/preview 管道回什么（原始帧），以及 App 的探测会落到哪个分类。
 */
class CompanionAbsentLanTest {
    @Test fun companionAbsentLan() {
        // DSH_LIVE=1 时改经中转对 live-session.json 的宿主跑（只读：开到 8932 与对照端口 1 的管道）
        val live = System.getenv("DSH_LIVE") == "1"
        val dir = LiveGate.buildDir
        if (live) org.junit.Assume.assumeTrue(File(dir, "companion-absent.flag").exists()) else LiveGate.lanHost("companion-absent.flag")
        val pre = if (live) "live" else "lan"
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "$pre-identity.json").readText())
        val session = DshJson.decodeFromString(HostSession.serializer(), File(dir, "$pre-session.json").readText())
        val client = ApiClient(session, identity, onSessionChanged = { File(dir, "$pre-session.json").writeText(DshJson.encodeToString(HostSession.serializer(), it)) })
        val api = DshApi(client)
        val bh = if (live) "127.0.0.1" else File(dir, "bind-host.txt").takeIf { it.exists() }?.readText()?.trim() ?: "127.0.0.1"
        val out = StringBuilder()

        // 1. 原始帧：握手后不发任何请求，看宿主送来什么
        val latch = CountDownLatch(1)
        val t0 = System.currentTimeMillis()
        client.openWebSocket("$API_PREFIX/preview", listOf("port" to "${DshCompanion.HUB_PORT}", "host" to "localhost", "scheme" to "http"), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                out.appendLine("raw open ${response.code} +${System.currentTimeMillis() - t0}ms")
                webSocket.send(okio.ByteString.Companion.run { "GET /api/status HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".encodeUtf8() })
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val s = bytes.utf8()
                out.appendLine("raw msg ${bytes.size}B first=${s.lineSequence().first()} title=${Regex("<h1>([^<]*)</h1>").find(s)?.groupValues?.get(1)} +${System.currentTimeMillis() - t0}ms")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { out.appendLine("raw closing $code '$reason' +${System.currentTimeMillis() - t0}ms"); webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { out.appendLine("raw closed $code"); latch.countDown() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { out.appendLine("raw failure ${t.javaClass.simpleName}: ${t.message} resp=${response?.code}"); latch.countDown() }
        })
        latch.await(20, TimeUnit.SECONDS)

        // 2. App 实际路径：probe + 经本机代理读 /api/status
        val p = api.previewProxy(DshCompanion.HUB_PORT, preferredLocalPort = 0, bindHost = bh)
        out.appendLine("probe=${p.probe()?.let { "${it.code}: ${it.message}" } ?: "ok"}")
        val c = DshCompanion.Client("http://$bh:${p.localPort}")
        val st = c.status()
        out.appendLine("status installed=${st.installed} absent=${st.absent} error=${st.error}")
        out.appendLine("control=${DshCompanion.diagnoseEof(api, bh)}")
        p.close()
        File(dir, "companion-absent-$pre.out").writeText(out.toString())
        println(out)
    }
}
