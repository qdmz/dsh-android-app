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
            val r = try { "PASS $name ${block()}" } catch (e: Throwable) { ok = false; "FAIL $name ${e.javaClass.simpleName}: ${e.message}" + (e.cause?.let { c -> " / cause ${c.javaClass.simpleName}: ${c.message}" } ?: "") }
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
        step("key-store") {
            // 本机主密钥：Windows 上由 DPAPI（当前用户）保护、不留明文 secure.key；Linux 保持 secure.key（0600）
            val sch = DeskCrypto.scheme
            if (DeskPaths.isWindows) {
                if (!sch.startsWith("dpapi")) throw IllegalStateException(sch)
                if (!File(DeskPaths.home, DeskKeyStore.WRAPPED).isFile || File(DeskPaths.home, DeskKeyStore.PLAIN).exists()) throw IllegalStateException("files")
                // 迁移：旧明文密钥 → DPAPI，数据仍可解
                val d = File(tmp, "mig").apply { mkdirs() }
                val old = ByteArray(32) { it.toByte() }
                File(d, DeskKeyStore.PLAIN).writeBytes(old)
                val m = DeskKeyStore.load(d, DeskKeyStore.Dpapi)
                if (m.note != "migrated" || !m.key.contentEquals(old) || File(d, DeskKeyStore.PLAIN).exists()) throw IllegalStateException("migrate ${m.note}")
                val back = DeskKeyStore.load(d, DeskKeyStore.Dpapi, rollback = true)
                if (!back.key.contentEquals(old) || !File(d, DeskKeyStore.PLAIN).isFile || File(d, DeskKeyStore.WRAPPED).exists()) throw IllegalStateException("rollback")
            } else if (!sch.startsWith("file")) throw IllegalStateException(sch)
            sch
        }
        step("image-compress") {
            // 聊天图片发送前压缩：大图 → 长边 2048 JPEG；透明 PNG 保留透明；WebP 可读
            val big = java.awt.image.BufferedImage(4000, 3000, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = big.createGraphics(); g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color.RED, 4000f, 3000f, java.awt.Color.BLUE); g.fillRect(0, 0, 4000, 3000); g.dispose()
            val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(big, "png", it) }.toByteArray()
            // 渐变图 PNG ≤ 1.5 MB 原样发送；按非内联格式（bmp）强制走压缩路径
            val r = DeskImage.prepare(png, "image/bmp")
            // 4000 像素先按 2 下采样到 2000（与安卓 inSampleSize 一致），不再放大
            if (r.mime != "image/jpeg" || r.width != 2000 || r.height != 1500 || r.bytes.size > DeskImage.INLINE_MAX) throw IllegalStateException("${r.mime} ${r.width}x${r.height} ${r.bytes.size}")
            val alpha = java.awt.image.BufferedImage(3000, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val a = DeskImage.prepare(java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(alpha, "png", it) }.toByteArray().let { it + ByteArray(0) }, "image/bmp")
            if (a.mime != "image/png") throw IllegalStateException("alpha ${a.mime}")
            if (!javax.imageio.ImageIO.getImageReadersByFormatName("webp").hasNext()) throw IllegalStateException("no webp reader")
            "${r.bytes.size}B"
        }
        step("vosk") {
            // 本机语音识别：JNA 可用、本平台有固定校验值的引擎与模型可下（不联网、不加载原生库）
            com.sun.jna.Native.POINTER_SIZE
            val arch = System.getProperty("os.arch").orEmpty().lowercase()
            val p = DeskVosk.platform ?: if (arch == "amd64" || arch == "x86_64") throw IllegalStateException("platform unsupported") else return@step "unsupported $arch (UI says so)"
            if (DeskVosk.NATIVE_FILES[p] == null || DeskVosk.MODELS.size != 2) throw IllegalStateException("pins")
            "$p jna:${com.sun.jna.Native.VERSION}"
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
