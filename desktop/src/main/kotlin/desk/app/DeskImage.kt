package com.qdmz.dsh.desktop

import com.qdmz.dsh.ui.L
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

// 聊天图片发送前处理（0.5.1），与安卓 ChatAttachments.prepareAttachment 同一套上限：
// - PNG / JPEG / WebP / GIF 且 ≤ 1.5 MB：原样内联（不重编码）——但 JPEG 带 EXIF 旋转（方向 ≠ 1）时例外，见下；
// - 其它情况：解码时按 2 的幂次下采样到长边 ≤ 3072（对应安卓 inSampleSize），再缩放到长边 ≤ 2048，JPEG 质量 85；
// - 桌面额外：按 EXIF 方向把像素转正（安卓 BitmapFactory 不转，桌面不改安卓行为）；
//   有透明像素的图先试 PNG（保留透明），PNG 超过 1.5 MB 才铺白底转 JPEG（安卓转 JPEG 时透明处会变黑）；
//   重编码输出不带 EXIF（顺带去掉 GPS 等元数据）。
// 粘贴（剪贴板图片）、拖放、「图片」按钮选文件都经 ChatAttachmentsDesk.prepareAttachment 走到这里。
object DeskImage {
    const val INLINE_MAX = 1_500_000
    const val MAX_EDGE = 2048
    const val DECODE_EDGE = 3072
    const val JPEG_QUALITY = 0.85f
    val INLINE_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")

    data class Out(val bytes: ByteArray, val mime: String, val reencoded: Boolean, val width: Int = 0, val height: Int = 0)

    fun mimeOf(name: String, probed: String?): String {
        val p = probed?.lowercase()
        if (p != null && p.startsWith("image/")) return if (p == "image/jpg" || p == "image/pjpeg") "image/jpeg" else p
        return when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg", "jfif" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "tif", "tiff" -> "image/tiff"
            else -> probed ?: "application/octet-stream"
        }
    }

    fun sample(width: Int, height: Int): Int {
        var s = 1
        while (maxOf(width, height) > DECODE_EDGE.toLong() * s) s *= 2
        return s
    }

    fun prepare(bytes: ByteArray, mime: String): Out {
        val o = if (mime == "image/jpeg") exifOrientation(bytes) else 1
        if (mime in INLINE_TYPES && bytes.size <= INLINE_MAX && o == 1) return Out(bytes, mime, false)
        val decoded = decode(bytes) ?: throw IOException(L.t("无法解码图片", "Cannot decode image"))
        val scaled = scale(decoded, MAX_EDGE)
        val img = orient(scaled, o)
        if (hasTransparency(img)) {
            val png = encodePng(img)
            if (png.size <= INLINE_MAX) return Out(png, "image/png", true, img.width, img.height)
        }
        return Out(encodeJpeg(flatten(img)), "image/jpeg", true, img.width, img.height)
    }

    // 带下采样的解码（大图不整张读进内存）。GIF 只取第一帧（与安卓一致）。
    fun decode(bytes: ByteArray): BufferedImage? {
        ImageIO.createImageInputStream(java.io.ByteArrayInputStream(bytes)).use { iis ->
            iis ?: return null
            val readers = ImageIO.getImageReaders(iis)
            if (!readers.hasNext()) return null
            val r = readers.next()
            try {
                r.setInput(iis, true, true)
                val w = r.getWidth(0); val h = r.getHeight(0)
                val p = r.defaultReadParam
                val s = sample(w, h)
                if (s > 1) p.setSourceSubsampling(s, s, 0, 0)
                return r.read(0, p)
            } finally { r.dispose() }
        }
    }

    fun scale(src: BufferedImage, maxEdge: Int): BufferedImage {
        val alpha = src.colorModel.hasAlpha()
        val type = if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        var cur = src
        var w = src.width; var h = src.height
        val scale = minOf(1.0, maxEdge.toDouble() / maxOf(w, h))
        val tw = (w * scale).toInt().coerceAtLeast(1); val th = (h * scale).toInt().coerceAtLeast(1)
        if (tw == w && th == h && (src.type == type)) return src
        // 缩小超过一半时逐级减半再缩，避免双线性一次缩太多产生锯齿
        do {
            w = if (w / 2 >= tw) w / 2 else tw
            h = if (h / 2 >= th) h / 2 else th
            val next = BufferedImage(w, h, type)
            val g = next.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(cur, 0, 0, w, h, null)
            g.dispose()
            cur = next
        } while (w != tw || h != th)
        return cur
    }

    fun hasTransparency(img: BufferedImage): Boolean {
        if (!img.colorModel.hasAlpha()) return false
        val row = IntArray(img.width)
        for (y in 0 until img.height) {
            img.getRGB(0, y, img.width, 1, row, 0, img.width)
            for (p in row) if ((p ushr 24) != 0xff) return true
        }
        return false
    }

    fun flatten(img: BufferedImage): BufferedImage {
        if (!img.colorModel.hasAlpha() && img.type == BufferedImage.TYPE_INT_RGB) return img
        val out = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.color = java.awt.Color.WHITE; g.fillRect(0, 0, img.width, img.height)
        g.drawImage(img, 0, 0, null); g.dispose()
        return out
    }

    fun encodeJpeg(img: BufferedImage, quality: Float = JPEG_QUALITY): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
            ImageIO.createImageOutputStream(out).use { ios -> writer.output = ios; writer.write(null, IIOImage(img, null, null), param) }
        } finally { writer.dispose() }
        return out.toByteArray()
    }

    fun encodePng(img: BufferedImage): ByteArray {
        val out = ByteArrayOutputStream()
        if (!ImageIO.write(img, "png", out)) throw IOException("png writer")
        return out.toByteArray()
    }

    // EXIF 方向（0x0112），没有或读不出时 1。只看 JPEG 的 APP1 Exif 段。
    fun exifOrientation(b: ByteArray): Int {
        try {
            if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return 1
            var i = 2
            while (i + 4 <= b.size) {
                if (b[i] != 0xFF.toByte()) return 1
                val marker = b[i + 1].toInt() and 0xff
                if (marker == 0xD8 || marker in 0xD0..0xD7 || marker == 0x01) { i += 2; continue }
                if (marker == 0xDA || marker == 0xD9) return 1
                val len = ((b[i + 2].toInt() and 0xff) shl 8) or (b[i + 3].toInt() and 0xff)
                if (len < 2) return 1
                val seg = i + 4
                if (marker == 0xE1 && seg + 14 <= b.size && String(b, seg, 4, Charsets.ISO_8859_1) == "Exif" && b[seg + 4].toInt() == 0 && b[seg + 5].toInt() == 0) {
                    val t = seg + 6
                    val le = b[t] == 'I'.code.toByte()
                    fun u16(o: Int): Int = if (le) (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) else ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff)
                    fun u32(o: Int): Long = if (le) (u16(o).toLong() or (u16(o + 2).toLong() shl 16)) else ((u16(o).toLong() shl 16) or u16(o + 2).toLong())
                    if (u16(t + 2) != 42) return 1
                    val ifd = t + u32(t + 4).toInt()
                    if (ifd + 2 > b.size) return 1
                    val n = u16(ifd)
                    for (k in 0 until n) {
                        val e = ifd + 2 + k * 12
                        if (e + 12 > b.size) return 1
                        if (u16(e) == 0x0112) { val v = u16(e + 8); return if (v in 1..8) v else 1 }
                    }
                    return 1
                }
                i = seg + len - 2
            }
        } catch (_: Exception) {}
        return 1
    }

    // 按 EXIF 方向把像素转正（1 原样；2 水平翻转；3 转 180°；4 垂直翻转；5 转置；6 顺时针 90°；7 反转置；8 逆时针 90°）。
    fun orient(src: BufferedImage, o: Int): BufferedImage {
        if (o !in 2..8) return src
        val w = src.width; val h = src.height
        val swap = o >= 5
        val dw = if (swap) h else w; val dh = if (swap) w else h
        val out = BufferedImage(dw, dh, if (src.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val px = src.getRGB(0, 0, w, h, null, 0, w)
        val dst = IntArray(dw * dh)
        for (y in 0 until h) for (x in 0 until w) {
            val (nx, ny) = when (o) {
                2 -> (w - 1 - x) to y
                3 -> (w - 1 - x) to (h - 1 - y)
                4 -> x to (h - 1 - y)
                5 -> y to x
                6 -> (h - 1 - y) to x
                7 -> (h - 1 - y) to (w - 1 - x)
                else -> y to (w - 1 - x)
            }
            dst[ny * dw + nx] = px[y * w + x]
        }
        out.setRGB(0, 0, dw, dh, dst, 0, dw)
        return out
    }
}
