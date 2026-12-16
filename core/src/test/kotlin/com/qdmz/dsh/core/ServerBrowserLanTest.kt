package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * v1.0.6 服务器浏览器端到端（默认跳过）：有 build/server-browser.flag 且已有 lan-session.json 时，
 * 对局域网测试宿主开一条到宿主 localhost:6080 的预览代理，读 /api/status，
 * flag 内容含 "mcp" 时再走一遍「一键加 Playwright MCP」，然后挂着（hold-sec.txt）供无头浏览器截图。
 */
class ServerBrowserLanTest {
    @Test fun serverBrowser() {
        val dir = File(System.getProperty("user.dir"), "build")
        val flag = File(dir, "server-browser.flag")
        assumeTrue(flag.exists())
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val sf = File(dir, "lan-session.json")
        val session = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        val bh = File(dir, "bind-host.txt").takeIf { it.exists() }?.readText()?.trim() ?: "127.0.0.1"

        val p = api.previewProxy(ServerBrowser.WEB_PORT, bindHost = bh, preferredLocalPort = 0) { println("pipe: $it") }
        try {
            assertNull(p.probe())
            val st = ServerBrowser.fetchStatus(p, bh)
            println("status: reachable=${st.reachable} ok=${st.ok} vnc=${st.vnc} cdp=${st.cdp} mcp=${st.mcp} browser=${st.browser} res=${st.resolution}@${st.scale} tabs=${st.tabs} active=${st.activeUrl} err=${st.error}")
            assertTrue(st.reachable && st.ok && st.mcp)
            if (flag.readText().contains("mcp")) {
                val r = runBlocking { ServerBrowser.addMcp(api) }
                println("addMcp -> ${r ?: "ok"}")
                assertNull(r)
                val (entry, rev) = ServerBrowser.findMcp(runBlocking { api.hostSettings() })!!
                println("servers.browser = $entry (revision $rev)")
                assertTrue(entry?.str("url") == ServerBrowser.mcpUrl())
                assertNull(runBlocking { ServerBrowser.addMcp(api) }) // 第二次：已存在，不重复写
            }
            if (flag.readText().contains("agent")) runBlocking {
                // DSH agent 经 mcp__browser__* 操作同一个 Chromium：开一个会话让它打开 example.com 并报标题
                val sid = api.newSession(null).str("sessionId")
                val done = java.util.concurrent.CountDownLatch(1)
                val text = StringBuilder(); val tools = mutableListOf<String>()
                val sh = api.client.openStream("$API_PREFIX/session/stream", listOf("sessionId" to sid), object : ApiClient.StreamHandler {
                    override fun onPayload(payload: kotlinx.serialization.json.JsonObject) {
                        Frames.approval(payload)?.let { c ->
                            println("approval for ${c.toolName} -> allowed-once")
                            runBlocking { api.respondApproval(c.rpcId, c.sessionId.ifEmpty { sid }, c.approvalId, "allowed-once", null) }
                        }
                        val t = Frames.chunkText(payload); if (t.isNotEmpty()) text.append(t)
                        val raw = payload.toString(); Regex("mcp__browser__[a-z_]+").findAll(raw).forEach { tools += it.value }
                        if (Frames.type(payload) == "turn/end") done.countDown()
                    }
                    override fun onError(message: String) { println("SSE error $message"); done.countDown() }
                    override fun onClose() { done.countDown() }
                })
                Thread.sleep(1500)
                api.send(sid, listOf(DshApi.textBlock("请用 browser MCP 工具（mcp__browser__browser_navigate）在服务器浏览器里打开 https://example.com/?from=dsh-agent ，然后只回复页面标题。")), DshApi.newClientMessageId())
                done.await(240, java.util.concurrent.TimeUnit.SECONDS)
                sh.close()
                println("agent tools used: ${tools.distinct()}")
                println("agent reply: ${text.toString().take(400)}")
                val after = ServerBrowser.fetchStatus(p, bh)
                println("after agent: active=${after.activeUrl} title=${after.activeTitle}")
            }
            File(dir, "server-browser.out").writeText(p.url("/").replace("localhost", bh) + "\n")
            Thread.sleep((File(dir, "hold-sec.txt").takeIf { it.exists() }?.readText()?.trim() ?: "60").toLong() * 1000)
            println(p.diagnostics())
        } finally { p.close() }
    }
}
