package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * v1.0.5 端到端（默认跳过）：有 build/preview-route.flag（内容 = 测试宿主本机 HTTP 代理端口）且已有 lan-session.json 时，
 * 对局域网测试宿主验证：试握、网页版主文档与脚本、关闭端口的失败页、「经 DSH 宿主」代理线路（CONNECT + 明文）。
 */
class PreviewRouteTest {
    @Test fun previewRoute() {
        val dir = File(System.getProperty("user.dir"), "build")
        val flag = File(dir, "preview-route.flag")
        assumeTrue(flag.exists())
        val proxyPort = flag.readText().trim().toInt()
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val sf = File(dir, "lan-session.json")
        val session = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        val bh = File(dir, "bind-host.txt").takeIf { it.exists() }?.readText()?.trim() ?: "127.0.0.1"
        fun PreviewProxy.u(path: String) = url(path).replace("localhost", bh)
        val plain = OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build()

        val hw = runBlocking { api.hostWeb() }
        println("host-web available=${hw.bool("available")} port=${hw.int("port")} reason=${hw.str("reason")}")

        // 2) 电脑上没服务的端口：试握成功（升级被接受），页面是宿主失败页
        val bad = api.previewProxy(18999, bindHost = bh, preferredLocalPort = 0)
        try {
            assertNull(bad.probe())
            val r = plain.newCall(Request.Builder().url(bad.u("/")).build()).execute()
            val b = r.body!!.string()
            println("closed port -> ${r.code} ${b.take(120).replace('\n', ' ')}")
            assertEquals(502, r.code)
            assertNotNull(bad.checkHttpProxy(8000))
            println("checkHttpProxy(closed) = ${bad.checkHttpProxy(8000)}")
        } finally { bad.close() }

        // 3) 经 DSH 宿主：管道连宿主本机 HTTP 代理，OkHttp 把它当代理用
        val hp = api.previewProxy(proxyPort, bindHost = bh, preferredLocalPort = 0)
        try {
            assertNull(hp.probe())
            assertNull(hp.checkHttpProxy())
            println("host proxy answered: ${hp.proxyCheckLine}")
            val viaHost = OkHttpClient.Builder().proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(bh, hp.localPort))).readTimeout(30, TimeUnit.SECONDS).build()
            for (u in listOf("https://example.com/", "http://example.com/", "https://www.gstatic.com/generate_204")) {
                val r = viaHost.newCall(Request.Builder().url(u).build()).execute()
                val n = r.body!!.bytes().size
                println("via host $u -> ${r.code} $n bytes (${r.protocol})")
                assertTrue(r.code in 200..299)
            }
            println(hp.diagnostics())
        } catch (e: Throwable) { hp.close(); throw e }

        // 1) 网页版：试握 + 主文档（无 JS 客户端拿到的是登录页，令牌由页面脚本换取，所以这里只验证管道）；
        //    之后保持两条代理供无头 Chromium 打开（hold-sec.txt 秒）
        val web = if (hw.bool("available")) api.previewProxy(hw.int("port"), webapp = true, bindHost = bh) else null
        if (web != null) {
            assertNull("webapp probe", web.probe())
            println("webapp probe ${web.probeMs} ms")
            val r = plain.newCall(Request.Builder().url(web.u("/")).build()).execute()
            println("webapp / -> ${r.code} ${r.body!!.bytes().size} bytes")
        }
        File(dir, "preview-route.out").writeText("web=${web?.u("/?token=" + hw.str("token")) ?: ""}\nproxy=$bh:${hp.localPort}\n")
        val hold = (File(dir, "hold-sec.txt").takeIf { it.exists() }?.readText()?.trim() ?: "0").toLong()
        Thread.sleep(hold * 1000)
        web?.let { println(it.diagnostics()) }; println(hp.diagnostics())
        web?.close(); hp.close()
    }
}
