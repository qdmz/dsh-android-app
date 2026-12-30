package com.qdmz.dsh.update

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.BuildConfig
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.desktop.DeskPaths
import com.qdmz.dsh.desktop.DeskShell
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.MarkdownText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
 * 桌面版检查更新：只看本仓库里 tag 以 desktop-v 开头的 Release（不读安卓的 Latest / latest.json）。
 *  1. api.github.com 的 releases 列表里找最新的 desktop-v*（非草稿、非预发布）；
 *  2. 失败时读仓库里的 desktop/latest.json（jsDelivr / raw，经镜像回退），只用来「知道有新版、打开下载页」；
 *  3. 下载安装包按 api.github.com 资产 digest 校验 SHA-256（校验值不从镜像取，取不到就只给下载页链接）。
 * 安装包按当前系统选择：Windows → .msi；Linux → 本机装的是 deb 就给 .deb、rpm 给 .rpm，否则给便携 .tar.gz。
 */
object AppUpdater {
    const val REPO = "qdmz/dsh-android-app"
    const val TAG_PREFIX = "desktop-v"
    const val API_LIST = "https://api.github.com/repos/$REPO/releases?per_page=40"
    val MANIFESTS = listOf(
        "https://cdn.jsdelivr.net/gh/$REPO@main/desktop/latest.json",
        "https://raw.githubusercontent.com/$REPO/main/desktop/latest.json",
    )
    val MIRRORS = listOf("https://ghfast.top/", "https://gh-proxy.com/", "https://ghproxy.net/")

    data class Release(
        val tag: String, val versionName: String, val versionCode: Long, val notes: String, val htmlUrl: String,
        val apkName: String, val apkUrl: String, val apkSize: Long, val sha256: String?, val sha256Url: String?, val publishedAt: String,
    ) {
        val isNewer: Boolean get() = compareVersions(versionName, BuildConfig.VERSION_NAME) > 0
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** 本机安装方式：msi / deb / rpm / portable。 */
    val packageKind: String by lazy {
        when {
            DeskPaths.isWindows -> "msi"
            DeskPaths.isMac -> "portable"
            else -> {
                fun ok(vararg cmd: String) = try { ProcessBuilder(*cmd).redirectErrorStream(true).start().waitFor() == 0 } catch (_: Exception) { false }
                when {
                    File("/opt/dsh-desktop").isDirectory && ok("dpkg", "-s", "dsh-desktop") -> "deb"
                    File("/opt/dsh-desktop").isDirectory && ok("rpm", "-q", "dsh-desktop") -> "rpm"
                    else -> "portable"
                }
            }
        }
    }

    private fun wantAsset(name: String): Boolean = when (packageKind) {
        "msi" -> name.endsWith(".msi")
        "deb" -> name.endsWith(".deb")
        "rpm" -> name.endsWith(".rpm")
        else -> name.endsWith("linux-x64.tar.gz") || name.endsWith(".AppImage")
    }

    private fun open(url: String, connectMs: Int = 10_000, readMs: Int = 20_000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs; c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "DSH-Desktop/${BuildConfig.VERSION_NAME}")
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

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.contentOrNull ?: ""

    suspend fun fetchLatest(mirror: String?): Release = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        try { return@withContext fromApi(getText(API_LIST)) } catch (e: Exception) { errors += "GitHub API: ${e.message}" }
        val urls = MANIFESTS + (if (mirror == "direct") emptyList() else (if (mirror.isNullOrBlank()) MIRRORS else listOf(mirror)).map { it + MANIFESTS[1] })
        for (u in urls) {
            try { return@withContext fromManifest(getText(u)) } catch (e: Exception) { errors += "${u.substringBefore("/gh/").substringBefore("/qdmz")}: ${e.message}" }
        }
        throw IOException(L.t("查不到新版本信息（", "Couldn't get new version info (") + errors.joinToString("; ") + ")")
    }

    private fun fromApi(text: String): Release {
        val list = json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
        val o = list.firstOrNull { it.s("tag_name").startsWith(TAG_PREFIX) && it["draft"]?.jsonPrimitive?.contentOrNull != "true" && it["prerelease"]?.jsonPrimitive?.contentOrNull != "true" }
            ?: throw IOException(L.t("还没有桌面版 Release", "No desktop release yet"))
        val tag = o.s("tag_name")
        val assets = o["assets"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        val a = assets.firstOrNull { wantAsset(it.s("name")) }
        val digest = a?.s("digest")?.removePrefix("sha256:")?.lowercase()?.takeIf { it.length == 64 }
        return Release(tag, tag.removePrefix(TAG_PREFIX), 0, o.s("body"), o.s("html_url"), a?.s("name") ?: "", a?.s("browser_download_url") ?: "",
            a?.get("size")?.jsonPrimitive?.longOrNull ?: -1, digest, null, o.s("published_at"))
    }

    private fun fromManifest(text: String): Release {
        val o = json.parseToJsonElement(text).jsonObject
        val tag = o.s("tag")
        val a = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { wantAsset(it.s("name")) }
        val name = a?.s("name") ?: ""
        return Release(tag, o.s("version").ifBlank { tag.removePrefix(TAG_PREFIX) }, 0, o.s("notes"), "https://github.com/$REPO/releases/tag/$tag",
            name, if (name.isEmpty()) "" else "https://github.com/$REPO/releases/download/$tag/$name", a?.get("size")?.jsonPrimitive?.longOrNull ?: -1,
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

    /** 下载安装包到 ~/Downloads/DSH，按 GitHub API 的 digest 校验。 */
    suspend fun download(ctx: Context, r: Release, mirror: String?, onProgress: (done: Long, total: Long, via: String) -> Unit): File = withContext(Dispatchers.IO) {
        if (r.apkUrl.isBlank()) throw IOException(L.t("这一版没有适合本机的安装包", "No package for this system in that release"))
        val expected = r.sha256 ?: try { fromApi(getText(API_LIST)).takeIf { it.tag == r.tag && it.apkName == r.apkName }?.sha256 } catch (_: Exception) { null }
            ?: throw IOException(L.t("无法从 GitHub API 取得 SHA-256 校验值，已中止（请打开下载页手动下载）", "Couldn't get the SHA-256 from the GitHub API; aborted (download it from the release page)"))
        val out = File(DeskPaths.downloads, r.apkName)
        val routes = when (mirror) { null, "" -> listOf("") + MIRRORS; "direct" -> listOf(""); else -> listOf(mirror) }
        val errors = mutableListOf<String>()
        for (p in routes) {
            val via = if (p.isEmpty()) L.t("GitHub 直连", "GitHub direct") else p.removePrefix("https://").trimEnd('/')
            try {
                val c = open(p + r.apkUrl, 12_000, 60_000)
                try {
                    if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
                    val md = MessageDigest.getInstance("SHA-256")
                    var done = 0L
                    val started = System.currentTimeMillis()
                    c.inputStream.use { input -> out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            o.write(buf, 0, n); md.update(buf, 0, n); done += n
                            onProgress(done, total, via)
                            if (mirror.isNullOrBlank() && p.isEmpty() && done < 256 * 1024 && System.currentTimeMillis() - started > 8_000) throw IOException(L.t("直连太慢", "Direct download too slow"))
                        }
                    } }
                    val sha = md.digest().joinToString("") { "%02x".format(it) }
                    if (sha != expected) throw IOException(L.t("SHA-256 校验失败", "SHA-256 verification failed"))
                    return@withContext out
                } finally { c.disconnect() }
            } catch (e: Exception) { errors += "$via: ${e.message}"; out.delete() }
        }
        throw IOException(L.t("下载失败（", "Download failed (") + errors.joinToString("; ") + ")")
    }

    /** 安装命令提示（Linux）。 */
    fun installHint(f: File): String = when {
        f.name.endsWith(".deb") -> "sudo apt install \"${f.absolutePath}\""
        f.name.endsWith(".rpm") -> "sudo dnf install \"${f.absolutePath}\"   # 或 sudo zypper install / sudo rpm -U"
        f.name.endsWith(".tar.gz") -> "tar -xzf \"${f.absolutePath}\" -C ~/.local/opt"
        else -> f.absolutePath
    }

    /** Windows：启动 msi 安装程序（安装前请关闭本程序）。 */
    fun runInstaller(f: File): Boolean = try {
        if (DeskPaths.isWindows && f.name.endsWith(".msi")) { ProcessBuilder("msiexec", "/i", f.absolutePath).start(); true } else { DeskShell.reveal(f); true }
    } catch (_: Exception) { false }
}

object UpdateState {
    val available = MutableStateFlow<AppUpdater.Release?>(null)
    val showDialog = MutableStateFlow(false)

    suspend fun silentCheck() {
        val st = AppState.store
        if (!st.autoUpdateCheck) return
        if (System.currentTimeMillis() - st.lastUpdateCheck < 24L * 3600 * 1000) return
        try {
            val r = AppUpdater.fetchLatest(st.updateMirror.ifBlank { null })
            st.lastUpdateCheck = System.currentTimeMillis()
            if (r.isNewer) {
                available.value = r
                if (st.skippedVersion != r.tag) showDialog.value = true
            }
        } catch (_: Exception) {}
    }
}

@Composable
fun UpdateDialog(r: AppUpdater.Release, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { Text(L.t("桌面版新版本 ", "New desktop version ") + r.versionName) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(L.t("当前 ${BuildConfig.VERSION_NAME}", "Current ${BuildConfig.VERSION_NAME}"), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                if (r.notes.isNotBlank()) MarkdownText(r.notes)
                progress?.let { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it, style = MaterialTheme.typography.labelSmall) }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                file?.let { f ->
                    Spacer(Modifier.height(8.dp))
                    Text(L.t("已下载并校验：", "Downloaded and verified: ") + f.absolutePath, style = MaterialTheme.typography.bodySmall)
                    if (!DeskPaths.isWindows) {
                        Text(L.t("在终端运行以下命令安装：", "Install with:"), style = MaterialTheme.typography.bodySmall)
                        SelectionContainer { Text(AppUpdater.installHint(f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = {
            val f = file
            if (f != null) TextButton(onClick = {
                if (DeskPaths.isWindows) { AppUpdater.runInstaller(f); kotlin.system.exitProcess(0) }
                else { DeskShell.copy(AppUpdater.installHint(f)); DeskShell.reveal(f); DeskShell.toast(L.t("安装命令已复制", "Install command copied")) }
            }) { Text(if (DeskPaths.isWindows) L.t("退出并安装", "Quit and install") else L.t("复制命令并打开文件夹", "Copy command & open folder")) }
            else if (r.apkUrl.isNotBlank()) TextButton(enabled = progress == null, onClick = {
                error = null; progress = L.t("准备下载…", "Preparing…")
                scope.launch {
                    try {
                        file = AppUpdater.download(ctx, r, AppState.store.updateMirror.ifBlank { null }) { d, t, via ->
                            progress = "${via} · ${d / 1024 / 1024} MB" + (if (t > 0) " / ${t / 1024 / 1024} MB" else "")
                        }
                    } catch (e: Exception) { error = e.message }
                    progress = null
                }
            }) { Text(L.t("下载并校验", "Download & verify")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { DeskShell.browse(r.htmlUrl) }) { Text(L.t("打开下载页", "Release page")) }
                TextButton(enabled = progress == null, onClick = { AppState.store.skippedVersion = r.tag; onDismiss() }) { Text(L.t("跳过此版", "Skip")) }
                TextButton(enabled = progress == null, onClick = onDismiss) { Text(L.t("稍后", "Later")) }
            }
        },
    )
}
