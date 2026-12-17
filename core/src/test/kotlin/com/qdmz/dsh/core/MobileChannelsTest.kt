package com.qdmz.dsh.core

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileChannelsTest {
    private fun j(s: String) = DshJson.parseToJsonElement(s).jsonObject
    private inline fun <reified T : Throwable> assertFailsWith(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        throw AssertionError("expected ${T::class.java.simpleName}")
    }

    @Test fun unwrapOk() {
        val inner = MobileChannelsApi.unwrap(j("""{"ok":true,"status":200,"body":"{\"ok\":true,\"channels\":[]}"}"""), "/channels")
        assertTrue(inner.bool("ok"))
    }

    @Test fun unwrapServiceUnknown() {
        val e = assertFailsWith<ApiError> { MobileChannelsApi.unwrap(j("""{"ok":false,"status":404,"code":"service-unknown","message":"没有登记这个服务","body":"{}"}"""), "/info") }
        assertEquals("service-unknown", e.code)
        assertEquals(404, e.httpStatus)
    }

    @Test fun unwrapUpstreamError() {
        val e = assertFailsWith<ApiError> {
            MobileChannelsApi.unwrap(j("""{"ok":true,"status":409,"body":"{\"ok\":false,\"error\":{\"code\":\"window-expired\",\"message\":\"先在微信里发一条\"}}"}"""), "/push")
        }
        assertEquals("window-expired", e.code); assertEquals(409, e.httpStatus); assertEquals("先在微信里发一条", e.hostMessage)
    }

    @Test fun unwrapNonJson404() {
        val e = assertFailsWith<ApiError> { MobileChannelsApi.unwrap(j("""{"ok":true,"status":404,"body":"Not Found"}"""), "/info") }
        assertEquals("not-found", e.code)
    }

    @Test fun parseInfoGenericKinds() {
        val info = MobileChannelsApi.parseInfo(j("""{"ok":true,"version":"0.2.0","apiVersion":1,"mode":"embedded",
            "kinds":[{"kind":"wechat","label":"微信 ClawBot","maturity":"beta","login":"qr","capabilities":{"text":true,"window":"24h","group":false}},
                     {"kind":"qq","label":"QQ 机器人","maturity":"external","login":"external","external":{"package":"@tencent-connect/dsh-qqbot","integration":"qqbot"}},
                     {"kind":"matrix","label":"Matrix","login":"credentials","fields":[{"key":"token","label":"Access token","secret":true}]},
                     {"kind":"mock","label":"mock"}],
            "features":["qr-pin","approvals"],"approvals":{"mode":"im","pending":2}}"""))
        assertEquals(3, info.kinds.size)
        assertEquals(2, info.pendingApprovals)
        assertFalse(info.readOnly)
        val wx = info.kind("wechat")!!
        assertTrue(wx.supportsQr); assertTrue(wx.cap("text")); assertFalse(wx.cap("group")); assertEquals("24h", wx.capabilities["window"])
        assertTrue(info.kind("qq")!!.external)
        // 未知类型：用宿主声明的字段
        val mx = ChannelFields.forKind(info.kind("matrix"), "matrix")
        assertEquals(listOf("token"), mx.map { it.key }); assertTrue(mx[0].secret)
        // 已知类型内置字段
        assertEquals(listOf("botId", "secret", "welcome"), ChannelFields.forKind(null, "wecom").map { it.key })
        assertEquals(listOf("botToken", "proxy", "parseMode"), ChannelFields.forKind(null, "telegram").map { it.key })
        assertFalse(ChannelFields.forKind(null, "telegram")[1].secret)
        assertEquals(listOf("appKey", "appSecret", "robotCode"), ChannelFields.forKind(null, "dingtalk").map { it.key })
        assertEquals("chatId", ChannelFields.targetKeys("telegram").first())
        assertTrue(ChannelFields.known("wechat-clawbot"))
    }

    @Test fun parseChannelAndLogin() {
        val c = MobileChannelsApi.parseChannel(j("""{"id":"wx1","kind":"wechat","label":"微信","enabled":true,
            "status":{"state":"online","window":{"open":false,"expiresAt":5}},"access":{"mode":"pairing","owners":1},"counters":{"in":3,"out":2,"err":0},"sessions":1,"pendingApprovals":1}"""))
        assertEquals("online", c.state); assertEquals(false, c.windowOpen); assertEquals(1, c.pendingApprovals); assertEquals(3, c.countIn)
        val l = MobileChannelsApi.parseLogin(j("""{"login":{"state":"needs_pin","url":"https://liteapp.weixin.qq.com/q/x","refreshes":1}}"""))
        assertNotNull(l); assertTrue(l!!.needsPin); assertEquals("https://liteapp.weixin.qq.com/q/x", l.qrContent); assertFalse(l.terminal)
    }

    @Test fun installCommand() {
        // v1.0.11：一键脚本取最新 Release（自动识别 profile），手动命令钉在 PLUGIN_VERSION 的 tgz
        assertEquals("curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/latest/download/install.sh | bash", MobileChannels.INSTALL_COMMAND)
        assertEquals("0.2.3", MobileChannels.PLUGIN_VERSION)
        val manual = MobileChannels.manualCommand("mobile")
        assertTrue(manual.startsWith("dsh plugin --profile mobile add https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.3/dsh-mobile-channels-0.2.3.tgz"))
        assertTrue(manual.endsWith("--config.strict-dep-builds=false"))
        assertTrue(MobileChannels.manualCommand(null).contains("--profile <profile> add"))
        assertTrue(MobileChannels.manualCommand("bad name;rm").contains("--profile <profile> add"))
    }

    @Test fun qqApiDetection() {
        // v1.0.12：QQ 配置接口从插件 0.2.2 起才有；0.2.3 起 features 明确带 qqbot-config
        assertTrue(MobileChannels.versionAtLeast("0.2.2", "0.2.2"))
        assertTrue(MobileChannels.versionAtLeast("0.10.0", "0.2.2"))
        assertTrue(MobileChannels.versionAtLeast("v0.2.3-rc.1", "0.2.2"))
        assertFalse(MobileChannels.versionAtLeast("0.2.1", "0.2.2"))
        assertFalse(MobileChannels.versionAtLeast("0.2.0", "0.2.2"))
        assertFalse(MobileChannels.versionAtLeast("", "0.2.2"))
        fun info(json: String) = MobileChannelsApi.parseInfo(DshJson.parseToJsonElement(json).jsonObject)
        assertFalse(info("""{"ok":true,"version":"0.2.0","features":["integrations"]}""").qqApi)
        assertTrue(info("""{"ok":true,"version":"0.2.2","features":["integrations"]}""").qqApi)
        assertTrue(info("""{"ok":true,"version":"9.0.0-dev","features":["qqbot-config"]}""").qqApi)
        assertTrue(info("""{"ok":true,"version":"","features":["qqbot-config"]}""").qqApi)
        // 旧插件对 /integrations/qqbot/status 回通用集成详情：没有 configurable，界面不能把它当成「可配置」
        val old = QqStatus.parse(DshJson.parseToJsonElement("""{"ok":true,"integration":{"state":"needs-config","installed":true,"loaded":true,"version":"0.5.6","hint":"已加载，但还没配置 AppID / AppSecret"}}""").jsonObject)
        assertFalse(old.configurable)
        assertTrue(old.loaded)
        assertEquals("", old.bindPhase)
    }
}
