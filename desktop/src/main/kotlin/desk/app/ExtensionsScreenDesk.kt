package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import androidx.compose.ui.graphics.toArgb
import com.qdmz.dsh.desktop.DeskExtServer

/**
 * 扩展页宿主（桌面版，由 app/.../ExtensionsScreen.kt 改写）：列表、下载与校验同安卓；页面由本机 127.0.0.1 上
 * 只给该扩展用的小服务提供（每个扩展独立端口 = 独立源），0.4.0 起默认在窗口内用 JCEF 显示（只许停在自己的源内），
 * 也可选系统浏览器；
 * bridge（ReactNativeWebView.postMessage）经该服务回到本程序，白名单与路径校验与安卓一致。
 * 原说明：从宿主 extension/catalog 拉清单，整包 zip 下载到手机本地（sha256 核对后解包）。
 * v1.1.11 起 WebView 不再以 file:// 打开：经 WebViewAssetLoader 把扩展目录映射到
 * 虚拟 https 源（每扩展一个子域名，源隔离），allowFileAccess / allowContentAccess 全关，
 * 页面只能读自己包里的文件；跳出本扩展源的导航一律拦截。
 * bridge 按作者文档约定：页面发 window.ReactNativeWebView.postMessage(JSON)，
 * kind=fetch/action/close/toast。fetch 经宿主 extension/data 代取，但只允许访问
 * 本扩展自己的 service（slug 或安装时清单声明的 service），越界目标直接回绝；
 * 不注入任何凭据。
 */
@Composable
fun ExtensionsScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.extensionCatalog().objs("packages") }
    var installing by remember { mutableStateOf<String?>(null) }
    var installedTick by remember { mutableIntStateOf(0) }
    ScreenScaffold(L.t("扩展页", "Extensions"), L.t("宿主插件带来的扩展页", "Extension pages from host plugins"),
        navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { pkgs ->
            if (pkgs.isEmpty()) EmptyBox(
                L.t("这台电脑上没有可装的扩展。装带 dshMobileExtensions 声明的插件后会出现在这里。", "No extensions on this host. Install a plugin declaring dshMobileExtensions and it will show up here."),
                Icons.Default.Widgets, L.t("扩展页", "Extensions"))
            else LazyColumn {
                items(pkgs, key = { it.str("slug") }) { p ->
                    val slug = p.str("slug")
                    val installed = remember(slug, installedTick) { extensionDir(ctx, slug).resolve("index.html").exists() }
                    ListItem(
                        modifier = Modifier.clickable(enabled = installing == null) {
                            if (installed) Nav.push(Route.ExtensionPage(p.str("name").ifBlank { slug }, slug))
                            else scope.launch {
                                installing = slug
                                try {
                                    installExtension(ctx, api, p)
                                    installedTick++
                                    toast(ctx, L.t("已安装 ${p.str("name")}", "Installed ${p.str("name")}"))
                                    Nav.push(Route.ExtensionPage(p.str("name").ifBlank { slug }, slug))
                                } catch (e: Exception) {
                                    toast(ctx, L.t("安装失败：", "Install failed: ") + e.userText())
                                }
                                installing = null
                            }
                        },
                        leadingContent = { Icon(Icons.Default.Widgets, null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(p.str("name").ifBlank { slug }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(listOf(p.str("description").ifBlank { p.str("purpose") },
                                "v" + p.str("versionName"), formatBytes(p.long("size", -1)),
                                p.strs("capabilities").joinToString(","))
                                .filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        trailingContent = {
                            when {
                                installing == slug -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                installed -> Text(L.t("打开", "Open"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                else -> Text(L.t("安装", "Install"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            }
                        })
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
}

fun extensionDir(ctx: android.content.Context, slug: String): File =
    File(ctx.filesDir, "extensions/" + slug.replace(Regex("[^\\w.-]"), "_"))

/** 整包下载优先（archive zip+sha256），老宿主无 zip 时逐文件拉（每文件 sha256 核对）。 */
suspend fun installExtension(ctx: android.content.Context, api: DshApi, pkg: JsonObject) {
    val slug = pkg.str("slug")
    val dir = extensionDir(ctx, slug)
    withContext(Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "ext-$slug").apply { deleteRecursively(); mkdirs() }
        try {
            val arch = try { api.extensionArchive(slug) } catch (_: Exception) { null }
            if (arch != null && arch.str("content").isNotEmpty()) {
                val zip = Bytes.b64Decode(arch.str("content"))
                val sha = MessageDigest.getInstance("SHA-256").digest(zip).joinToString("") { "%02x".format(it) }
                if (arch.str("sha256").isNotEmpty() && sha != arch.str("sha256"))
                    throw IllegalStateException(L.t("扩展包校验失败（sha256 不一致）", "Extension package checksum mismatch"))
                ZipInputStream(zip.inputStream()).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        val out = File(tmp, e.name)
                        if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator))
                            throw IllegalStateException(L.t("扩展包含非法路径", "Extension package has illegal paths"))
                        if (e.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); out.outputStream().use { zis.copyTo(it) } }
                        e = zis.nextEntry
                    }
                }
            } else {
                for (f in pkg.objs("files")) {
                    val path = f.str("path")
                    val r = api.extensionFile(slug, path)
                    val bytes = Bytes.b64Decode(r.str("content"))
                    val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                    if (f.str("sha256").isNotEmpty() && sha != f.str("sha256"))
                        throw IllegalStateException(L.t("文件校验失败：$path", "File checksum mismatch: $path"))
                    val out = File(tmp, path)
                    if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator))
                        throw IllegalStateException(L.t("扩展包含非法路径", "Extension package has illegal paths"))
                    out.parentFile?.mkdirs(); out.writeBytes(bytes)
                }
            }
            if (!File(tmp, "index.html").exists())
                throw IllegalStateException(L.t("扩展包缺 index.html", "Extension package has no index.html"))
            // 记录本扩展被允许访问的 service（bridge fetch 白名单）：slug 本身 +
            // 清单里声明的 service / services / hostData.service(s)。没声明的只认 slug。
            val services = linkedSetOf(slug)
            pkg.str("service").takeIf { it.isNotBlank() }?.let { services += it }
            services += pkg.strs("services").filter { it.isNotBlank() }
            pkg.o("hostData")?.let { hd ->
                hd.str("service").takeIf { it.isNotBlank() }?.let { services += it }
                services += hd.strs("services").filter { it.isNotBlank() }
            }
            File(tmp, ".dsh-services.txt").writeText(services.joinToString("\n"))
            dir.deleteRecursively()
            dir.parentFile?.mkdirs()
            if (!tmp.renameTo(dir)) { tmp.copyRecursively(dir, overwrite = true); tmp.deleteRecursively() }
        } catch (e: Exception) {
            tmp.deleteRecursively()
            throw e
        }
    }
}

@Composable
fun ExtensionPageScreen(r: Route.ExtensionPage) {
    val ctx = LocalContext.current
    val dir = remember(r.url) { extensionDir(ctx, r.url) }
    val index = dir.resolve("index.html")
    val dark = MaterialTheme.colorScheme.background.let { (0.299 * it.red + 0.587 * it.green + 0.114 * it.blue) < 0.5 }
    val c = MaterialTheme.colorScheme
    fun hex(col: androidx.compose.ui.graphics.Color) = "#%06x".format(col.toArgb() and 0xFFFFFF)
    val themeVars = mapOf("--dsh-theme-background" to hex(c.background), "--dsh-theme-surface" to hex(c.surface), "--dsh-theme-border" to hex(c.outlineVariant),
        "--dsh-theme-text" to hex(c.onBackground), "--dsh-theme-text-secondary" to hex(c.onSurfaceVariant), "--dsh-theme-text-muted" to hex(c.outline),
        "--dsh-theme-primary" to hex(c.primary), "--dsh-theme-danger" to hex(c.error))
    val embed = com.qdmz.dsh.desktop.DeskWebPrefs.embed
    var url by remember(r.url) { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(r.url, dark, embed) {
        if (!index.exists()) return@LaunchedEffect
        try {
            DeskExtServer.embedded[r.url] = embed
            val u = DeskExtServer.open(r.url, dir, if (dark) "dark" else "light", themeVars)
            url = u
            if (!embed) com.qdmz.dsh.desktop.DeskShell.browse(u)
        } catch (e: Exception) { err = e.userText() }
    }
    // 内嵌时每个扩展一个浏览器实例，只许停在自己的 127.0.0.1:<端口> 源内；离开页面即销毁
    val web = remember(url, embed) { url?.takeIf { embed }?.let { com.qdmz.dsh.desktop.DeskWeb(it, it.substringBefore("/index.html")) } }
    DisposableEffect(web) {
        DeskExtServer.onClose[r.url] = { Nav.pop() }
        onDispose { web?.dispose(); DeskExtServer.onClose.remove(r.url) }
    }
    ScreenScaffold(r.title, r.url, navigationIcon = { com.qdmz.dsh.ui.DrawerButton() },
        actions = {
            if (url != null) IconButton(onClick = { url?.let { com.qdmz.dsh.desktop.DeskShell.browse(it) } }) { Icon(Icons.Default.OpenInBrowser, L.t("在系统浏览器打开", "Open in system browser")) }
            IconButton(onClick = { DeskExtServer.stop(r.url); Nav.pop() }) { Icon(Icons.Default.StopCircle, L.t("停止并返回", "Stop and go back")) }
        }) { pad ->
        if (!index.exists()) Column(Modifier.padding(pad).fillMaxSize().padding(24.dp)) {
            EmptyBox(L.t("扩展包不在本机，回扩展页列表重新安装。", "Package not on this computer; reinstall from the extensions list."), Icons.Default.Widgets)
        } else if (web != null) Column(Modifier.padding(pad).fillMaxSize()) {
            com.qdmz.dsh.desktop.DeskWebToolbar(web, editable = false, extra = {
                IconButton(onClick = { web.devTools() }) { Icon(Icons.Default.Code, L.t("开发者工具", "Developer tools")) }
            })
            err?.let { InfoBanner(it, "error") }
            com.qdmz.dsh.desktop.DeskWebView(web, Modifier.fillMaxSize(), onSystemBrowser = { url?.let { com.qdmz.dsh.desktop.DeskShell.browse(it) } })
        } else Column(Modifier.padding(pad).fillMaxSize().padding(24.dp)) {
            Text(L.t("扩展页已在系统浏览器中打开（本机地址，只有这台电脑能访问）。", "The extension page is open in your system browser (local address, only this computer can reach it)."), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            url?.let { u -> Text(u.substringBefore("?"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            err?.let { InfoBanner(it, "error") }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = url != null, onClick = { url?.let { com.qdmz.dsh.desktop.DeskShell.browse(it) } }) { Text(L.t("再次打开", "Open again")) }
                OutlinedButton(onClick = { DeskExtServer.stop(r.url); Nav.pop() }) { Text(L.t("停止并返回", "Stop and go back")) }
                if (com.qdmz.dsh.desktop.DeskCef.pin != null && com.qdmz.dsh.desktop.DeskWebPrefs.preferSystem)
                    TextButton(onClick = { com.qdmz.dsh.desktop.DeskWebPrefs.preferSystem = false }) { Text(L.t("改为在本窗口内显示", "Show inside this window instead")) }
            }
        }
    }
}
