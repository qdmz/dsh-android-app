package com.qdmz.dsh.core

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.1.3：「扩展包未安装（端口无服务）」与「管道/中转故障」的区分。 */
class CompanionReachTest {
    /** 宿主 dsh-mobile-plugin lib/relay/preview.js renderFailureHtml 的原样输出（0.5.197）。 */
    private val hostPage = "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><title>预览未建立</title></head><body>" +
        "<h1>电脑上这个端口没有服务</h1><p>宿主连不上 127.0.0.1:8932，也连不上 [::1]:8932：开发服务可能已经停了。</p><p>端口：<code>8932</code></p></body></html>"

    @Test fun classify502() {
        assertEquals("absent", DshCompanion.classify502(hostPage, null))
        assertEquals("pipe", DshCompanion.classify502("<html><title>DSH-PREVIEW-ERROR 预览没打开</title></html>", null))
        assertEquals("pipe", DshCompanion.classify502("<html>x</html>", "0"))
        assertNull(DshCompanion.classify502("<html><h1>Bad Gateway</h1></html>", null))
    }

    private fun withServer(resp: MockResponse, block: (String) -> Unit) {
        val s = MockWebServer(); s.enqueue(resp); s.start()
        try { block("http://127.0.0.1:${s.port}") } finally { s.shutdown() }
    }

    @Test fun absentWhenHostSaysNoService() = withServer(MockResponse().setResponseCode(502).setHeader("Content-Type", "text/html; charset=utf-8").setBody(hostPage)) { base ->
        val st = DshCompanion.Client(base).status()
        assertFalse(st.installed); assertEquals("absent", st.reason)
    }

    @Test fun pipeWhenAppErrorPage() = withServer(MockResponse().setResponseCode(502).setHeader("X-Dsh-Preview-Error", "0").setBody("<html><title>DSH-PREVIEW-ERROR</title></html>")) { base ->
        assertEquals("pipe", DshCompanion.Client(base).status().reason)
    }

    @Test fun eofWhenNoResponse() = withServer(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)) { base ->
        assertEquals("eof", DshCompanion.Client(base).status().reason)
    }

    @Test fun foreignService() = withServer(MockResponse().setBody("{\"service\":\"something-else\"}")) { base ->
        assertEquals("foreign", DshCompanion.Client(base).status().reason)
    }

    @Test fun installed() = withServer(MockResponse().setBody("{\"service\":\"dsh-mobile-companion\",\"version\":\"1.0.8\",\"modules\":{}}")) { base ->
        val st = DshCompanion.Client(base).status()
        assertEquals(true, st.installed); assertEquals("", st.reason)
    }
}
