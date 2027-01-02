package com.qdmz.dsh.desktop

import com.qdmz.dsh.ui.L
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

// 按需组件的通用下载器（0.5.1 起本机语音识别用；内嵌浏览器 DeskCef 仍用自己那份同样逻辑的实现）：
// - 依次试每个源，支持断点续传（.part 文件 + Range）；
// - 大小与 SHA-256 固定，任何源给的文件不一致都丢弃；网络中断时保留 .part，下一个源接着续传。
object DeskFetch {
    fun interface Progress { fun on(done: Long, total: Long, source: String) }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val buf = ByteArray(1 shl 16); while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(f: File, size: Long, sha: String) {
        if (f.length() != size) throw IllegalStateException(L.t("文件大小不对（${f.length()} ≠ $size）", "Size mismatch (${f.length()} ≠ $size)"))
        if (sha256(f) != sha) throw IllegalStateException(L.t("校验失败（SHA-256 不一致）", "Checksum mismatch (SHA-256)"))
    }

    // 返回校验通过的 part 文件（调用方用完自己删）。全部源失败时抛出，消息里列出每个源的失败原因。
    fun download(sources: List<Pair<String, String>>, part: File, size: Long, sha: String, progress: Progress): File {
        part.parentFile?.mkdirs()
        if (part.length() == size) {
            try { verify(part, size, sha); return part } catch (_: Exception) { part.delete() }
        }
        val errors = mutableListOf<String>()
        for ((name, url) in sources) {
            try {
                progress.on(part.length().coerceAtMost(size), size, name)
                fetch(url, part, size, name, progress)
                verify(part, size, sha)
                return part
            } catch (e: Exception) {
                errors += "$name: ${e.message ?: e.javaClass.simpleName}"
                if (part.length() >= size || e.message?.contains("SHA-256") == true) part.delete()
            }
        }
        throw IllegalStateException(errors.joinToString("；"))
    }

    private fun fetch(url: String, part: File, size: Long, name: String, progress: Progress) {
        var redirects = 0
        var u = url
        while (true) {
            val have = part.length()
            if (have >= size) return
            val c = URI(u).toURL().openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "DSH-Desktop")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code in 300..399 && redirects++ < 6) { u = URI(u).resolve(c.getHeaderField("Location")).toString(); c.disconnect(); continue }
            val append = code == 206
            if (code != 200 && code != 206) { c.disconnect(); throw IllegalStateException("HTTP $code") }
            RandomAccessFile(part, "rw").use { raf ->
                if (append) raf.seek(have) else raf.setLength(0)
                var done = if (append) have else 0L
                c.inputStream.use { i ->
                    val buf = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        raf.write(buf, 0, n); done += n
                        if (done > size) throw IllegalStateException("too large")
                        val now = System.currentTimeMillis()
                        if (now - last > 200) { last = now; progress.on(done, size, name) }
                    }
                }
                progress.on(done, size, name)
                if (done < size) throw IllegalStateException(L.t("连接中断", "Connection dropped"))
            }
            return
        }
    }
}
