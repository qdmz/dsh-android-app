@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

private const val TARGET_WEBAPP = "webapp"

/** 主框架加载失败（WebView 层或 HTTP 层），用来盖住空白的 WebView 并给诊断。 */
private data class PageFailure(val http: Int, val code: String, val desc: String, val url: String)

/**
 * 内置浏览器：经契约 /preview 字节管道打开电脑上的本地端口（dev server）或 DSH 自己的网页版。
 * App 在 127.0.0.1 开回环代理（core PreviewProxy），WebView 只跟本机说明文；TLS / 明文限制与手机无关。
 *
 * v1.0.4：任何一环失败都不再是白屏——管道失败由代理写 502 诊断页，WebView 层失败（连不上/超时/渲染进程崩溃）
 * 盖一张错误卡（HTTP 码 · 宿主错误码 · 端点 · 复制诊断），加载中有进度条与转圈。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var proxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var target by remember { mutableStateOf("") } // TARGET_WEBAPP 或端口号
    var address by remember { mutableStateOf("/") }
    var portInput by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("") }
    var loadingPage by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<Pair<String, Throwable?>?>(null) }
    var failure by remember { mutableStateOf<PageFailure?>(null) }
    var httpWarn by remember { mutableStateOf<PageFailure?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var webKey by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canFwd by remember { mutableStateOf(false) }
    var portMenu by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    val consoleErrors = remember { mutableStateListOf<String>() }
    val recent = remember { mutableStateListOf<String>().apply { addAll(AppState.store.recentPorts.split(',').filter { it.isNotBlank() }) } }
    DisposableEffect(Unit) { onDispose { proxy?.close(); webView?.destroy() } }

    fun resetPageState() { failure = null; httpWarn = null; consoleErrors.clear(); progress = 0 }

    fun diagnostics(): String = buildString {
        appendLine("App ${com.qdmz.dsh.BuildConfig.VERSION_NAME} (${com.qdmz.dsh.BuildConfig.VERSION_CODE}) · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        try { WebView.getCurrentWebViewPackage()?.let { appendLine("WebView ${it.packageName} ${it.versionName}") } } catch (_: Exception) {}
        appendLine("URL: ${webView?.url ?: "—"}")
        proxy?.let { append(it.diagnostics()) } ?: appendLine("Proxy: —")
        failure?.let { appendLine("Page error: HTTP ${it.http.takeIf { h -> h > 0 } ?: "—"} · ${it.code} · ${it.desc} · ${it.url}") }
        httpWarn?.let { appendLine("HTTP: ${it.http} ${it.desc} · ${it.url}") }
        error?.let { (m, e) -> appendLine("Error: $m"); e?.let { appendLine(it.diagnostic()) } }
        if (consoleErrors.isNotEmpty()) { appendLine("Console:"); consoleErrors.takeLast(10).forEach { appendLine("  $it") } }
    }

    fun load(url: String) { resetPageState(); webView?.loadUrl(url) }

    fun openPort(port: Int) {
        error = null; opening = true; resetPageState()
        scope.launch {
            try {
                proxy?.close(); proxy = null
                val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { api.previewProxy(port) { msg -> error = msg to null } }
                proxy = p; target = port.toString(); address = "/"
                load(p.url("/"))
                recent.remove(port.toString()); recent.add(0, port.toString())
                AppState.store.recentPorts = recent.take(8).joinToString(",")
            } catch (e: Exception) { error = e.userText() to e }
            opening = false
        }
    }
    fun openWebapp() {
        error = null; opening = true; resetPageState()
        scope.launch {
            try {
                val hw = api.hostWeb()
                if (!hw.bool("available")) throw ApiError(0, "host-web-unavailable", when (hw.str("reason")) {
                    "no-port" -> L.t("宿主没有开 web 端口", "The host has no web port open")
                    "no-launch-token" -> L.t("宿主没有提供网页版登录令牌（老版本宿主或网页版认证未启用）", "The host did not provide a web login token (old host, or web auth not enabled)")
                    else -> L.t("宿主网页版不可用：", "Host web UI unavailable: ") + hw.str("reason") }).also { it.endpoint = "/host-web" }
                proxy?.close(); proxy = null
                val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { api.previewProxy(hw.int("port"), webapp = true) { msg -> error = msg to null } }
                proxy = p; target = TARGET_WEBAPP; address = "/"
                load(p.url("/?token=" + hw.str("token")))
            } catch (e: Exception) { error = e.userText() to e }
            opening = false
        }
    }
    fun retry() { if (target == TARGET_WEBAPP) openWebapp() else target.toIntOrNull()?.let { openPort(it) } ?: webView?.reload() }

    val targetLabel = when { target == TARGET_WEBAPP -> L.t("DSH 网页版", "DSH web UI"); target.isNotBlank() -> L.t("电脑端口 ", "Computer port ") + target; else -> "" }
    ScreenScaffold(L.t("内置浏览器", "Browser"), subtitle = if (target.isNotBlank()) "$targetLabel${if (pageTitle.isNotBlank()) " · $pageTitle" else ""}" else L.t("打开电脑上的网页", "Open web pages on your computer"),
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { webView?.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("后退", "Back")) }
            IconButton(onClick = { webView?.goForward() }, enabled = canFwd) { Icon(Icons.AutoMirrored.Filled.ArrowForward, L.t("前进", "Forward")) }
            IconButton(onClick = { resetPageState(); webView?.reload() }, enabled = proxy != null) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    AssistChip(onClick = { portMenu = true }, label = { Text(when { target.isBlank() -> L.t("选择目标", "Target"); target == TARGET_WEBAPP -> L.t("网页版", "Web UI"); else -> ":$target" }) },
                        leadingIcon = { Icon(Icons.Default.Lan, null, Modifier.size(18.dp)) })
                    DropdownMenu(portMenu, { portMenu = false }) {
                        DropdownMenuItem(text = { Text(L.t("DSH 网页版（全部插件管理界面）", "DSH web UI (all plugin admin pages)")) }, leadingIcon = { Icon(Icons.Default.Dashboard, null) }, onClick = { portMenu = false; openWebapp() })
                        HorizontalDivider()
                        recent.forEach { p -> DropdownMenuItem(text = { Text("localhost:$p") }, leadingIcon = { Icon(Icons.Default.History, null) }, onClick = { portMenu = false; p.toIntOrNull()?.let { openPort(it) } }) }
                    }
                }
                Spacer(Modifier.width(6.dp))
                if (proxy == null) {
                    OutlinedTextField(portInput, { portInput = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(L.t("端口，如 3000 / 5173", "Port, e.g. 3000 / 5173")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { portInput.toIntOrNull()?.let { openPort(it) } }), shape = MaterialTheme.shapes.large)
                    IconButton(onClick = { portInput.toIntOrNull()?.let { openPort(it) } }, enabled = portInput.isNotBlank() && !opening) { Icon(Icons.AutoMirrored.Filled.ArrowForward, L.t("打开", "Open")) }
                } else {
                    OutlinedTextField(address, { address = it }, Modifier.weight(1f), singleLine = true, shape = MaterialTheme.shapes.large,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { proxy?.let { load(it.url(address.ifBlank { "/" })) } }),
                        leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.size(16.dp)) })
                    IconButton(onClick = { proxy?.close(); proxy = null; target = ""; pageTitle = ""; resetPageState(); webView?.loadUrl("about:blank") }) { Icon(Icons.Default.Close, L.t("关闭", "Close")) }
                }
            }
            if (opening || (loadingPage && progress < 100)) {
                if (opening || progress <= 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            error?.let { (m, e) -> ErrorCard(m, e) { retry() } }
            httpWarn?.takeIf { failure == null }?.let { w ->
                InfoBanner(L.t("页面返回 HTTP ${w.http}", "Page returned HTTP ${w.http}") + (if (w.desc.isNotBlank()) " · ${w.desc}" else "") + " · ${w.url}", "warn",
                    action = { TextButton(onClick = { copyText(ctx, "DSH browser diagnostics", diagnostics()); toast(ctx, L.t("已复制诊断信息", "Diagnostics copied")) }) { Text(L.t("复制诊断", "Copy")) } })
            }
            if (proxy == null && error == null && !opening) Column(Modifier.padding(8.dp)) {
                InfoBanner(L.t("经加密通道打开电脑上正在运行的网页：输入端口（例如前端开发服务器 5173），或打开 DSH 自己的网页版（需要这台设备有「管理」权限）。只允许电脑本机与私网地址。",
                    "Open pages running on your computer through the encrypted channel: enter a port (e.g. a dev server on 5173), or open DSH's own web UI (requires the Manage permission). Only the computer itself and private addresses are allowed."), "info")
                NavRow(Icons.Default.Dashboard, L.t("打开 DSH 网页版", "Open DSH web UI"), L.t("电脑上 DSH 的完整管理界面，含全部插件页面", "The full DSH admin UI on your computer, including all plugin pages")) { openWebapp() }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(webKey) {
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                        WebView(c).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            @Suppress("DEPRECATION") settings.databaseEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.useWideViewPort = true; settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true; settings.displayZoomControls = false
                            settings.allowFileAccess = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            WebView.setWebContentsDebuggingEnabled(com.qdmz.dsh.BuildConfig.DEBUG)
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    pageTitle = title?.takeIf { !it.startsWith("DSH-PREVIEW-ERROR") && !it.startsWith("localhost:") } ?: ""
                                }
                                override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
                                override fun onConsoleMessage(m: ConsoleMessage?): Boolean {
                                    if (m != null && m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                        consoleErrors += "${m.message().take(200)} (${m.sourceId()?.substringAfterLast('/')?.take(60)}:${m.lineNumber()})"
                                        if (consoleErrors.size > 30) consoleErrors.removeAt(0)
                                    }
                                    return false
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val u = request?.url ?: return false
                                    val scheme = u.scheme ?: ""
                                    if (scheme !in setOf("http", "https")) return scheme !in setOf("about", "data", "blob", "javascript")
                                    // 只在回环代理里浏览；外部链接交给系统浏览器
                                    if (u.host == "localhost" || u.host == "127.0.0.1" || u.host == "[::1]" || u.host == "::1") return false
                                    try { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                                    return true
                                }
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { loadingPage = true }
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loadingPage = false; canBack = view?.canGoBack() == true; canFwd = view?.canGoForward() == true
                                    url?.let { u -> android.net.Uri.parse(u).let { if (it.host == "localhost") address = (it.encodedPath ?: "/") + (it.encodedQuery?.takeIf { q -> !q.startsWith("token=") }?.let { q -> "?$q" } ?: "") } }
                                }
                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, err: WebResourceError?) {
                                    if (request?.isForMainFrame != true) return
                                    loadingPage = false
                                    failure = PageFailure(0, "ERR ${err?.errorCode ?: 0}", err?.description?.toString() ?: "", request?.url?.toString() ?: "")
                                }
                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, resp: WebResourceResponse?) {
                                    if (request?.isForMainFrame != true || resp == null) return
                                    // 页面本身（宿主失败页 / App 诊断页 / dev server 错误页）照常显示，顶部给一条可复制的提示
                                    httpWarn = PageFailure(resp.statusCode, resp.responseHeaders?.get("X-Dsh-Preview-Error")?.let { "host $it" } ?: "", resp.reasonPhrase ?: "", request?.url?.toString() ?: "")
                                }
                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    failure = PageFailure(0, "render-process-gone", if (detail?.didCrash() == true) "WebView renderer crashed" else "WebView renderer killed (low memory)", view?.url ?: "")
                                    try { (view?.parent as? android.view.ViewGroup)?.removeView(view); view?.destroy() } catch (_: Exception) {}
                                    webView = null; webKey++
                                    return true
                                }
                            }
                            webView = this
                        }
                    })
                }
                failure?.let { f ->
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(L.t("页面没有打开", "The page didn't load"), style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(when {
                            f.code == "render-process-gone" -> L.t("浏览器内核进程退出了，点「重试」重新打开。", "The browser engine process exited. Tap Retry to reopen.")
                            f.desc.contains("CONNECTION_REFUSED") || f.desc.contains("EMPTY_RESPONSE") || f.desc.contains("CONNECTION_RESET") ->
                                L.t("手机本机的预览代理没有给出响应：预览管道可能没建起来（看上方错误卡），或电脑上的服务中途断开。", "The local preview proxy on the phone gave no response: the preview pipe may not be up (see the error card above), or the service on the computer dropped the connection.")
                            f.desc.contains("TIMED_OUT") -> L.t("加载超时：当前线路较慢或电脑离线。", "Timed out: the current route is slow or the computer is offline.")
                            else -> L.t("WebView 报告加载失败。", "WebView reported a load failure.")
                        }, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusChip(if (f.http > 0) "HTTP ${f.http}" else L.t("无 HTTP 响应", "No HTTP response"), ok = false)
                            StatusChip(f.code, ok = false)
                            proxy?.lastHostCode?.takeIf { it.isNotBlank() }?.let { StatusChip(L.t("宿主：", "Host: ") + it, ok = false) }
                        }
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Text(listOfNotNull(f.desc.ifBlank { null }, f.url, proxy?.let { L.t("端点 ", "Endpoint ") + it.endpoint }).joinToString("\n"),
                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { failure = null; retry() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("重试", "Retry")) }
                            OutlinedButton(onClick = { copyText(ctx, "DSH browser diagnostics", diagnostics()); toast(ctx, L.t("已复制诊断信息", "Diagnostics copied")) }) { Text(L.t("复制诊断信息", "Copy diagnostics")) }
                        }
                    }
                }
                if (failure == null && (opening || (loadingPage && progress < 30))) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(8.dp))
                            Text(if (opening) L.t("正在建立加密预览通道…", "Opening encrypted preview channel…") else L.t("正在加载…", "Loading…"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
