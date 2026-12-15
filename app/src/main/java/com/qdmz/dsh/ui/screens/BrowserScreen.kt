package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

/**
 * 内置浏览器：经契约 /preview 字节管道打开电脑上的本地端口（dev server）或 DSH 自己的网页版。
 * App 在 127.0.0.1 开回环代理（core PreviewProxy），WebView 只跟本机说明文；TLS / 明文限制与手机无关。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var proxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var target by remember { mutableStateOf("") } // 「网页版」或端口号
    var address by remember { mutableStateOf("/") }
    var portInput by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("") }
    var loadingPage by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Pair<String, Throwable?>?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var canFwd by remember { mutableStateOf(false) }
    var portMenu by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    val recent = remember { mutableStateListOf<String>().apply { addAll(AppState.store.recentPorts.split(',').filter { it.isNotBlank() }) } }
    DisposableEffect(Unit) { onDispose { proxy?.close(); webView?.destroy() } }

    fun openPort(port: Int) {
        error = null; opening = true
        scope.launch {
            try {
                proxy?.close()
                val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { api.previewProxy(port) { msg -> error = msg to null } }
                proxy = p; target = port.toString(); address = "/"
                webView?.loadUrl(p.url("/"))
                recent.remove(port.toString()); recent.add(0, port.toString())
                AppState.store.recentPorts = recent.take(8).joinToString(",")
            } catch (e: Exception) { error = e.userText() to e }
            opening = false
        }
    }
    fun openWebapp() {
        error = null; opening = true
        scope.launch {
            try {
                val hw = api.hostWeb()
                if (!hw.bool("available")) throw ApiError(0, "host-web-unavailable", when (hw.str("reason")) {
                    "no-port" -> "宿主没有开 web 端口"; "no-launch-token" -> "宿主没有提供网页版登录令牌（老版本宿主或网页版认证未启用）"; else -> "宿主网页版不可用：" + hw.str("reason") })
                proxy?.close()
                val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { api.previewProxy(hw.int("port"), webapp = true) { msg -> error = msg to null } }
                proxy = p; target = "网页版"; address = "/"
                webView?.loadUrl(p.url("/?token=" + hw.str("token")))
            } catch (e: Exception) { error = e.userText() to e }
            opening = false
        }
    }

    ScreenScaffold(L.t("内置浏览器", "Browser"), subtitle = if (target.isNotBlank()) "${if (target == "网页版") "DSH 网页版" else "电脑端口 $target"}${if (pageTitle.isNotBlank()) " · $pageTitle" else ""}" else "打开电脑上的网页",
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { webView?.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "后退") }
            IconButton(onClick = { webView?.goForward() }, enabled = canFwd) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "前进") }
            IconButton(onClick = { webView?.reload() }, enabled = proxy != null) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    AssistChip(onClick = { portMenu = true }, label = { Text(if (target.isBlank()) "选择目标" else if (target == "网页版") "网页版" else ":$target") },
                        leadingIcon = { Icon(Icons.Default.Lan, null, Modifier.size(18.dp)) })
                    DropdownMenu(portMenu, { portMenu = false }) {
                        DropdownMenuItem(text = { Text("DSH 网页版（全部插件管理界面）") }, leadingIcon = { Icon(Icons.Default.Dashboard, null) }, onClick = { portMenu = false; openWebapp() })
                        HorizontalDivider()
                        recent.forEach { p -> DropdownMenuItem(text = { Text("localhost:$p") }, leadingIcon = { Icon(Icons.Default.History, null) }, onClick = { portMenu = false; p.toIntOrNull()?.let { openPort(it) } }) }
                    }
                }
                Spacer(Modifier.width(6.dp))
                if (proxy == null) {
                    OutlinedTextField(portInput, { portInput = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("端口，如 3000 / 5173") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { portInput.toIntOrNull()?.let { openPort(it) } }), shape = MaterialTheme.shapes.large)
                    IconButton(onClick = { portInput.toIntOrNull()?.let { openPort(it) } }, enabled = portInput.isNotBlank() && !opening) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "打开") }
                } else {
                    OutlinedTextField(address, { address = it }, Modifier.weight(1f), singleLine = true, shape = MaterialTheme.shapes.large,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { proxy?.let { webView?.loadUrl(it.url(address.ifBlank { "/" })) } }),
                        leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.size(16.dp)) })
                    IconButton(onClick = { proxy?.close(); proxy = null; target = ""; webView?.loadUrl("about:blank") }) { Icon(Icons.Default.Close, L.t("关闭", "Close")) }
                }
            }
            if (loadingPage || opening) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { (m, e) -> ErrorCard(m, e) { if (target == "网页版") openWebapp() else target.toIntOrNull()?.let { openPort(it) } } }
            if (proxy == null && error == null) Column(Modifier.padding(8.dp)) {
                InfoBanner("经加密通道打开电脑上正在运行的网页：输入端口（例如前端开发服务器 5173），或打开 DSH 自己的网页版（需要这台设备有「管理」权限）。只允许电脑本机与私网地址。", "info")
                NavRow(Icons.Default.Dashboard, "打开 DSH 网页版", "电脑上 DSH 的完整管理界面，含全部插件页面") { openWebapp() }
            }
            AndroidView(modifier = Modifier.fillMaxSize().weight(1f), factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.useWideViewPort = true; settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true; settings.displayZoomControls = false
                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView?, title: String?) { pageTitle = title ?: "" }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url ?: return false
                            // 只在回环代理里浏览；外部链接交给系统浏览器
                            if (u.host == "localhost" || u.host == "127.0.0.1") return false
                            try { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                            return true
                        }
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { loadingPage = true }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            loadingPage = false; canBack = view?.canGoBack() == true; canFwd = view?.canGoForward() == true
                            url?.let { u -> android.net.Uri.parse(u).let { if (it.host == "localhost") address = (it.encodedPath ?: "/") + (it.encodedQuery?.takeIf { q -> !q.startsWith("token=") }?.let { q -> "?$q" } ?: "") } }
                        }
                    }
                    webView = this
                }
            })
        }
    }
}
