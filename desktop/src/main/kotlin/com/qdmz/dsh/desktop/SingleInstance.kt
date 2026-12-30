package com.qdmz.dsh.desktop

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * 单实例：第一个实例在 127.0.0.1 随机端口监听，端口写到数据目录 instance.port；
 * 之后再启动时连上去发 show（可带 dshpair:// 邀请），原窗口调到前台，新进程退出。
 * 关窗留在托盘、但桌面环境看不到托盘图标时，用户再点一次图标也能找回窗口。
 */
object SingleInstance {
    private const val MAGIC = "DSH-DESKTOP-1"

    /** 已有实例时把参数转交过去并返回 true（调用方应退出）。 */
    fun forwardToRunning(args: Array<String>): Boolean {
        val f = File(DeskPaths.home, "instance.port")
        val port = f.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: return false
        return try {
            Socket(InetAddress.getLoopbackAddress(), port).use { s ->
                s.soTimeout = 2000
                val w = s.getOutputStream().bufferedWriter()
                w.write(MAGIC + "\n" + (args.firstOrNull { it.startsWith("dshpair://") } ?: "show") + "\n"); w.flush()
                s.getInputStream().bufferedReader().readLine() == "ok"
            }
        } catch (_: Exception) { false }
    }

    fun listen(onMessage: (String) -> Unit) {
        val server = try { ServerSocket(0, 4, InetAddress.getLoopbackAddress()) } catch (_: Exception) { return }
        val f = File(DeskPaths.home, "instance.port")
        f.writeText(server.localPort.toString()); DeskPaths.restrict(f, false)
        Thread {
            while (true) {
                try {
                    server.accept().use { s ->
                        s.soTimeout = 2000
                        val r = s.getInputStream().bufferedReader()
                        if (r.readLine() != MAGIC) return@use
                        val msg = r.readLine() ?: "show"
                        s.getOutputStream().write("ok\n".toByteArray())
                        javax.swing.SwingUtilities.invokeLater { onMessage(msg) }
                    }
                } catch (_: Exception) {}
            }
        }.apply { isDaemon = true; name = "dsh-single-instance" }.start()
    }
}
