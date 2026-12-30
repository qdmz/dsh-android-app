package com.qdmz.dsh.desktop

import com.qdmz.dsh.ui.L
import java.awt.GraphicsEnvironment
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.File

/** 二维码识别（zxing）：从图片文件或屏幕截图里找 QR 码。 */
object DeskQr {
    fun decode(img: BufferedImage): String? {
        val hints = mapOf(
            com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE),
            com.google.zxing.DecodeHintType.TRY_HARDER to true,
            com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        // 大图先缩到长边 ≤ 2048，屏幕截图里的二维码通常足够大
        val src = if (maxOf(img.width, img.height) > 2600) {
            val s = 2048.0 / maxOf(img.width, img.height)
            val o = BufferedImage((img.width * s).toInt(), (img.height * s).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = o.createGraphics(); g.drawImage(img, 0, 0, o.width, o.height, null); g.dispose(); o
        } else img
        for (candidate in listOf(img, src).distinct()) {
            val lum0 = com.google.zxing.client.j2se.BufferedImageLuminanceSource(candidate)
            for (invert in listOf(false, true)) {
                val lum = if (invert) lum0.invert() else lum0
                try {
                    return com.google.zxing.MultiFormatReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(lum)), hints).text
                } catch (_: com.google.zxing.NotFoundException) {
                } catch (_: Exception) {}
            }
        }
        return null
    }

    fun decodeFile(f: File): String? = try { javax.imageio.ImageIO.read(f)?.let(::decode) } catch (_: Exception) { null }

    /** 截取所有屏幕找二维码；在后台线程跑，回调回到界面线程。 */
    fun scanScreen(cb: (String?) -> Unit) {
        Thread {
            var found: String? = null
            try {
                val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
                for (dev in ge.screenDevices) {
                    val shot = Robot(dev).createScreenCapture(dev.defaultConfiguration.bounds)
                    found = decode(shot)
                    if (found != null) break
                }
            } catch (_: Exception) {}
            val r = found
            javax.swing.SwingUtilities.invokeLater {
                if (r == null) DeskShell.toast(L.t("屏幕上没找到二维码：请把配对二维码显示在屏幕上再试，或用「从图片识别」/ 粘贴邀请文本",
                    "No QR code found on screen: show the pairing QR code and retry, or use \"From image\" / paste the invite text"))
                cb(r)
            }
        }.apply { isDaemon = true }.start()
    }
}
