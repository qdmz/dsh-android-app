package com.qdmz.dsh.desktop

import android.content.DesktopContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import com.qdmz.dsh.core.SelfTest
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.LocalVault
import com.qdmz.dsh.ui.DshRoot
import com.qdmz.dsh.ui.L
import java.io.File

/**
 * 打包后自检（CI 用）：DSH-Desktop --self-test <输出文件>
 * 在打好的安装包 / 便携目录里直接跑：加密协议向量、本机加密存储读写、二维码编解码、离屏渲染一帧主界面（验证 Skia 原生库与精简 JRE 模块齐全）。
 * 全部通过退出码 0，否则 1；结果写到输出文件（Windows GUI 程序没有控制台输出）。
 */
object DeskSelfTest {
    fun run(out: File?): Int {
        System.setProperty("java.awt.headless", "true")
        val lines = mutableListOf<String>()
        var ok = true
        fun step(name: String, block: () -> String) {
            val r = try { "PASS $name ${block()}" } catch (e: Throwable) { ok = false; "FAIL $name ${e.javaClass.simpleName}: ${e.message}" }
            lines += r
        }
        val tmp = File(System.getProperty("java.io.tmpdir"), "dsh-desktop-selftest-" + System.nanoTime())
        System.setProperty("dsh.desktop.home", tmp.absolutePath)
        step("runtime") { System.getProperty("java.version") + " " + System.getProperty("os.name") + " " + System.getProperty("os.arch") }
        step("layers") {
            val t = System.getProperty("compose.layers.type")
            if (t != "WINDOW" && System.getenv("DSH_LAYERS") == null) throw IllegalStateException("compose.layers.type=$t")
            t ?: "unset"
        }
        step("flavor-text") {
            val zh = com.qdmz.dsh.AppFlavor.text("这台手机的凭据；从旧手机导入")
            val en = com.qdmz.dsh.AppFlavor.text("Tested from the phone; microphone; phone number")
            if (zh != "本机的凭据；从旧手机导入" || en != "Tested from this device; microphone; phone number") throw IllegalStateException("$zh | $en")
            "ok"
        }
        step("crypto-vectors") {
            val r = SelfTest.run()
            val bad = r.filter { !it.ok }
            if (bad.isNotEmpty()) throw IllegalStateException(bad.joinToString { it.name + ": " + it.detail })
            "${r.size} ok"
        }
        step("secure-store") {
            AppState.init(DesktopContext); LocalVault.init(DesktopContext); L.init(DesktopContext)
            val id = AppState.store.identity()
            val again = com.qdmz.dsh.data.Store(DesktopContext).identity()
            if (id.deviceKey != again.deviceKey) throw IllegalStateException("identity mismatch")
            val enc = File(DeskPaths.home, "prefs/dsh_secure.enc")
            if (!enc.exists() || enc.readBytes().decodeToString(throwOnInvalidSequence = false).contains(id.deviceKey)) throw IllegalStateException("not encrypted")
            DeskPaths.home.absolutePath
        }
        step("qr") {
            val text = "dshpair://v1?data=selftest"
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 300, 300)
            val img = com.google.zxing.client.j2se.MatrixToImageWriter.toBufferedImage(m)
            val back = DeskQr.decode(img)
            if (back != text) throw IllegalStateException("decoded=$back")
            "ok"
        }
        step("ext-server") {
            val d = File(tmp, "ext").apply { mkdirs() }
            File(d, "index.html").writeText("<html><head></head><body>ok</body></html>")
            val url = DeskExtServer.open("selftest", d, "light", emptyMap())
            val body = java.net.URL(url).readText()
            DeskExtServer.stopAll()
            if (!body.contains("ReactNativeWebView")) throw IllegalStateException("bridge not injected")
            url.substringBefore("/index")
        }
        step("jcef") {
            // 内嵌浏览器：JCEF Java 部分在包里、版本与固定校验值一致、本平台有组件可下、路由代理能起
            val tag = me.friwi.jcefmaven.CefBuildInfo.fromClasspath().releaseTag
            if (tag != DeskCef.TAG) throw IllegalStateException("jcefmaven tag $tag != ${DeskCef.TAG}")
            Class.forName("org.cef.CefApp")
            val p = DeskCef.platform ?: throw IllegalStateException("platform unsupported")
            if (DeskCef.PINS[p] == null) throw IllegalStateException("no pin for $p")
            "$p router:${DeskWebRouter.port}"
        }
        step("local-files") {
            // 本地文件页的读写（桌面实现）：根目录、建 / 列 / 读 / 改名 / 删
            val ctx = DesktopContext
            val roots = com.qdmz.dsh.ui.screens.localRoots(ctx)
            if (roots.isEmpty()) throw IllegalStateException("no roots")
            val dir = com.qdmz.dsh.ui.screens.localNodeForFile(File(tmp, "lf").apply { mkdirs() })
            kotlinx.coroutines.runBlocking {
                val f = com.qdmz.dsh.ui.screens.createLocalFile(ctx, dir, "a.txt", "你好 desktop")
                com.qdmz.dsh.ui.screens.createLocalDir(ctx, dir, "sub")
                val kids = com.qdmz.dsh.ui.screens.listLocalChildren(ctx, dir)
                if (kids.map { it.name } != listOf("sub", "a.txt")) throw IllegalStateException("list=" + kids.map { it.name })
                val text = com.qdmz.dsh.ui.screens.readLocalBytes(ctx, f, 1024).decodeToString()
                if (text != "你好 desktop") throw IllegalStateException("read=$text")
                com.qdmz.dsh.ui.screens.renameLocalNode(ctx, f, "b.txt")
                val b = com.qdmz.dsh.ui.screens.localNodeForFile(File(dir.file, "b.txt"))
                com.qdmz.dsh.ui.screens.deleteLocalNode(ctx, b)
                if (com.qdmz.dsh.ui.screens.listLocalChildren(ctx, dir).map { it.name } != listOf("sub")) throw IllegalStateException("delete")
            }
            "${roots.size} roots"
        }
        step("render") {
            val scene = ImageComposeScene(1100, 760, Density(1f)) {
                CompositionLocalProvider(LocalConfiguration provides Configuration(1100, 760)) { DshRoot() }
            }
            var img = scene.render(0)
            repeat(5) { i -> img = scene.render((i + 1) * 100_000_000L) }
            scene.close()
            "${img.width}x${img.height}"
        }
        lines += if (ok) "RESULT OK" else "RESULT FAIL"
        val text = lines.joinToString("\n")
        println(text)
        out?.let { it.parentFile?.mkdirs(); it.writeText(text) }
        tmp.deleteRecursively()
        return if (ok) 0 else 1
    }
}
