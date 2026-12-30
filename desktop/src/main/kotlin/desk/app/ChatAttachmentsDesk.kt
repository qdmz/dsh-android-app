package com.qdmz.dsh.ui.screens


import com.qdmz.dsh.ui.L
import android.content.Context
import android.net.Uri
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.str
import com.qdmz.dsh.ui.components.formatBytes
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val INLINE_IMAGE_MAX = 1_500_000

/** 文件提供者可能不报告大小或报告错误，最多读上限加一字节。 */
internal fun readInlineImage(stream: java.io.InputStream): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (out.size() <= INLINE_IMAGE_MAX) {
        val count = stream.read(buf, 0, minOf(buf.size, INLINE_IMAGE_MAX + 1 - out.size()))
        if (count < 0) return if (out.size() > 0) out.toByteArray() else null
        if (count == 0) return null
        out.write(buf, 0, count)
    }
    return null
}

/** 解码前以 2 的幂次下采样，长边不超过 3072，再缩放到发送尺寸。 */
internal fun imageSample(width: Int, height: Int): Int {
    var sample = 1
    while (maxOf(width, height) > 3072L * sample) sample *= 2
    return sample
}

fun queryName(ctx: Context, uri: Uri): Pair<String, Long> {
    val f = uri.toFile()
    if (f != null) return f.name to (if (f.exists()) f.length() else -1L)
    return (uri.lastPathSegment?.substringAfterLast('/') ?: "file") to -1L
}

/**
 * 准备一个附件：
 *  - 图片：≤1.5MB 直接内联 base64（宿主 session/send 原生形状），更大的先压一遍，仍大就走分片上传换 uploadId；
 *  - 其它文件：分片上传到宿主收件箱（v3 二进制分片优先），发送时写成 @路径 提及。
 */
suspend fun prepareAttachment(ctx: Context, api: DshApi, uri: Uri, asImage: Boolean, sessionId: String?, progress: (String) -> Unit): Outgoing =
    withContext(Dispatchers.IO) {
        val (name, size0) = queryName(ctx, uri)
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        val id = System.nanoTime().toString()
        if (asImage && mime.startsWith("image/")) {
            fun openImage() = ctx.contentResolver.openInputStream(uri)
                ?: throw java.io.IOException(L.t("无法打开图片", "Cannot open image"))
            val original = if (mime in listOf("image/png", "image/jpeg", "image/webp", "image/gif") && size0 <= INLINE_IMAGE_MAX) {
                openImage().use { readInlineImage(it) }
            } else null
            val mediaType = if (original != null) mime else "image/jpeg"
            val bytes = original ?: run {
                val img = openImage().use { javax.imageio.ImageIO.read(it) } ?: throw java.io.IOException(L.t("无法解码图片", "Cannot decode image"))
                val scale = minOf(1.0, 2048.0 / maxOf(img.width, img.height))
                val w = (img.width * scale).toInt().coerceAtLeast(1); val h = (img.height * scale).toInt().coerceAtLeast(1)
                val rgb = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                val g = rgb.createGraphics()
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.color = java.awt.Color.WHITE; g.fillRect(0, 0, w, h)
                g.drawImage(img, 0, 0, w, h, null); g.dispose()
                val out = ByteArrayOutputStream()
                val writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next()
                val param = writer.defaultWriteParam.apply { compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.85f }
                javax.imageio.ImageIO.createImageOutputStream(out).use { ios -> writer.output = ios; writer.write(null, javax.imageio.IIOImage(rgb, null, null), param) }
                writer.dispose()
                out.toByteArray()
            }
            val preview = bytes.takeIf { it.size < 4_000_000 }
            if (bytes.size <= INLINE_IMAGE_MAX) {
                return@withContext Outgoing(id, name, mediaType, bytes.size.toLong(), base64 = java.util.Base64.getEncoder().encodeToString(bytes), preview = preview)
            }
            val r = api.upload(name, bytes.size.toLong(), { off, len -> bytes.copyOfRange(off.toInt(), off.toInt() + len) }, null, sessionId) {
                progress(L.t("上传 ${formatBytes(it)}/${formatBytes(bytes.size.toLong())}", "Uploading ${formatBytes(it)}/${formatBytes(bytes.size.toLong())}"))
            }
            return@withContext Outgoing(id, name, mediaType, bytes.size.toLong(), uploadId = r.str("uploadId"), preview = preview)
        }
        // 普通文件：流式按偏移读
        val size = if (size0 >= 0) size0 else ctx.contentResolver.openInputStream(uri)!!.use { s -> var n = 0L; val buf = ByteArray(65536); while (true) { val k = s.read(buf); if (k < 0) break; n += k }; n }
        var stream = ctx.contentResolver.openInputStream(uri)!!
        var pos = 0L
        try {
            val r = api.upload(name, size, { off, len ->
                if (off != pos) { stream.close(); stream = ctx.contentResolver.openInputStream(uri)!!; stream.skip(off); pos = off }
                val buf = ByteArray(len); var got = 0
                while (got < len) { val k = stream.read(buf, got, len - got); if (k < 0) break; got += k }
                pos += got
                if (got == len) buf else buf.copyOf(got)
            }, null, sessionId) { progress(L.t("上传 ${name.take(16)} ${formatBytes(it)}/${formatBytes(size)}", "Uploading ${name.take(16)} ${formatBytes(it)}/${formatBytes(size)}")) }
            Outgoing(id, r.str("name").ifBlank { name }, mime, r.long("bytes", size), hostPath = r.str("path"))
        } finally { stream.close() }
    }

/** 导出会话日志（ZIP）到「下载/DSH」目录。 */
suspend fun exportLog(ctx: Context, api: DshApi, sessionId: String) {
    val r = api.sessionLog(sessionId)
    val fileName = r.fileName.ifBlank { "dsh-session-${sessionId.takeLast(8)}.zip" }
    withContext(Dispatchers.IO) { saveToDownloads(ctx, fileName, r.bytes, r.mediaType.ifBlank { "application/zip" }) }
    toast(ctx, L.t("已保存到 下载/DSH/$fileName（${formatBytes(r.bytes.size.toLong())}）", "Saved to Downloads/DSH/$fileName (${formatBytes(r.bytes.size.toLong())})"))
}

/** 桌面版：保存到 ~/Downloads/DSH（与安卓「下载/DSH」对应），同名文件自动加序号。 */
fun saveToDownloads(ctx: Context, fileName: String, bytes: ByteArray, mime: String) {
    val dir = com.qdmz.dsh.desktop.DeskPaths.downloads
    val safe = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "dsh-file" }
    var f = java.io.File(dir, safe)
    var n = 1
    while (f.exists()) { val base = safe.substringBeforeLast('.'); val ext = safe.substringAfterLast('.', ""); f = java.io.File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"); n++ }
    f.writeBytes(bytes)
    com.qdmz.dsh.desktop.DeskShell.lastSaved = f
}
