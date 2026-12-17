package com.qdmz.dsh.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** QQ 官方插件配置端到端（默认跳过）：有 build/qq-lan.flag 时对局域网测试宿主跑 状态 → 扫码二维码 → 手动凭据（假的）→ 设置 → 解绑。 */
class QqLanTest {
    @Test fun qqLan() {
        val dir = File(System.getProperty("user.dir"), "build")
        LiveGate.lanHost("qq-lan.flag")
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val sf = File(dir, "lan-session.json")
        val session = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        val mc = MobileChannelsApi(DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) })))
        val out = StringBuilder()
        fun log(s: String) { println(s); out.appendLine(s) }
        runBlocking {
            val p = mc.probe(); log("probe=" + p.toString().take(160))
            if (p is ChannelsProbe.Ready) log("instance=" + p.info.raw["instance"] + " registration=" + p.info.raw["registration"])
            var s = mc.qqStatus()
            log("status state=${s.state} loaded=${s.loaded} profile=${s.profile} running=${s.runningProfile} configurable=${s.configurable} phase=${s.bindPhase} qr=${s.qrUrl.take(60)} cmds=${s.installCommands.size}")
            try { mc.qqRefreshQr(); delay(3000); s = mc.qqStatus(); log("after refresh phase=${s.bindPhase} qr=${s.qrUrl.take(60)}") } catch (e: ApiError) { log("refresh -> ${e.code} ${e.hostMessage}") }
            try { mc.qqCredentials("102000000", "") } catch (e: ApiError) { log("empty secret -> ${e.httpStatus} ${e.code}") }
            val r = mc.qqCredentials("102000000", "fake-secret-123"); log("creds -> reload=" + r["reload"] + " leak=" + r.toString().contains("fake-secret"))
            repeat(8) { delay(2500); s = mc.qqStatus(); log("poll phase=${s.bindPhase} appId=${s.appId} conn=${s.connState} reason=${s.connReason.take(80)} err=${s.error.take(80)}"); if (s.bound) return@repeat }
            log("config=" + s.config?.toString()?.take(200) + " leak=" + (s.config?.toString()?.contains("fake-secret") == true))
            if (s.bound) {
                try { mc.qqConfig(buildJsonObject { put("requireMention", JsonPrimitive(false)); put("access", buildJsonObject { put("c2cMode", JsonPrimitive("allowlist")) }) }); log("config set ok") } catch (e: ApiError) { log("config set -> ${e.code} ${e.hostMessage}") }
                delay(4000)
                s = mc.qqStatus(); log("after config requireMention=" + s.config?.get("requireMention") + " access=" + s.config?.get("access"))
                try { log("pair=" + mc.qqPairIssue("owner").toString().take(160)) } catch (e: ApiError) { log("pair -> ${e.code} ${e.hostMessage}") }
                try { mc.qqUnbind(); log("unbind ok") } catch (e: ApiError) { log("unbind -> ${e.code} ${e.hostMessage}") }
                delay(5000); s = mc.qqStatus(); log("after unbind phase=${s.bindPhase} state=${s.state}")
            }
        }
        File(dir, "qq-lan.out").writeText(out.toString())
    }

    /**
     * v1.0.12：QQ 页的数据源 qqView()（默认跳过；build/qq-view-lan.flag）。宿主插件 0.2.0 / 0.2.1 应得到 PluginTooOld（并且 qr 接口 404），
     * 0.2.2+ 得到 Ready 且能申请二维码。只读 + 申请二维码，不写凭据。结果写 build/qq-view-lan.out。
     */
    @Test fun qqViewLan() {
        val dir = LiveGate.buildDir
        LiveGate.lanHost("qq-view-lan.flag")
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val sf = File(dir, "lan-session.json")
        val session = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        val mc = MobileChannelsApi(DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) })))
        val out = StringBuilder()
        fun log(s: String) { println(s); out.appendLine(s) }
        runBlocking {
            val p = mc.probe()
            log("probe=" + (if (p is ChannelsProbe.Ready) "ready version=${p.info.version} qqApi=${p.info.qqApi}" else p.toString()).take(300))
            log("raw status=" + mc.call("GET", "/integrations/qqbot/status").toString().take(600))
            log("view=" + mc.qqView().toString().take(600))
            try { log("qr=" + mc.call("POST", "/integrations/qqbot/qr").toString().take(300)) } catch (e: ApiError) { log("qr -> ${e.httpStatus} ${e.code} ${e.hostMessage}") }
            delay(3000)
            log("after qr view=" + mc.qqView().toString().take(600))
        }
        File(dir, "qq-view-lan.out").writeText(out.toString())
    }
}
