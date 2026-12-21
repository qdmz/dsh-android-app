package com.qdmz.dsh.ui.screens


import com.qdmz.dsh.ui.L
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.str
import com.qdmz.dsh.ui.components.formatBytes
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val INLINE_IMAGE_MAX = 1_500_000

fun queryName(ctx: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    var size = -1L
    try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    } catch (_: Exception) {}
    return name to size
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
            var bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            var mediaType = if (mime in listOf("image/png", "image/jpeg", "image/webp", "image/gif")) mime else "image/jpeg"
            if (bytes.size > INLINE_IMAGE_MAX || mediaType != mime) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    val scale = minOf(1f, 2048f / maxOf(bmp.width, bmp.height))
                    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    bytes = out.toByteArray(); mediaType = "image/jpeg"
                }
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
    toast(ctx, L.t("已保存到 下载/DSH/$fileName（${formatBytes(r.bytes.size.toLong())}）", "Saved to Download/DSH/$fileName (${formatBytes(r.bytes.size.toLong())})"))
}

fun saveToDownloads(ctx: Context, fileName: String, bytes: ByteArray, mime: String) {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DSH")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException(L.t("无法写入下载目录", "Can't write to the Download folder"))
        (ctx.contentResolver.openOutputStream(uri) ?: throw IllegalStateException(L.t("无法写入下载目录", "Can't write to the Download folder"))).use { it.write(bytes) }
    } else {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw IllegalStateException(L.t("无法写入下载目录", "Can't write to the Download folder"))
        java.io.File(dir, fileName).writeBytes(bytes)
    }
}
