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

private const val INLINE_IMAGE_MAX = com.qdmz.dsh.desktop.DeskImage.INLINE_MAX

/** 解码前以 2 的幂次下采样，长边不超过 3072，再缩放到发送尺寸（与安卓同名函数一致）。 */
internal fun imageSample(width: Int, height: Int): Int = com.qdmz.dsh.desktop.DeskImage.sample(width, height)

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
        val probed = ctx.contentResolver.getType(uri)
        // Windows 上 probeContentType 常认不出 .webp 等：按扩展名补
        val mime = if (asImage) com.qdmz.dsh.desktop.DeskImage.mimeOf(name, probed) else (probed ?: "application/octet-stream")
        val id = System.nanoTime().toString()
        if (asImage && mime.startsWith("image/")) {
            // 与安卓同一套上限（≤1.5 MB 原样内联；否则长边 ≤2048、JPEG 85），桌面另外转正 EXIF 方向、保留透明（见 DeskImage）
            val raw = (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException(L.t("无法打开图片", "Cannot open image"))).use { it.readBytes() }
            val prepared = com.qdmz.dsh.desktop.DeskImage.prepare(raw, mime)
            val mediaType = prepared.mime
            val bytes = prepared.bytes
            val outName = if (!prepared.reencoded) name else name.substringBeforeLast('.', name) + (if (mediaType == "image/png") ".png" else ".jpg")
            val preview = bytes.takeIf { it.size < 4_000_000 }
            if (bytes.size <= INLINE_IMAGE_MAX) {
                return@withContext Outgoing(id, outName, mediaType, bytes.size.toLong(), base64 = java.util.Base64.getEncoder().encodeToString(bytes), preview = preview)
            }
            val r = api.upload(outName, bytes.size.toLong(), { off, len -> bytes.copyOfRange(off.toInt(), off.toInt() + len) }, null, sessionId) {
                progress(L.t("上传 ${formatBytes(it)}/${formatBytes(bytes.size.toLong())}", "Uploading ${formatBytes(it)}/${formatBytes(bytes.size.toLong())}"))
            }
            return@withContext Outgoing(id, outName, mediaType, bytes.size.toLong(), uploadId = r.str("uploadId"), preview = preview)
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
