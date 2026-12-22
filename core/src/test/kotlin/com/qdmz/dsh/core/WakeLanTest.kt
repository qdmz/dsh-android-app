package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.1.8 端到端（默认跳过，需 build/wake-lan.flag + 局域网测试宿主，宿主 profile 里装了 companion 插件 1.0.9）：
 * 经移动端插件 extension/data 调扩展包的唤醒接口（GET 状态、POST 唤醒），结果写到 build/wake-lan.out。
 * flag 内容为期望的 role（plugin / waker），空 = 不检查。
 */
class WakeLanTest {
    @Test fun wakeLan() = runBlocking {
        val flag = LiveGate.lanHost("wake-lan.flag")
        val dir = LiveGate.buildDir
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(dir, "lan-identity.json").readText())
        val session = DshJson.decodeFromString(HostSession.serializer(), File(dir, "lan-session.json").readText())
        val client = ApiClient(session, identity, onSessionChanged = { File(dir, "lan-session.json").writeText(DshJson.encodeToString(HostSession.serializer(), it)) })
        val api = DshApi(client)
        val out = StringBuilder()
        val info = CompanionWake.info(api)
        out.appendLine("GET  $info")
        val t0 = System.currentTimeMillis()
        val w = CompanionWake.wake(api)
        out.appendLine("POST $w (+${System.currentTimeMillis() - t0}ms)")
        out.appendLine(w.summary())
        File(dir, "wake-lan.out").writeText(out.toString())
        println(out)
        assertTrue("唤醒接口应可用：$info", info.available)
        val want = flag.readText().trim()
        if (want.isNotBlank()) assertTrue("role=${info.role}", info.role == want || w.role == want)
        assertTrue("唤醒后 hub 应在线：$w", w.hubUp)
    }
}
