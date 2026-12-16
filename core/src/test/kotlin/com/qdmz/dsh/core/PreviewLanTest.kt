package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 内置浏览器端到端（默认跳过）：有 build/preview-lan.flag 时对局域网测试宿主开两条预览代理，挂一会儿供外部浏览器打开。 */
class PreviewLanTest {
    @Test fun previewLan() {
        val dir = File(System.getProperty("user.dir"), "build")
        val flag = File(dir, "preview-lan.flag")
        assumeTrue(flag.exists())
        val idf = File(dir, "lan-identity.json"); val sf = File(dir, "lan-session.json")
        val identity = if (idf.exists()) DshJson.decodeFromString(DeviceIdentity.serializer(), idf.readText())
            else DeviceIdentity.generate("android-jvm-lan").also { idf.writeText(DshJson.encodeToString(DeviceIdentity.serializer(), it)) }
        val session = if (sf.exists()) DshJson.decodeFromString(HostSession.serializer(), sf.readText())
            else Pairing.pair(Pairing.parseInvite(flag.readText().trim()), identity).also { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { sf.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        val hw = runBlocking { api.hostWeb() }
        println("host-web available=${hw.bool("available")} port=${hw.int("port")} reason=${hw.str("reason")}")
        val bh = File(dir, "bind-host.txt").takeIf { it.exists() }?.readText()?.trim() ?: "127.0.0.1"
        val dev = api.previewProxy(18080, bindHost = bh) { println("devErr $it") }
        val web = if (hw.bool("available")) api.previewProxy(hw.int("port"), webapp = true, bindHost = bh) { println("webErr $it") } else null
        val bad = api.previewProxy(18999, bindHost = bh) { println("badErr $it") }
        val own = api.previewProxy(hw.int("port"), bindHost = bh) { println("ownErr $it") }
        File(dir, "preview-lan.out").writeText("dev=${dev.url("/")}\nweb=${web?.url("/?token=" + hw.str("token")) ?: ""}\nbad=${bad.url("/")}\nown=${own.url("/")}\n")
        Thread.sleep(90_000); println(own.diagnostics()); println(dev.diagnostics()); println(bad.diagnostics())
        Thread.sleep((File(dir, "hold-sec.txt").takeIf { it.exists() }?.readText()?.trim() ?: "100").toLong() * 1000)
        dev.close(); web?.close(); bad.close(); own.close()
    }
}
