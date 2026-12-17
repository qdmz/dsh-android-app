package com.qdmz.dsh.core

import org.junit.Assume.assumeTrue
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * 端到端 / 真宿主测试的统一门槛（CI 与普通本地 `gradle test` 全部跳过，只在显式开启且目标在线时才跑）：
 * - 局域网测试宿主（lan-session.json）：需要 build/<flag>，且会话里的 lan 地址此刻能连上；连不上则跳过并说明，
 *   不会因为上次联调遗留的 flag 文件而失败。
 * - 经中转的真宿主（live-session.json）：除 flag/会话外还要环境变量 DSH_LIVE=1，避免本地跑测试时意外连到用户的中转。
 * - 本机 companion：build/companion.flag 写 base URL，且该端口能连上。
 */
object LiveGate {
    val buildDir: File = File(System.getProperty("user.dir"), "build")

    /** TCP 端口可连（1.5 秒）。 */
    fun reachable(url: String): Boolean = try {
        val u = URI(url)
        val port = if (u.port > 0) u.port else if (u.scheme == "https") 443 else 80
        Socket().use { it.connect(InetSocketAddress(u.host, port), 1500); true }
    } catch (_: Exception) { false }

    /** 局域网测试宿主：flag 存在 + lan-session.json 存在且其候选地址至少一个在线。返回 flag 文件。 */
    fun lanHost(flagName: String, needSession: Boolean = true): File {
        val flag = File(buildDir, flagName)
        assumeTrue("跳过：没有 build/$flagName（端到端测试需显式开启）", flag.exists())
        val sf = File(buildDir, "lan-session.json")
        if (!needSession && !sf.exists()) return flag
        assumeTrue("跳过：没有 build/lan-session.json", sf.exists())
        val s = DshJson.decodeFromString(HostSession.serializer(), sf.readText())
        assumeTrue("跳过：只接受本机/局域网测试宿主，不连中转", s.candidates.isNotEmpty() && s.candidates.all { it.kind == "lan" })
        assumeTrue("跳过：测试宿主 ${s.candidates.map { it.url }} 不在线", s.candidates.any { reachable(it.url) })
        return flag
    }

    /** 经中转的真宿主：必须 DSH_LIVE=1 显式开启。 */
    fun liveRelay(): Unit = assumeTrue("跳过：真宿主联调需 DSH_LIVE=1", System.getenv("DSH_LIVE") == "1")

    /** 本机 companion hub：flag 内容为 base URL，且在线。 */
    fun companion(): String {
        val flag = File(buildDir, "companion.flag")
        assumeTrue("跳过：没有 build/companion.flag", flag.exists())
        val base = flag.readText().trim()
        assumeTrue("跳过：companion $base 不在线", reachable(base))
        return base
    }
}
