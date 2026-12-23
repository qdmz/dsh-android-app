package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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

/**
 * 扩展页宿主：从宿主 extension/catalog 拉清单，整包 zip 下载到手机本地（sha256 核对后解包）。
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
    ScreenScaffold(L.t("扩展页", "Extensions"), L.t("宿主插件带来的手机扩展", "Phone extensions from host plugins"),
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExtensionPageScreen(r: Route.ExtensionPage) {
    val ctx = LocalContext.current
    val api = AppState.api
    val scope = rememberCoroutineScope()
    val dark = MaterialTheme.colorScheme.background.let { (0.299 * it.red + 0.587 * it.green + 0.114 * it.blue) < 0.5 }
    val colors = MaterialTheme.colorScheme
    val index = remember(r.url) { extensionDir(ctx, r.url).resolve("index.html") }
    // 本扩展允许访问的 service 白名单（安装时写入；旧安装没有记录时只认 slug，重新安装后刷新）
    val allowedServices = remember(r.url) {
        val f = extensionDir(ctx, r.url).resolve(".dsh-services.txt")
        val listed = if (f.exists()) f.readLines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
        (listed + r.url).toSet()
    }
    // 每扩展一个虚拟 https 子域名：源隔离，localStorage / 相对路径都出不了自己的包
    val assetDomain = remember(r.url) {
        val safe = r.url.lowercase().replace(Regex("[^a-z0-9-]"), "-").trim('-').ifBlank { "ext" }
        "$safe.appassets.androidplatform.net"
    }
    ScreenScaffold(r.title, r.url) { pad ->
        if (!index.exists()) Box(Modifier.padding(pad)) {
            EmptyBox(L.t("扩展包不在手机上，回扩展页列表重新安装。", "Package not on this phone; reinstall from the extensions list."), Icons.Default.Widgets)
        } else AndroidView(factory = { c ->
            val assetLoader = WebViewAssetLoader.Builder()
                .setDomain(assetDomain)
                .addPathHandler("/", WebViewAssetLoader.InternalStoragePathHandler(c, extensionDir(c, r.url)))
                .build()
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // 虚拟 https 加载后不再需要任何本地文件权限：全关，页面读不到包外文件
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                        assetLoader.shouldInterceptRequest(request.url)

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        // 只许在本扩展的虚拟源内导航；跳外站 / file:// / 其它 scheme 一律拦下
                        val u = request.url
                        return !(u.scheme == "https" && u.host == assetDomain)
                    }
                    override fun onPageFinished(view: WebView, url: String) {
                        val theme = if (dark) "dark" else "light"
                        fun hex(col: androidx.compose.ui.graphics.Color) = "#%06x".format(col.toArgb() and 0xFFFFFF)
                        view.evaluateJavascript(
                            """window.__DSH_EXTENSION__={protocolVersion:'1',slug:'${r.url}',theme:{mode:'$theme'}};
                               document.documentElement.setAttribute('data-dsh-theme','$theme');
                               const s=document.documentElement.style;
                               s.setProperty('--dsh-theme-background','${hex(colors.background)}');
                               s.setProperty('--dsh-theme-surface','${hex(colors.surface)}');
                               s.setProperty('--dsh-theme-border','${hex(colors.outlineVariant)}');
                               s.setProperty('--dsh-theme-text','${hex(colors.onBackground)}');
                               s.setProperty('--dsh-theme-text-secondary','${hex(colors.onSurfaceVariant)}');
                               s.setProperty('--dsh-theme-text-muted','${hex(colors.outline)}');
                               s.setProperty('--dsh-theme-primary','${hex(colors.primary)}');
                               s.setProperty('--dsh-theme-danger','${hex(colors.error)}');""", null)
                    }
                }
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun postMessage(raw: String) {
                        val msg = parseJsonOrNull(raw)?.obj() ?: return
                        when (msg.str("kind")) {
                            "ready" -> {}
                            "error" -> toast(c, msg.str("message"))
                            "card" -> toast(c, msg.str("title"))
                            "close" -> (c as? android.app.Activity)?.runOnUiThread { Nav.pop() }
                            "toast" -> toast(c, msg.str("message").ifBlank { msg.str("text") })
                            "fetch" -> {
                                val id = msg.str("id")
                                scope.launch {
                                    val reply = try {
                                        // 只许访问本扩展自己的 service：越界（别的扩展/插件的服务）直接回绝，不转发
                                        val service = msg.str("service")
                                        if (service !in allowedServices)
                                            throw IllegalStateException(L.t("扩展只能访问自己的服务（$service 不在本扩展白名单内）", "Extensions may only access their own service ($service is not in this extension's allowlist)"))
                                        val path = msg.str("path")
                                        if (path.contains("://") || path.startsWith("//") || path.contains('\\') ||
                                            path.split('/').any { it == ".." })
                                            throw IllegalStateException(L.t("扩展请求路径不合规", "Extension request path not allowed"))
                                        val method = msg.str("method").ifBlank { "GET" }.uppercase()
                                        if (method !in setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD"))
                                            throw IllegalStateException(L.t("扩展请求方法不合规", "Extension request method not allowed"))
                                        val res = api?.extensionData(service, path, method,
                                            msg.strOrNull("body"), msg.strOrNull("contentType"))
                                            ?: throw IllegalStateException("not connected")
                                        jsonOf("id" to id, "ok" to true, "payload" to res)
                                    } catch (e: Exception) {
                                        jsonOf("id" to id, "ok" to false, "payload" to jsonOf("error" to e.userText()))
                                    }
                                    val js = "window.dispatchEvent(new CustomEvent('dsh-extension-reply',{detail:${DshJson.encodeToString(JsonObject.serializer(), reply)}}))"
                                    (c as? android.app.Activity)?.runOnUiThread { evaluateJavascript(js, null) }
                                }
                            }
                            "action" -> {
                                // 写动作不透传：明确回绝，让扩展页自己解释（与宿主登记表口径一致）
                                val id = msg.str("id")
                                val reply = if (msg.str("action") == "chat.draft") {
                                    // App 侧动作：开新对话预填（不发送），经分享通道进聊天输入框
                                    val text = msg.o("params")?.str("text")?.take(8000).orEmpty()
                                    (c as? android.app.Activity)?.runOnUiThread {
                                        AppState.pendingShare.value = android.content.Intent(android.content.Intent.ACTION_SEND)
                                            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                                        Nav.root(Route.Sessions)
                                    }
                                    jsonOf("id" to id, "ok" to true, "payload" to jsonOf("result" to jsonOf("opened" to "new-chat")))
                                } else jsonOf("id" to id, "ok" to false,
                                    "payload" to jsonOf("code" to "extension-action-unknown", "error" to L.t("这个动作 App 未开放", "This action is not available in the app")))
                                val js = "window.dispatchEvent(new CustomEvent('dsh-extension-reply',{detail:${DshJson.encodeToString(JsonObject.serializer(), reply)}}))"
                                (c as? android.app.Activity)?.runOnUiThread { evaluateJavascript(js, null) }
                            }
                        }
                    }
                }, "ReactNativeWebView")
                loadUrl("https://$assetDomain/index.html")
            }
        }, modifier = Modifier.fillMaxSize().padding(pad))
    }
}
