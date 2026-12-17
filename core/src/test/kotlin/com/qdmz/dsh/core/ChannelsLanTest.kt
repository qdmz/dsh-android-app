package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 消息通道端到端（默认跳过）：有 build/channels-lan.flag 时，用已配对的 lan-session.json 对局域网测试宿主
 * 经 extension/data 走一遍 dsh-mobile-channels 管理 API（探测、建通道、配置、启停、审批、日志、删除）。
 */
class ChannelsLanTest {
    @Test fun channelsLan() {
        val dir = File(System.getProperty("user.dir"), "build")
        assumeTrue(File(dir, "channels-lan.flag").exists())
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val sf = File(dir, "lan-session.json")
        val session = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        val mc = MobileChannelsApi(api)
        val out = StringBuilder()
        fun log(s: String) { println(s); out.appendLine(s) }
        runBlocking {
            log("bogus service probe=" + MobileChannelsApi(api, "dsh-nope-service").probe())
            val p = mc.probe()
            log("probe=$p".take(300))
            check(p is ChannelsProbe.Ready) { "not ready: $p" }
            log("kinds=" + p.info.kinds.joinToString { "${it.kind}/${it.login}/${it.maturity}" } + " features=" + p.info.features)
            mc.channels().filter { it.label.startsWith("E2E") }.forEach { mc.delete(it.id); log("cleanup ${it.id}") }
            val created = mc.create("wecom", "E2E 企微", mapOf("welcome" to "hi"), emptyMap(), enable = false)
            val id = created.o("channel").str("id"); log("created id=$id")
            val det = mc.channel(id); log("detail config=${det.o("config")} hasSecrets=${det.strs("hasSecrets")}")
            mc.update(id, "E2E 企微2", mapOf("welcome" to "hello"), mapOf("botId" to "bot-x", "secret" to "sec-y"))
            val det2 = mc.channel(id); log("after patch label=${det2.o("channel").str("label")} config=${det2.o("config")} hasSecrets=${det2.strs("hasSecrets")} leak=${det2.toString().contains("sec-y")}")
            try { mc.setEnabled(id, true) } catch (e: ApiError) { log("enable -> ${e.httpStatus} ${e.code} ${e.hostMessage}") }; log("enabled; list=" + mc.channels().joinToString { "${it.id}:${it.state}:${it.enabled}" })
            mc.setEnabled(id, false); log("disabled; list=" + mc.channels().joinToString { "${it.id}:${it.state}:${it.enabled}" })
            log("access=" + mc.access(id))
            mc.setAccess(id, kotlinx.serialization.json.buildJsonObject { mc.access(id).forEach { (k, v) -> put(k, v) }; put("mode", kotlinx.serialization.json.JsonPrimitive("allowlist")) })
            log("access after put=" + mc.access(id).str("mode"))
            log("pair=" + mc.pairCode(id))
            val (pend, rec) = mc.approvals(); log("approvals pending=${pend.size} recent=${rec.size}")
            try { mc.decide("nope", true); log("decide nope: unexpected ok") } catch (e: ApiError) { log("decide nope -> ${e.httpStatus} ${e.code}") }
            log("sessions=" + mc.sessions(id).size)
            log("logs=" + mc.logs(limit = 5).joinToString { "${it.seq}:${it.event}" })
            try { mc.loginStart(id).let { log("wecom login start -> ${it?.state} qr=${it?.qrContent?.take(40)}") }; mc.loginCancel(id) } catch (e: ApiError) { log("login -> ${e.httpStatus} ${e.code} ${e.hostMessage}") }
            try { log("qqbot=" + mc.integration("qqbot").str("state")) } catch (e: ApiError) { log("qqbot -> ${e.code}") }
            try { mc.call("GET", "/api/mobile/v1/status"); log("path escape: unexpected ok") } catch (e: ApiError) { log("path escape -> ${e.httpStatus} ${e.code}") }
            val tg = mc.create("telegram", "E2E TG", mapOf("proxy" to "http://u:pw@127.0.0.1:9"), mapOf("botToken" to "123:abc"), enable = false).o("channel").str("id")
            val tgd = mc.channel(tg); log("telegram config=${tgd.o("config")} hasSecrets=${tgd.strs("hasSecrets")} leak=${tgd.toString().contains("pw@")}")
            try { mc.update(tg, null, mapOf("proxy" to "ftp://x"), null); log("bad proxy unexpected ok") } catch (e: ApiError) { log("bad proxy -> ${e.httpStatus} ${e.code}") }
            try { mc.test(tg, "chatId", "42", "hi") } catch (e: ApiError) { log("tg test -> ${e.httpStatus} ${e.code}") }
            mc.delete(tg)
            log("kinds020=" + mc.probe().let { (it as ChannelsProbe.Ready).info.kinds.joinToString { k -> k.kind } })
            mc.delete(id); log("deleted; list size=" + mc.channels().size)
        }
        File(dir, "channels-lan.out").writeText(out.toString())
    }
}
