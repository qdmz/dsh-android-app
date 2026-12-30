package android.graphics

import java.awt.image.BufferedImage
import java.io.InputStream

/** 桌面版 Bitmap：包一层 BufferedImage，只提供共享源码用到的部分。 */
class Bitmap(val image: BufferedImage) {
    val width: Int get() = image.width
    val height: Int get() = image.height
    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) { image.getRGB(x, y, w, h, pixels, offset, stride) }
    fun recycle() {}
    enum class CompressFormat { JPEG, PNG, WEBP }
    fun compress(format: CompressFormat, quality: Int, out: java.io.OutputStream): Boolean =
        javax.imageio.ImageIO.write(if (format == CompressFormat.PNG) image else toRgb(image), if (format == CompressFormat.PNG) "png" else "jpeg", out)

    companion object {
        fun createScaledBitmap(src: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src.image, 0, 0, w, h, null); g.dispose()
            return Bitmap(out)
        }
        private fun toRgb(i: BufferedImage): BufferedImage {
            if (i.type == BufferedImage.TYPE_INT_RGB) return i
            val o = BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_RGB)
            val g = o.createGraphics(); g.color = java.awt.Color.WHITE; g.fillRect(0, 0, i.width, i.height); g.drawImage(i, 0, 0, null); g.dispose()
            return o
        }
    }
}

object BitmapFactory {
    class Options { var inJustDecodeBounds = false; var inSampleSize = 1; var outWidth = 0; var outHeight = 0 }

    fun decodeStream(ins: InputStream?, pad: Any?, opts: Options?): Bitmap? {
        val img = try { ins?.let { javax.imageio.ImageIO.read(it) } } catch (_: Exception) { null } ?: return null
        if (opts != null) { opts.outWidth = img.width; opts.outHeight = img.height; if (opts.inJustDecodeBounds) return null }
        val s = (opts?.inSampleSize ?: 1).coerceAtLeast(1)
        val b = Bitmap(img)
        return if (s > 1) Bitmap.createScaledBitmap(b, (img.width / s).coerceAtLeast(1), (img.height / s).coerceAtLeast(1), true) else b
    }
    fun decodeStream(ins: InputStream?): Bitmap? = decodeStream(ins, null, null)
    fun decodeByteArray(data: ByteArray, off: Int, len: Int): Bitmap? = decodeStream(java.io.ByteArrayInputStream(data, off, len), null, null)
    fun decodeByteArray(data: ByteArray, off: Int, len: Int, opts: Options?): Bitmap? = decodeStream(java.io.ByteArrayInputStream(data, off, len), null, opts)
    fun decodeFile(path: String): Bitmap? = java.io.File(path).takeIf { it.exists() }?.inputStream()?.use { decodeStream(it, null, null) }
}
