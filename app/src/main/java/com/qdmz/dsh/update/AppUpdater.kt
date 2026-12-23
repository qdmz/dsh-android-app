package com.qdmz.dsh.update


import com.qdmz.dsh.ui.L
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.qdmz.dsh.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * App 自更新（GitHub Releases）：
 *  1. 先问 api.github.com 的 releases/latest；失败时经镜像取 Release 附带的 latest.json
 *     （releases/latest/download/latest.json 会跳到最新一版的同名附件）。
 *  2. 比较版本号（tag vX.Y.Z 与 versionName；latest.json 里还有 versionCode）。
 *  3. 下载 .apk 到 cache/updates，按大小与 SHA-256 校验。校验值固定从 api.github.com
 *     的 Release 资产 digest 字段获取（v1.1.11）：镜像只用来下 APK 本体，
 *     绝不从第三方镜像取校验文件 / latest.json 里的 sha256，取不到校验值就中止安装。
 *  4. FileProvider + ACTION_VIEW 交给系统安装器（Android 8+ 先确认「安装未知应用」权限）。
 * 同一把签名密钥签的包才能覆盖安装。
 */
object AppUpdater {
    const val REPO = "qdmz/dsh-android-app"
    const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val LATEST_JSON = "https://github.com/$REPO/releases/latest/download/latest.json"

    /** 下载线路：auto = 先直连、慢或失败换镜像；direct；或某个镜像前缀。 */
    val MIRRORS = listOf("https://ghfast.top/", "https://gh-proxy.com/", "https://ghproxy.net/")

    data class Release(
        val tag: String, val versionName: String, val versionCode: Long, val notes: String, val htmlUrl: String,
        val apkName: String, val apkUrl: String, val apkSize: Long, val sha256: String?, val sha256Url: String?, val publishedAt: String,
    ) {
        val isNewer: Boolean get() = if (versionCode > 0) versionCode > BuildConfig.VERSION_CODE else compareVersions(versionName, BuildConfig.VERSION_NAME) > 0
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun open(url: String, connectMs: Int = 10_000, readMs: Int = 20_000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs; c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "DSH-Android/${BuildConfig.VERSION_NAME}")
        c.setRequestProperty("Accept", "application/vnd.github+json, application/json, */*")
        return c
    }

    private fun getText(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes().decodeToString() }
        } finally { c.disconnect() }
    }

    /** 查最新版本。mirror：null = 自动。 */
    suspend fun fetchLatest(mirror: String?): Release = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        if (mirror == null || mirror == "direct") {
            try { return@withContext parseApi(getText(API)) } catch (e: Exception) { errors += L.t("GitHub API：${e.message}", "GitHub API: ${e.message}") }
        }
        val prefixes = if (mirror == null) listOf("") + MIRRORS else if (mirror == "direct") listOf("") else listOf(mirror)
        for (p in prefixes) {
            try { return@withContext parseLatestJson(getText(p + LATEST_JSON)) } catch (e: Exception) { errors += L.t("${p.ifEmpty { "直连" }}：${e.message}", "${p.ifEmpty { "direct" }}: ${e.message}") }
        }
        throw IOException(L.t("查不到新版本信息（", "Couldn't get new version info (") + errors.joinToString(L.t("；", "; ")) + L.t("）", ")"))
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull ?: ""

    private fun parseApi(text: String): Release {
        val o = json.parseToJsonElement(text).jsonObject
        val tag = o.s("tag_name")
        val assets = o["assets"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        val apk = assets.firstOrNull { it.s("name").endsWith(".apk") } ?: throw IOException(L.t("这一版没有 APK 附件", "This release has no APK attached"))
        val apkName = apk.s("name")
        // SHA-256 只认 api.github.com 返回的资产 digest（"sha256:<hex>"），不下 .sha256 附件
        val digest = apk.s("digest").removePrefix("sha256:").lowercase()
            .takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
        // latest.json 若在，用它的 versionCode
        val code = Regex("versionCode[ =:]+(\\d+)").find(o.s("body"))?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return Release(tag, tag.removePrefix("v"), code, o.s("body"), o.s("html_url"), apkName, apk.s("browser_download_url"),
            apk["size"]?.jsonPrimitive?.longOrNull ?: -1, digest, null, o.s("published_at"))
    }

    private fun parseLatestJson(text: String): Release {
        val o = json.parseToJsonElement(text).jsonObject
        val tag = o.s("tag")
        val apkName = o.s("apk")
        // latest.json 可能经第三方镜像取得，其中的 sha256 不可信：一律丢弃，
        // 下载时再固定从 api.github.com 取 digest 校验（见 download）。
        return Release(tag, o.s("versionName").ifBlank { tag.removePrefix("v") }, o["versionCode"]?.jsonPrimitive?.longOrNull ?: 0,
            o.s("notes"), "https://github.com/$REPO/releases/tag/$tag", apkName,
            "https://github.com/$REPO/releases/download/$tag/$apkName", o["size"]?.jsonPrimitive?.longOrNull ?: -1,
            null, null, o.s("publishedAt"))
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrNull(i) ?: 0) - (pb.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }

    /**
     * 下载 APK（带进度）。mirror==null 时自动：直连 8 秒内不到 256KB 就判慢、换下一条镜像。
     * 返回校验通过的文件。
     */
    suspend fun download(ctx: Context, r: Release, mirror: String?, onProgress: (done: Long, total: Long, via: String) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != r.apkName) it.delete() }
        val out = File(dir, r.apkName)
        // 校验值固定从 api.github.com 获取（资产 digest），不经任何镜像；
        // 版本/文件名对不上或取不到 digest 就中止，绝不无校验安装。
        val expectedSha = r.sha256 ?: try {
            val latest = parseApi(getText(API))
            if (latest.tag == r.tag && latest.apkName == r.apkName) latest.sha256 else null
        } catch (_: Exception) { null }
            ?: throw IOException(L.t("无法从 GitHub API 取得 SHA-256 校验值，已中止下载（校验值不从镜像取）",
                "Couldn't get the SHA-256 checksum from the GitHub API; download aborted (checksums are never fetched via mirrors)"))
        val routes = when (mirror) { null -> listOf("") + MIRRORS; "direct" -> listOf(""); else -> listOf(mirror) }
        val errors = mutableListOf<String>()
        for (p in routes) {
            val via = if (p.isEmpty()) L.t("GitHub 直连", "GitHub direct") else p.removePrefix("https://").trimEnd('/')
            try {
                val c = open(p + r.apkUrl, 12_000, 30_000)
                try {
                    if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
                    val md = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    val started = System.currentTimeMillis()
                    c.inputStream.use { input ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n); md.update(buf, 0, n); done += n
                                onProgress(done, total, via)
                                if (mirror == null && p.isEmpty() && done < 256 * 1024 && System.currentTimeMillis() - started > 8_000) throw IOException(L.t("直连太慢", "Direct download too slow"))
                            }
                        }
                    }
                    if (r.apkSize > 0 && done != r.apkSize) throw IOException(L.t("大小不符（应为 ${r.apkSize}，实得 $done）", "Size mismatch (expected ${r.apkSize}, got $done)"))
                    val sha = md.digest().joinToString("") { "%02x".format(it) }
                    if (sha != expectedSha) throw IOException(L.t("SHA-256 校验失败", "SHA-256 verification failed"))
                    return@withContext out
                } finally { c.disconnect() }
            } catch (e: Exception) {
                errors += L.t("$via：${e.message}", "$via: ${e.message}")
                out.delete()
            }
        }
        throw IOException(L.t("下载失败（", "Download failed (") + errors.joinToString(L.t("；", "; ")) + L.t("）", ")"))
    }

    /** Android 8+ 是否允许本 App 安装应用。 */
    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }
}
