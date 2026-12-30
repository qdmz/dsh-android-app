package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.1.8：扩展包自动唤醒（唤醒器回包解析、确定未安装的判定、退避重试、与「socket 激活冷启动」配合的重读）。 */
class CompanionWakeTest {
    private fun outer(status: Int, body: String) = jsonOf("ok" to true, "status" to status, "headers" to jsonOf(), "body" to body)

    @Test fun retryableReasons() {
        for (r in listOf("absent", "eof", "uncertain", "noanswer")) assertTrue(r, CompanionWake.retryable(r))
        for (r in listOf("pipe", "foreign", "error", "")) assertFalse(r, CompanionWake.retryable(r))
    }

    @Test fun connectionAbortedAfterConnectIsRetryable() {
        for (message in listOf("你的主机中的软件中止了一个已建立的连接。", "Software caused connection abort",
                "远程主机强迫关闭了一个现有的连接。", "An established connection was aborted by the software in your host machine", "write failed: EPIPE (Broken pipe)", "recv failed: ECONNRESET")) {
            assertTrue(message, DshCompanion.isEof(java.io.IOException(java.net.SocketException(message))))
        }
        assertFalse(DshCompanion.isEof(java.net.ConnectException("Connection refused")))
        assertFalse(DshCompanion.isEof(java.net.SocketTimeoutException("timeout")))
        assertFalse(DshCompanion.isEof(java.net.SocketException("Socket closed")))
        assertFalse(DshCompanion.isEof(IllegalStateException("Broken pipe")))
    }

    @Test fun parseStandaloneWake() {
        val r = CompanionWake.unwrapOuter(outer(200, """{"ok":true,"service":"dsh-mobile-companion-wake","role":"waker","standalone":{"confDir":"/etc/dsh-companion","system":true,"version":"1.0.9"},"hubUp":true,"mode":"standalone","code":"ok","output":"  ✓ hub 在线\n","browserInstalled":false}"""))
        assertTrue(r.available); assertTrue(r.ok); assertEquals("standalone", r.mode); assertEquals("waker", r.role)
        assertEquals(true, r.standaloneInstalled); assertTrue(r.standaloneSystem); assertTrue(r.hubUp); assertEquals(false, r.browserInstalled)
        assertFalse(CompanionWake.confirmsNotInstalled(r))
        assertTrue(CompanionWake.confirmsBrowserNotInstalled(r))
        assertTrue(r.summary().contains("hub 在线"))
    }

    @Test fun confirmsNotInstalledOnlyWhenWakerSaysSo() {
        // 唤醒器在（插件装了），但宿主上没有一键安装包配置、插件形态也没跑 hub（端口被占 → idle）
        val none = CompanionWake.unwrapOuter(outer(200, """{"ok":false,"role":"idle","standalone":null,"hubUp":false,"mode":"plugin","code":"port-busy"}"""))
        assertTrue(none.available); assertEquals(false, none.standaloneInstalled)
        assertTrue(CompanionWake.confirmsNotInstalled(none))
        // 插件形态在跑：不算未安装
        val plugin = CompanionWake.parse(parseJsonOrNull("""{"ok":true,"role":"plugin","standalone":null,"hubUp":true}""").obj())
        assertFalse(CompanionWake.confirmsNotInstalled(plugin))
        // 没有唤醒器：不知道
        assertFalse(CompanionWake.confirmsNotInstalled(CompanionWake.Result(false)))
        assertFalse(CompanionWake.confirmsNotInstalled(null))
        assertNull(CompanionWake.Result(false).standaloneInstalled)
    }

    @Test fun unwrapOuterFailures() {
        // 移动端插件：服务没登记（没装 companion 插件 / 1.0.8 及以前）
        val unknown = CompanionWake.unwrapOuter(jsonOf("ok" to false, "status" to 404, "headers" to jsonOf(), "body" to """{"code":"service-unknown"}""", "code" to "service-unknown"))
        assertFalse(unknown.available); assertEquals("service-unknown", unknown.error)
        assertFalse(CompanionWake.unwrapOuter(outer(404, """{"ok":false,"error":{"code":"not-found"}}""")).available)
        assertFalse(CompanionWake.unwrapOuter(outer(200, "<html>")).available)
        val e500 = CompanionWake.unwrapOuter(outer(500, """{"ok":false,"error":{"code":"boom"}}"""))
        assertTrue(e500.available); assertFalse(e500.ok); assertEquals("boom", e500.error)
    }

    @Test fun callMapsApiErrors() = runBlocking {
        val req = mutableListOf<JsonObject>()
        val ok = CompanionWake.call("POST") { req += it; outer(200, """{"ok":true,"mode":"plugin","role":"plugin","code":"started","hubUp":true,"standalone":null}""") }
        assertTrue(ok.ok); assertEquals("started", ok.code)
        assertEquals("dsh-mobile-companion", req[0].str("service")); assertEquals(CompanionWake.PATH, req[0].str("path")); assertEquals("POST", req[0].str("method")); assertEquals("{}", req[0].str("body"))
        // ApiClient 见外层 ok:false 抛 ApiError，details 里是原包
        val viaErr = CompanionWake.call("POST") { throw ApiError(200, "service-unknown", "unknown", jsonOf("ok" to false, "status" to 404, "code" to "service-unknown", "body" to "{}")) }
        assertFalse(viaErr.available); assertEquals("service-unknown", viaErr.error)
        val plain = CompanionWake.call("GET") { throw ApiError(404, "not-found", "nope") }
        assertFalse(plain.available)
        val net = CompanionWake.call("GET") { throw java.io.IOException("reset") }
        assertFalse(net.available); assertEquals("reset", net.error)
        assertNull(CompanionWake.request("GET").str("body").ifBlank { null })
    }

    @Test fun retryBackoffAndCancel() = runBlocking {
        val slept = mutableListOf<Long>(); val waits = mutableListOf<Int>()
        // 第 3 次重试成功
        val r = CompanionWake.retry(delays = listOf(500L, 1000L, 1500L, 2000L), sleep = { slept += it }, onWait = { n, _ -> waits += n }) { i -> if (i == 3) "up" else null }
        assertEquals("up", r); assertEquals(listOf(1, 2, 3), waits); assertEquals(3000L, slept.sum())
        assertTrue("分段睡（≤250ms），让「不等了」及时生效", slept.all { it <= 250L })
        // 全部失败：睡满预算
        slept.clear()
        assertNull(CompanionWake.retry(delays = CompanionWake.BACKOFF_MS, sleep = { slept += it }) { null })
        assertEquals(CompanionWake.BUDGET_MS, slept.sum())
        assertTrue(CompanionWake.BUDGET_MS in 10_000L..15_000L)
        // 中途取消
        var calls = 0; slept.clear()
        assertNull(CompanionWake.retry(delays = listOf(1000L, 1000L, 1000L), sleep = { slept += it }, cancelled = { slept.sum() >= 1500L }) { calls++; null })
        assertTrue(calls <= 2); assertTrue(slept.sum() in 1500L..1750L)
    }

    /** 模拟 socket 激活 / Restart=always：前两次读状态时 8932 零字节关闭（服务还没起来），第三次正常回包。 */
    @Test fun statusRecoversAfterColdStart() = runBlocking {
        val s = MockWebServer()
        repeat(2) { s.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) }
        s.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"service":"dsh-mobile-companion","version":"1.0.9","ok":true,"claimed":true,"features":["credentials"],"modules":{"credentials":true}}"""))
        s.start()
        try {
            val c = DshCompanion.Client("http://127.0.0.1:${s.port}")
            val first = c.status()
            assertFalse(first.installed)
            assertTrue("${first.reason}: ${first.error}", CompanionWake.retryable(first.reason))
            val st = CompanionWake.retry(delays = listOf(10L, 10L, 10L, 10L)) { i -> if (i == 0) null else c.status().takeIf { it.installed } }
            assertTrue(st != null && st.installed && st.version == "1.0.9")
        } finally { s.shutdown() }
    }

    @Test fun commands() {
        assertEquals("dsh-companion up", CompanionWake.UP_COMMAND)
        assertEquals("curl -fsSL ${DshCompanion.INSTALL_URL_CDN} | sudo bash", CompanionWake.upgradeCommand())
        assertTrue(CompanionWake.SYSTEMD_START.contains("dsh-companion.socket"))
        assertTrue(CompanionWake.BROWSER_START.contains("dsh-browser-web.socket"))
    }
}
