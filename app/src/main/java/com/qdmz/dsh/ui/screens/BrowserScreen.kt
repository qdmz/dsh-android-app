@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 主框架加载失败（WebView 层或 HTTP 层），用来盖住空白的 WebView 并给诊断。 */
private data class PageFailure(val http: Int, val code: String, val desc: String, val url: String)

/** 打开前（查询网页版 / 建预览管道 / 连宿主代理）就失败时的错误卡。 */
private data class OpenError(val title: String, val detail: String, val code: String, val hint: String? = null,
                             val proxySetup: Boolean = false, val cause: Throwable? = null)

@Serializable
private data class BrowserEntry(val t: String = "", val u: String = "", val at: Long = 0)

/** 书签与历史（本地 SharedPreferences，JSON）。 */
private object BrowserBook {
    private val ser = ListSerializer(BrowserEntry.serializer())
    private fun read(s: String) = try { DshJson.decodeFromString(ser, s) } catch (_: Exception) { emptyList() }
    fun bookmarks() = read(AppState.store.browserBookmarks)
    fun history() = read(AppState.store.browserHistory)
    fun saveBookmarks(l: List<BrowserEntry>) { AppState.store.browserBookmarks = DshJson.encodeToString(ser, l.take(200)) }
    fun saveHistory(l: List<BrowserEntry>) { AppState.store.browserHistory = DshJson.encodeToString(ser, l.take(60)) }
    fun addHistory(title: String, url: String) {
        if (url.isBlank()) return
        val l = history().filter { it.u != url }
        saveHistory(listOf(BrowserEntry(title, url, System.currentTimeMillis())) + l)
    }
    fun isBookmarked(url: String) = url.isNotBlank() && bookmarks().any { it.u == url }
    fun toggleBookmark(title: String, url: String): Boolean {
        val l = bookmarks()
        return if (l.any { it.u == url }) { saveBookmarks(l.filter { it.u != url }); false }
        else { saveBookmarks(listOf(BrowserEntry(title, url, System.currentTimeMillis())) + l); true }
    }
}

private const val BLANK_JS = """(function(){try{var b=document.body;if(!b)return 'nobody';var skip={SCRIPT:1,STYLE:1,LINK:1,META:1,NOSCRIPT:1,TEMPLATE:1};var n=0,all=b.getElementsByTagName('*');for(var i=0;i<all.length;i++){if(!skip[all[i].tagName])n++;}var t=(b.innerText||'').trim().length;var m=b.querySelectorAll('img,canvas,svg,video,iframe,input,button').length;return t+','+n+','+m+','+document.readyState;}catch(e){return 'err:'+e;}})()"""

private const val HOST_TIMEOUT_MS = 15_000L

private class StepTimeout(val step: String) : Exception(step)

/** 阻塞调用（OkHttp execute）无法被协程取消：放到独立作用域里跑，这边只等 [ms] 毫秒。 */
private suspend fun <T : Any> hardTimeout(ms: Long, step: String, block: suspend () -> T): T {
    val d = CoroutineScope(Dispatchers.IO).async { block() }
    return withTimeoutOrNull(ms) { d.await() } ?: run { d.cancel(); throw StepTimeout(step) }
}

/** 预览通道（WebSocket 升级）建不起来时给电脑侧 / 中转的修法。 */
private fun wsUpgradeHint(): String = L.t(
    "可能是当前线路（中转或反向代理）不支持预览通道需要的 WebSocket 升级。\n" +
        "• 若电脑前面有自建中转 / nginx 反向代理，在对应 location 里加：\n" +
        "    proxy_http_version 1.1;\n    proxy_set_header Upgrade \$http_upgrade;\n    proxy_set_header Connection \"upgrade\";\n    proxy_read_timeout 3600s;\n    proxy_send_timeout 3600s;\n" +
        "  然后 nginx -s reload。CDN（如 Cloudflare）需开启 WebSocket。\n" +
        "• 先在「设备」里切到局域网 / 直连线路试一下，可判断是不是中转的问题。\n" +
        "• 电脑上的 dsh-mobile-plugin 请升级到最新版。",
    "The current route (relay or reverse proxy) may not support the WebSocket upgrade the preview channel needs.\n" +
        "• If a self-hosted relay / nginx reverse proxy sits in front of the computer, add to its location block:\n" +
        "    proxy_http_version 1.1;\n    proxy_set_header Upgrade \$http_upgrade;\n    proxy_set_header Connection \"upgrade\";\n    proxy_read_timeout 3600s;\n    proxy_send_timeout 3600s;\n" +
        "  then run nginx -s reload. CDNs (e.g. Cloudflare) must have WebSocket enabled.\n" +
        "• Try a LAN / direct route under Devices to tell whether the relay is the problem.\n" +
        "• Update dsh-mobile-plugin on the computer to the latest version.")

private fun hostProxyHowTo(): String = L.t(
    "「经 DSH 宿主」会把网页请求经加密通道交给电脑（或服务器）本机上的 HTTP 代理，由它代为上网。\n" +
        "1. 在宿主机器上运行一个 HTTP 代理并只监听本机，例如：Clash / mihomo 的 7890 端口、tinyproxy 的 8888 端口（apt install tinyproxy）、或 privoxy 8118。\n" +
        "2. 在这里（或「App 设置 → 内置浏览器」）填入这个端口号。\n" +
        "3. 地址栏左侧图标切到「经 DSH 宿主」后打开任意网址。localhost / 私网地址始终直接走电脑，不经这个代理。",
    "\"Via DSH host\" sends web requests through the encrypted channel to an HTTP proxy running on the host computer (or server), which fetches them for you.\n" +
        "1. Run an HTTP proxy on the host, listening on localhost only — e.g. Clash / mihomo on 7890, tinyproxy on 8888 (apt install tinyproxy), or privoxy on 8118.\n" +
        "2. Enter that port here (or in App settings → Browser).\n" +
        "3. Switch the icon left of the address bar to \"Via DSH host\" and open any URL. localhost / private addresses always go straight to the computer, not through the proxy.")

/**
 * 内置浏览器（v1.0.5 重写）。
 *
 * 三种打开方式：
 *  - 电脑上的端口 / localhost / 私网地址 / DSH 网页版：经契约 /preview 字节管道（App 在 127.0.0.1 开回环代理 core PreviewProxy）；
 *  - 公网网址 · 手机直连：WebView 直接上网；
 *  - 公网网址 · 经 DSH 宿主：预览管道连宿主本机的 HTTP 代理端口（目标 localhost，插件允许），本机开纯字节转发监听，
 *    再用 androidx.webkit ProxyController 把 WebView 代理指过去（HTTPS 走 CONNECT，TLS 端到端在手机 WebView 里）。
 *
 * 每一步都有可见状态；查询网页版与建管道各 15 秒超时；工具栏常驻「复制诊断」；主文档 200 但没渲染出来时有警告条。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val store = AppState.store

    // 预览（经电脑）
    var proxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var hostWebInfo by remember { mutableStateOf("") }
    var pendingPath by remember { mutableStateOf<String?>(null) }
    // 经宿主 HTTP 代理
    var route by remember { mutableStateOf(store.browserRoute) }
    var hostProxyPort by remember { mutableStateOf(store.browserHostProxyPort) }
    var hostProxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var proxyApplied by remember { mutableStateOf(false) }
    var desktop by remember { mutableStateOf(store.browserDesktop) }

    var showStart by remember { mutableStateOf(true) }
    var address by remember { mutableStateOf(TextFieldValue("")) }
    var addressFocused by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("") }
    var loadingPage by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var openError by remember { mutableStateOf<OpenError?>(null) }
    var failure by remember { mutableStateOf<PageFailure?>(null) }
    var httpWarn by remember { mutableStateOf<PageFailure?>(null) }
    var blankInfo by remember { mutableStateOf("") }
    var blank by remember { mutableStateOf(false) }
    var warnDismissed by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var webKey by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canFwd by remember { mutableStateOf(false) }
    var routeMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findResult by remember { mutableStateOf("") }
    var bookmarksDialog by remember { mutableStateOf(false) }
    var historyDialog by remember { mutableStateOf(false) }
    var proxyPortDialog by remember { mutableStateOf(false) }
    var bookmarked by remember { mutableStateOf(false) }
    var pageGen by remember { mutableIntStateOf(0) }
    var clearHistoryOnBlank by remember { mutableStateOf(false) }
    var lastAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val consoleErrors = remember { mutableStateListOf<String>() }
    val subErrors = remember { mutableStateListOf<String>() }
    val steps = remember { mutableStateListOf<String>() }
    var bookmarks by remember { mutableStateOf(BrowserBook.bookmarks()) }
    var history by remember { mutableStateOf(BrowserBook.history()) }
    val mainExec = remember { java.util.concurrent.Executor { r -> main.post(r) } }
    val proxySupported = remember { try { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) } catch (_: Throwable) { false } }

    fun step(msg: String) {
        status = msg
        steps += SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + " " + msg
        if (steps.size > 40) steps.removeAt(0)
    }
    fun addSubError(s: String) { main.post { subErrors += s.take(300); if (subErrors.size > 40) subErrors.removeAt(0) } }

    fun clearHostProxy(then: () -> Unit = {}) {
        val hp = hostProxy
        hostProxy = null
        if (proxyApplied) {
            proxyApplied = false
            try { ProxyController.getInstance().clearProxyOverride(mainExec) { hp?.close(); then() } }
            catch (_: Throwable) { hp?.close(); then() }
        } else { hp?.close(); then() }
    }

    DisposableEffect(Unit) {
        onDispose {
            proxy?.close()
            if (proxyApplied) try { ProxyController.getInstance().clearProxyOverride(mainExec) { } } catch (_: Throwable) {}
            hostProxy?.close()
            webView?.destroy()
        }
    }

    fun resetPageState() { failure = null; httpWarn = null; consoleErrors.clear(); subErrors.clear(); progress = 0; blank = false; blankInfo = ""; warnDismissed = false }

    /** 当前页是不是经电脑的预览页（WebView 地址是本机预览代理）。 */
    fun isPreviewUrl(url: String): Boolean {
        val p = proxy ?: return false
        val u = try { android.net.Uri.parse(url) } catch (_: Exception) { return false }
        return (u.host == "localhost" || u.host == "127.0.0.1") && u.port == p.localPort
    }

    /** 地址栏显示 / 历史 / 书签用的地址：预览页还原成「电脑上的地址」，网页版令牌去掉。 */
    fun displayOf(url: String?): String {
        if (url.isNullOrBlank() || url == "about:blank") return ""
        val p = proxy
        if (p != null && isPreviewUrl(url)) {
            val u = android.net.Uri.parse(url)
            val path = BrowserUrl.stripToken((u.encodedPath ?: "/") + (u.encodedQuery?.let { "?$it" } ?: "") + (u.encodedFragment?.let { "#$it" } ?: ""))
            if (p.webapp) return BrowserUrl.DSH_WEB_PREFIX + path
            val defPort = (p.scheme == "http" && p.targetPort == 80) || (p.scheme == "https" && p.targetPort == 443)
            val h = if (p.targetHost.contains(':')) "[${p.targetHost}]" else p.targetHost
            return "${p.scheme}://$h${if (defPort) "" else ":${p.targetPort}"}$path"
        }
        return BrowserUrl.stripToken(url)
    }

    val pageKind = when {
        showStart || currentUrl.isBlank() -> ""
        isPreviewUrl(currentUrl) -> "pc"
        proxyApplied -> "host"
        else -> "direct"
    }
    fun kindLabel(k: String) = when (k) {
        "pc" -> L.t("经电脑（加密通道）", "Via computer (encrypted)")
        "host" -> L.t("经 DSH 宿主（代理端口 ${hostProxy?.targetPort ?: hostProxyPort}）", "Via DSH host (proxy port ${hostProxy?.targetPort ?: hostProxyPort})")
        "direct" -> L.t("手机直连", "Phone direct")
        else -> L.t("起始页", "Start page")
    }
    fun routeLabel(r: String) = if (r == "host") L.t("经 DSH 宿主", "Via DSH host") else L.t("手机直连", "Phone direct")

    fun diagnostics(): String = buildString {
        appendLine("DSH browser diagnostics · " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()))
        appendLine("App ${com.qdmz.dsh.BuildConfig.VERSION_NAME} (${com.qdmz.dsh.BuildConfig.VERSION_CODE}) · Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        try { WebView.getCurrentWebViewPackage()?.let { appendLine("WebView ${it.packageName} ${it.versionName}") } } catch (_: Exception) {}
        appendLine("Page: ${kindLabel(pageKind)} · URL ${displayOf(currentUrl).ifBlank { "—" }} · title ${pageTitle.ifBlank { "—" }} · progress $progress · loading $loadingPage")
        appendLine("Route pref: $route · host proxy port: ${hostProxyPort.ifBlank { "—" }} · proxy override supported: $proxySupported applied: $proxyApplied · desktop UA: $desktop")
        appendLine("Connection: " + (api.client.activeCandidate()?.let { "${it.kind} ${it.url}" } ?: "—"))
        if (hostWebInfo.isNotBlank()) appendLine("host-web: $hostWebInfo")
        if (status.isNotBlank()) appendLine("Status: $status")
        openError?.let { appendLine("Open error: ${it.code} · ${it.title} · ${it.detail}"); it.cause?.let { c -> appendLine("  ${c.diagnostic()}") } }
        failure?.let { appendLine("Page error: HTTP ${it.http.takeIf { h -> h > 0 } ?: "—"} · ${it.code} · ${it.desc} · ${BrowserUrl.stripToken(it.url)}") }
        httpWarn?.let { appendLine("HTTP: ${it.http} ${it.desc} ${it.code} · ${BrowserUrl.stripToken(it.url)}") }
        if (blankInfo.isNotBlank()) appendLine("Render check: $blankInfo${if (blank) " (BLANK)" else ""}")
        appendLine("— Preview proxy —"); proxy?.let { append(it.diagnostics()) } ?: appendLine("—")
        hostProxy?.let { appendLine("— Host HTTP proxy pipe —"); append(it.diagnostics()) }
        if (subErrors.isNotEmpty()) { appendLine("Subresource / pipe errors (${subErrors.size}):"); subErrors.takeLast(15).forEach { appendLine("  ${BrowserUrl.stripToken(it)}") } }
        if (consoleErrors.isNotEmpty()) { appendLine("Console errors (${consoleErrors.size}):"); consoleErrors.takeLast(10).forEach { appendLine("  $it") } }
        if (steps.isNotEmpty()) { appendLine("Steps:"); steps.takeLast(15).forEach { appendLine("  $it") } }
    }
    fun copyDiag() { copyText(ctx, "DSH browser diagnostics", diagnostics()); toast(ctx, L.t("已复制诊断信息", "Diagnostics copied")) }

    fun load(url: String) {
        resetPageState(); openError = null; showStart = false
        step(L.t("正在加载 ", "Loading ") + displayOf(url).ifBlank { BrowserUrl.stripToken(url) })
        webView?.loadUrl(url)
    }

    fun fail(e: Throwable, title: String, hint: String? = null, proxySetup: Boolean = false) {
        val code = (e as? ApiError)?.code ?: (e as? StepTimeout)?.let { "timeout" } ?: e.javaClass.simpleName
        val detail = when (e) {
            is StepTimeout -> e.step
            is ApiError -> listOfNotNull(e.userText(), e.chip.ifBlank { null }, e.endpoint.ifBlank { null }).joinToString(" · ")
            else -> e.userText()
        }
        openError = OpenError(title, detail, code, hint, proxySetup, e)
        step("✗ $title: $detail")
        busy = false
    }

    /** 经预览管道打开电脑上的 host:port（webapp = DSH 网页版）。先试握 15 秒，失败给错误卡而不是白屏。 */
    fun openPreview(host: String, port: Int, scheme: String, path: String, webapp: Boolean = false, firstLoadPath: String? = null) {
        openError = null; resetPageState(); busy = true; showStart = false
        step(L.t("正在建立加密预览通道 → ", "Opening encrypted preview channel → ") + "$scheme://$host:$port")
        scope.launch {
            try {
                val cur = proxy
                val same = cur != null && cur.targetPort == port && cur.targetHost == host && cur.scheme == scheme && cur.webapp == webapp
                val p = if (same) cur!! else {
                    proxy = null
                    withContext(Dispatchers.IO) {
                        cur?.close()
                        val np = api.previewProxy(port, host, scheme, webapp, preferredLocalPort = port) { msg -> addSubError("pipe: $msg") }
                        val err = np.probe()
                        if (err != null) { np.close(); throw err }
                        np
                    }
                }
                proxy = p
                pendingPath = if (webapp && !same && firstLoadPath != null && path != "/") path else null
                step(L.t("预览通道已建立（试握 ${p.probeMs} ms），正在加载…", "Preview channel up (probe ${p.probeMs} ms), loading…"))
                busy = false
                load(p.url(if (!same && firstLoadPath != null) firstLoadPath else path))
                if (!webapp && host == "localhost") {
                    val rp = store.recentPorts.split(',').filter { it.isNotBlank() && it != port.toString() }
                    store.recentPorts = (listOf(port.toString()) + rp).take(8).joinToString(",")
                }
            } catch (e: Exception) {
                val c = (e as? ApiError)?.code ?: ""
                val hint = when {
                    c == "preview-timeout" || c == "preview-eof" || c == "preview-network" || c == "preview-http-404" || c == "preview-http-400" || c == "preview-http-426" ||
                        c.startsWith("preview-http-5") -> wsUpgradeHint()
                    c == "preview-http-401" -> L.t("宿主认为这台手机的凭据无效：请在「设备」里重新配对。", "The host considers this phone's credential invalid: pair again under Devices.")
                    c == "preview-http-403" -> L.t("宿主拒绝了预览：这台设备可能没有「查看 / 管理」权限，或这个端口属于 DSH 自身（打开网页版请用「DSH 网页版」）。", "The host refused the preview: this device may lack View/Manage permission, or the port belongs to DSH itself (use \"DSH web UI\").")
                    c == "preview-local-port-busy" -> null
                    else -> null
                }
                fail(e, if (c == "preview-timeout") L.t("预览通道 15 秒内没有建立", "The preview channel didn't open within 15 s") else L.t("预览通道没有建立", "The preview channel didn't open"), hint)
            }
        }
    }

    fun openWebapp(path: String = "/") {
        openError = null; resetPageState(); busy = true; showStart = false
        step(L.t("正在向电脑查询 DSH 网页版地址（/host-web）…", "Asking the computer for the DSH web UI address (/host-web)…"))
        scope.launch {
            try {
                val hw = hardTimeout(HOST_TIMEOUT_MS, L.t("15 秒内没有收到电脑对 /host-web 的回复：电脑可能离线，或当前线路很慢 / 不通。", "No reply to /host-web from the computer within 15 s: it may be offline, or the current route is slow / down.")) { api.hostWeb() }
                hostWebInfo = hw.entries.filter { it.key != "token" }.joinToString(", ") { "${it.key}=${it.value}" } + (if (hw.str("token").isNotBlank()) ", token=(${hw.str("token").length} chars)" else ", token=—")
                if (!hw.bool("available")) throw ApiError(0, "host-web-unavailable", when (hw.str("reason")) {
                    "no-port" -> L.t("宿主没有开 web 端口", "The host has no web port open")
                    "no-launch-token" -> L.t("宿主没有提供网页版登录令牌（老版本宿主或网页版认证未启用）", "The host did not provide a web login token (old host, or web auth not enabled)")
                    else -> L.t("宿主网页版不可用：", "Host web UI unavailable: ") + hw.str("reason") }).also { it.endpoint = "/host-web" }
                step(L.t("网页版在电脑端口 ${hw.int("port")}", "Web UI is on computer port ${hw.int("port")}"))
                busy = false
                openPreview("localhost", hw.int("port"), "http", path, webapp = true, firstLoadPath = "/?token=" + hw.str("token"))
            } catch (e: Exception) {
                fail(e, if (e is StepTimeout) L.t("电脑没有回复", "The computer didn't reply") else L.t("打不开 DSH 网页版", "Can't open the DSH web UI"))
            }
        }
    }

    /** 经宿主 HTTP 代理：建管道 → 试握 → 检查代理有应答 → 设置 WebView 代理 → then()。 */
    fun ensureHostProxy(then: () -> Unit) {
        val port = hostProxyPort.toIntOrNull()?.takeIf { it in 1..65535 }
        if (port == null) {
            openError = OpenError(L.t("还没有设置宿主代理端口", "Host proxy port not set"), L.t("「经 DSH 宿主」需要宿主本机上有一个 HTTP 代理。", "\"Via DSH host\" needs an HTTP proxy running on the host."), "no-proxy-port", hostProxyHowTo(), proxySetup = true)
            showStart = false; busy = false; return
        }
        if (!proxySupported) {
            openError = OpenError(L.t("这台手机的 WebView 不支持设置代理", "This phone's WebView can't use a proxy"), L.t("需要较新的 Android System WebView / Chrome（支持 PROXY_OVERRIDE）。请在应用商店更新 WebView 后重试，或改用「手机直连」。", "A newer Android System WebView / Chrome (with PROXY_OVERRIDE) is required. Update WebView from the app store, or use \"Phone direct\"."), "proxy-override-unsupported")
            showStart = false; busy = false; return
        }
        val hp = hostProxy
        if (hp != null && hp.targetPort == port && proxyApplied) { then(); return }
        openError = null; busy = true; showStart = false
        step(L.t("正在经加密通道连接宿主代理 localhost:$port …", "Connecting to the host proxy localhost:$port through the encrypted channel…"))
        scope.launch {
            try {
                val np = withContext(Dispatchers.IO) {
                    hp?.close()
                    val p = api.previewProxy(port, "localhost", "http", false, preferredLocalPort = 0) { msg -> addSubError("proxy pipe: $msg") }
                    p.probe()?.let { p.close(); throw it }
                    p.checkHttpProxy()?.let { p.close(); throw ApiError(0, "host-proxy-unreachable", it) }
                    p
                }
                hostProxy = np
                step(L.t("宿主代理有应答（${np.proxyCheckLine}），正在设置 WebView 代理…", "Host proxy answered (${np.proxyCheckLine}); setting WebView proxy…"))
                ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule("127.0.0.1:${np.localPort}").build(), mainExec) {
                    proxyApplied = true; busy = false
                    step(L.t("已切到经 DSH 宿主", "Now routing via DSH host"))
                    then()
                }
            } catch (e: Exception) {
                val c = (e as? ApiError)?.code ?: ""
                fail(e, L.t("连不上宿主代理", "Can't reach the host proxy"),
                    if (c == "host-proxy-unreachable") hostProxyHowTo() else if (c.startsWith("preview-")) wsUpgradeHint() else null, proxySetup = c == "host-proxy-unreachable")
            }
        }
    }

    fun openWeb(url: String) {
        showStart = false
        if (route == "host") ensureHostProxy { load(url) }
        else if (proxyApplied) { step(L.t("切回手机直连…", "Switching back to phone direct…")); clearHostProxy { load(url) } }
        else load(url)
    }

    fun openInput(raw: String) {
        focus.clearFocus()
        lastAction = { openInput(raw) }
        when (val t = BrowserUrl.classify(raw)) {
            is BrowserTarget.Port -> openPreview("localhost", t.port, "http", "/")
            is BrowserTarget.DshWeb -> {
                val p = proxy
                if (p != null && p.webapp) openPreview(p.targetHost, p.targetPort, p.scheme, t.path, webapp = true) else openWebapp(t.path)
            }
            is BrowserTarget.Preview -> openPreview(t.host, t.port, t.scheme, t.path)
            is BrowserTarget.Web -> openWeb(t.url)
            is BrowserTarget.Invalid -> if (t.reason != "empty") toast(ctx, L.t("看不懂这个地址：请输入端口（如 5173）、localhost:3000/路径，或完整网址", "Can't read that address: enter a port (e.g. 5173), localhost:3000/path, or a full URL"))
        }
    }

    fun goHome() {
        webView?.stopLoading(); resetPageState(); openError = null; busy = false; status = ""
        showStart = true; currentUrl = ""; pageTitle = ""; address = TextFieldValue("")
        clearHistoryOnBlank = true; webView?.loadUrl("about:blank")
        bookmarks = BrowserBook.bookmarks(); history = BrowserBook.history()
    }
    fun retry() {
        failure = null; openError = null
        val a = lastAction
        if (a != null) a() else webView?.reload()
    }
    fun setRoute(r: String) {
        if (r == route) return
        route = r; store.browserRoute = r
        toast(ctx, L.t("公网网址：", "Public URLs: ") + routeLabel(r))
        // 当前是公网页面：按新线路重开
        val cur = currentUrl
        if (!showStart && cur.isNotBlank() && !isPreviewUrl(cur) && cur.startsWith("http")) openWeb(cur)
        else if (r == "direct" && proxyApplied) clearHostProxy()
    }
    fun desktopUa(c: android.content.Context): String =
        WebSettings.getDefaultUserAgent(c).replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "")
    fun applyUa(w: WebView?) { w ?: return; w.settings.userAgentString = if (desktop) desktopUa(w.context) else null; w.settings.useWideViewPort = true; w.settings.loadWithOverviewMode = true }

    LaunchedEffect(currentUrl) { bookmarked = BrowserBook.isBookmarked(displayOf(currentUrl)) }
    BackHandler(enabled = findOpen || canBack || !showStart) {
        when { findOpen -> { findOpen = false; webView?.clearMatches() }; canBack -> webView?.goBack(); else -> goHome() }
    }

    val subtitle = if (showStart) L.t("输入端口或网址", "Enter a port or URL") else kindLabel(pageKind) + (if (pageTitle.isNotBlank()) " · $pageTitle" else "")
    ScreenScaffold(L.t("内置浏览器", "Browser"), subtitle = subtitle,
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { copyDiag() }) { Icon(Icons.Default.BugReport, L.t("复制诊断", "Copy diagnostics")) }
            Box {
                IconButton(onClick = { moreMenu = true }) { Icon(Icons.Default.MoreVert, L.t("更多", "More")) }
                DropdownMenu(moreMenu, { moreMenu = false }) {
                    val disp = displayOf(currentUrl)
                    val hasPage = !showStart && disp.isNotBlank()
                    DropdownMenuItem(text = { Text(L.t("复制当前链接", "Copy link")) }, leadingIcon = { Icon(Icons.Default.Link, null) }, enabled = hasPage, onClick = {
                        moreMenu = false; copyText(ctx, "URL", disp); toast(ctx, L.t("已复制链接", "Link copied")) })
                    DropdownMenuItem(text = { Text(L.t("分享链接", "Share link")) }, leadingIcon = { Icon(Icons.Default.Share, null) }, enabled = hasPage, onClick = {
                        moreMenu = false
                        try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, disp).putExtra(Intent.EXTRA_SUBJECT, pageTitle), L.t("分享链接", "Share link"))) } catch (_: Exception) {} })
                    DropdownMenuItem(text = { Text(L.t("在系统浏览器打开", "Open in system browser")) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) }, enabled = hasPage, onClick = {
                        moreMenu = false
                        if (pageKind == "pc") toast(ctx, L.t("这是电脑上的页面，只能经加密通道在内置浏览器里看", "This page is on your computer; it can only be viewed here through the encrypted channel"))
                        else try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(disp))) } catch (_: Exception) { toast(ctx, L.t("没有可用的浏览器", "No browser available")) } })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(if (bookmarked) L.t("移除书签", "Remove bookmark") else L.t("添加书签", "Add bookmark")) }, leadingIcon = { Icon(if (bookmarked) Icons.Default.Star else Icons.Default.StarBorder, null) }, enabled = hasPage, onClick = {
                        moreMenu = false; bookmarked = BrowserBook.toggleBookmark(pageTitle.ifBlank { disp }, disp); bookmarks = BrowserBook.bookmarks()
                        toast(ctx, if (bookmarked) L.t("已加入书签", "Bookmarked") else L.t("已移除书签", "Bookmark removed")) })
                    DropdownMenuItem(text = { Text(L.t("书签", "Bookmarks")) }, leadingIcon = { Icon(Icons.Default.Bookmarks, null) }, onClick = { moreMenu = false; bookmarks = BrowserBook.bookmarks(); bookmarksDialog = true })
                    DropdownMenuItem(text = { Text(L.t("历史记录", "History")) }, leadingIcon = { Icon(Icons.Default.History, null) }, onClick = { moreMenu = false; history = BrowserBook.history(); historyDialog = true })
                    DropdownMenuItem(text = { Text(L.t("页内查找", "Find in page")) }, leadingIcon = { Icon(Icons.Default.Search, null) }, enabled = hasPage, onClick = { moreMenu = false; findOpen = true })
                    DropdownMenuItem(text = { Text(L.t("电脑版网站", "Desktop site")) }, leadingIcon = { Icon(Icons.Default.DesktopWindows, null) },
                        trailingIcon = { Checkbox(desktop, null) }, onClick = {
                            moreMenu = false; desktop = !desktop; store.browserDesktop = desktop; applyUa(webView); if (!showStart) webView?.reload() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(L.t("公网网址：手机直连", "Public URLs: phone direct")) }, leadingIcon = { Icon(Icons.Default.PhoneAndroid, null) },
                        trailingIcon = { RadioButton(route == "direct", null) }, onClick = { moreMenu = false; setRoute("direct") })
                    DropdownMenuItem(text = { Text(L.t("公网网址：经 DSH 宿主", "Public URLs: via DSH host")) }, leadingIcon = { Icon(Icons.Default.Dns, null) },
                        trailingIcon = { RadioButton(route == "host", null) }, onClick = { moreMenu = false; setRoute("host") })
                    DropdownMenuItem(text = { Text(L.t("宿主代理端口：", "Host proxy port: ") + hostProxyPort.ifBlank { L.t("未设置", "not set") }) }, leadingIcon = { Icon(Icons.Default.SettingsEthernet, null) }, onClick = { moreMenu = false; proxyPortDialog = true })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(L.t("服务器浏览器", "Server browser")) }, leadingIcon = { Icon(Icons.Default.Computer, null) }, onClick = { moreMenu = false; Nav.root(Route.ServerBrowser) })
                    DropdownMenuItem(text = { Text(L.t("复制诊断", "Copy diagnostics")) }, leadingIcon = { Icon(Icons.Default.BugReport, null) }, onClick = { moreMenu = false; copyDiag() })
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    IconButton(onClick = { webView?.goBack() }, enabled = canBack && !showStart) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("后退", "Back")) }
                    IconButton(onClick = { webView?.goForward() }, enabled = canFwd && !showStart) { Icon(Icons.AutoMirrored.Filled.ArrowForward, L.t("前进", "Forward")) }
                    if (loadingPage || busy) IconButton(onClick = { webView?.stopLoading(); loadingPage = false; if (busy) { busy = false; step(L.t("已停止", "Stopped")) } }) { Icon(Icons.Default.Close, L.t("停止加载", "Stop")) }
                    else IconButton(onClick = { resetPageState(); if (openError != null) retry() else webView?.reload() }, enabled = !showStart) { Icon(Icons.Default.Refresh, L.t("刷新", "Reload")) }
                    IconButton(onClick = { goHome() }) { Icon(Icons.Default.Home, L.t("主页", "Home")) }
                    IconButton(onClick = {
                        val d = displayOf(currentUrl); if (d.isBlank() || showStart) return@IconButton
                        bookmarked = BrowserBook.toggleBookmark(pageTitle.ifBlank { d }, d); bookmarks = BrowserBook.bookmarks()
                        toast(ctx, if (bookmarked) L.t("已加入书签", "Bookmarked") else L.t("已移除书签", "Bookmark removed"))
                    }, enabled = !showStart && currentUrl.isNotBlank()) { Icon(if (bookmarked) Icons.Default.Star else Icons.Default.StarBorder, L.t("书签", "Bookmark")) }
                }
            }
        }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // 地址栏：左侧图标 = 当前页面走哪条线路（点开可切换公网线路）
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    val icon = when (pageKind) { "pc" -> Icons.Default.EnhancedEncryption; "host" -> Icons.Default.Dns; "direct" -> Icons.Default.PhoneAndroid
                        else -> if (route == "host") Icons.Default.Dns else Icons.Default.Language }
                    FilledTonalIconButton(onClick = { routeMenu = true }) { Icon(icon, kindLabel(pageKind)) }
                    DropdownMenu(routeMenu, { routeMenu = false }) {
                        Text(L.t("当前页面：", "This page: ") + kindLabel(pageKind), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(L.t("公网网址：手机直连", "Public URLs: phone direct")) }, leadingIcon = { Icon(Icons.Default.PhoneAndroid, null) },
                            trailingIcon = { RadioButton(route == "direct", null) }, onClick = { routeMenu = false; setRoute("direct") })
                        DropdownMenuItem(text = { Text(L.t("公网网址：经 DSH 宿主", "Public URLs: via DSH host")) }, leadingIcon = { Icon(Icons.Default.Dns, null) },
                            trailingIcon = { RadioButton(route == "host", null) }, onClick = { routeMenu = false; setRoute("host") })
                        DropdownMenuItem(text = { Text(L.t("宿主代理端口：", "Host proxy port: ") + hostProxyPort.ifBlank { L.t("未设置", "not set") }) }, leadingIcon = { Icon(Icons.Default.SettingsEthernet, null) }, onClick = { routeMenu = false; proxyPortDialog = true })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(L.t("DSH 网页版", "DSH web UI")) }, leadingIcon = { Icon(Icons.Default.Dashboard, null) }, onClick = { routeMenu = false; lastAction = { openWebapp() }; openWebapp() })
                        store.recentPorts.split(',').filter { it.isNotBlank() }.forEach { p ->
                            DropdownMenuItem(text = { Text("localhost:$p") }, leadingIcon = { Icon(Icons.Default.Lan, null) }, onClick = { routeMenu = false; openInput(p) })
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(address, { address = it }, Modifier.weight(1f).onFocusChanged { f ->
                        if (f.isFocused && !addressFocused) address = address.copy(selection = TextRange(0, address.text.length))
                        if (!f.isFocused && addressFocused) address = TextFieldValue(displayOf(currentUrl))
                        addressFocused = f.isFocused
                    }, singleLine = true, shape = MaterialTheme.shapes.large,
                    placeholder = { Text(L.t("端口 / localhost:3000 / 网址", "Port / localhost:3000 / URL"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { openInput(address.text) }),
                    trailingIcon = if (addressFocused && address.text.isNotEmpty()) ({ IconButton(onClick = { address = TextFieldValue("") }) { Icon(Icons.Default.Clear, L.t("清空", "Clear")) } }) else null)
                IconButton(onClick = { openInput(address.text) }, enabled = address.text.isNotBlank() && !busy) { Icon(Icons.AutoMirrored.Filled.ArrowForward, L.t("打开", "Open")) }
            }
            // 进度：动作进行中（查询 / 建通道）是不定进度，页面加载是确定进度
            if (busy || (loadingPage && progress < 100)) {
                if (busy || progress <= 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (busy && status.isNotBlank()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (findOpen) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(findQuery, { findQuery = it; if (it.isBlank()) { webView?.clearMatches(); findResult = "" } else webView?.findAllAsync(it) }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(L.t("页内查找", "Find in page")) }, supportingText = if (findResult.isNotBlank()) ({ Text(findResult) }) else null)
                IconButton(onClick = { webView?.findNext(false) }, enabled = findQuery.isNotBlank()) { Icon(Icons.Default.KeyboardArrowUp, L.t("上一个", "Previous")) }
                IconButton(onClick = { webView?.findNext(true) }, enabled = findQuery.isNotBlank()) { Icon(Icons.Default.KeyboardArrowDown, L.t("下一个", "Next")) }
                IconButton(onClick = { findOpen = false; findQuery = ""; findResult = ""; webView?.clearMatches() }) { Icon(Icons.Default.Close, L.t("关闭查找", "Close find")) }
            }
            openError?.let { e ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))) {
                    Column(Modifier.padding(14.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(e.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                        SelectionContainer { Text(e.detail, style = MaterialTheme.typography.bodySmall) }
                        e.hint?.let { h -> Spacer(Modifier.height(6.dp)); SelectionContainer { Text(h, style = MaterialTheme.typography.bodySmall, fontFamily = if (h.contains("proxy_http_version")) FontFamily.Monospace else null, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StatusChip(e.code, ok = false) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { retry() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("重试", "Retry")) }
                            OutlinedButton(onClick = { copyDiag() }) { Text(L.t("复制诊断", "Copy diagnostics")) }
                            if (e.proxySetup) OutlinedButton(onClick = { proxyPortDialog = true }) { Text(L.t("设置代理端口", "Set proxy port")) }
                            if (e.code == "no-proxy-port" || e.code == "proxy-override-unsupported") TextButton(onClick = { setRoute("direct"); retry() }) { Text(L.t("改用手机直连", "Use phone direct")) }
                        }
                    }
                }
            }
            // 主文档打开了但内容没渲染 / 有资源经通道失败（网络层错误、管道失败、5xx；4xx 与 console 错误只进诊断，
            // 因为 DSH 网页版正常时也会有几条 403 —— 沙箱实测）
            val seriousErrors = subErrors.filter { it.startsWith("ERR") || it.startsWith("pipe") || it.startsWith("HTTP 5") }
            val showWarn = !showStart && failure == null && openError == null && !warnDismissed && !loadingPage &&
                (blank || (pageKind == "pc" && seriousErrors.isNotEmpty()))
            if (showWarn) {
                val first = seriousErrors.firstOrNull() ?: subErrors.firstOrNull() ?: consoleErrors.firstOrNull()
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f))) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (blank) L.t("页面已打开，但内容没渲染出来", "The page opened, but its content didn't render")
                                else L.t("页面有 ${seriousErrors.size} 个资源经通道加载失败", "${seriousErrors.size} resources failed to load through the channel"),
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { warnDismissed = true }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, L.t("关闭", "Dismiss"), Modifier.size(16.dp)) }
                        }
                        if (blank) Text(L.t("常见原因：页面脚本 / 样式 / WebSocket 经通道加载失败，或中转线路不支持预览通道升级。", "Common causes: scripts / styles / WebSocket failed through the channel, or the relay route doesn't support the preview upgrade."), style = MaterialTheme.typography.bodySmall)
                        first?.let { SelectionContainer { Text(BrowserUrl.stripToken(it), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { copyDiag() }) { Text(L.t("复制诊断", "Copy diagnostics")) }
                            TextButton(onClick = { resetPageState(); webView?.reload() }) { Text(L.t("重试", "Retry")) }
                        }
                    }
                }
            }
            httpWarn?.takeIf { failure == null && !showStart }?.let { w ->
                InfoBanner(L.t("页面返回 HTTP ${w.http}", "Page returned HTTP ${w.http}") + (if (w.desc.isNotBlank()) " · ${w.desc}" else "") + (if (w.code.isNotBlank()) " · ${w.code}" else ""), "warn",
                    action = { TextButton(onClick = { copyDiag() }) { Text(L.t("复制诊断", "Copy")) } })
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
                            settings.builtInZoomControls = true; settings.displayZoomControls = false
                            settings.allowFileAccess = false
                            settings.userAgentString = if (desktop) desktopUa(c) else null
                            settings.useWideViewPort = true; settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            WebView.setWebContentsDebuggingEnabled(com.qdmz.dsh.BuildConfig.DEBUG)
                            setFindListener { active, num, _ -> findResult = if (num == 0) L.t("无匹配", "No matches") else "${active + 1}/$num" }
                            setDownloadListener { url, _, _, _, _ -> try { c.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (_: Exception) {} }
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    pageTitle = title?.takeIf { !it.startsWith("DSH-PREVIEW-ERROR") && !it.startsWith("localhost:") && it != "about:blank" } ?: ""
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
                                    if (request.isForMainFrame != true) return false
                                    val scheme = u.scheme ?: ""
                                    if (scheme !in setOf("http", "https")) {
                                        if (scheme in setOf("about", "data", "blob", "javascript")) return false
                                        try { c.startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                                        return true
                                    }
                                    val host = u.host ?: return false
                                    val s = u.toString()
                                    // 本机预览代理自己的地址：照常走
                                    if (isPreviewUrl(s)) return false
                                    // 页面里指向电脑别的端口 / 私网地址的链接：换一条预览通道打开
                                    if (BrowserUrl.isPreviewHost(host)) { main.post { lastAction = { openInput(s) }; openInput(s) }; return true }
                                    // 公网网址：在内置浏览器里按当前线路打开（不再踢到系统浏览器）
                                    if (route == "host" && !proxyApplied) { main.post { lastAction = { openWeb(s) }; openWeb(s) }; return true }
                                    if (route == "direct" && proxyApplied) { main.post { openWeb(s) }; return true }
                                    return false
                                }
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    loadingPage = true; blank = false; blankInfo = ""
                                    if (url != null && url != "about:blank") { currentUrl = url; if (!addressFocused) address = TextFieldValue(displayOf(url)) }
                                }
                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    canBack = view?.canGoBack() == true; canFwd = view?.canGoForward() == true
                                    if (url != null && url != "about:blank") { currentUrl = url; if (!addressFocused) address = TextFieldValue(displayOf(url)) }
                                }
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loadingPage = false; canBack = view?.canGoBack() == true; canFwd = view?.canGoForward() == true
                                    if (url == null || url == "about:blank") {
                                        if (clearHistoryOnBlank) { clearHistoryOnBlank = false; view?.clearHistory(); canBack = false; canFwd = false }
                                        return
                                    }
                                    currentUrl = url
                                    if (!addressFocused) address = TextFieldValue(displayOf(url))
                                    if (busy.not()) status = ""
                                    val disp = displayOf(url)
                                    if (failure == null && !(pageTitle.isBlank() && disp.isBlank())) { BrowserBook.addHistory(pageTitle.ifBlank { disp }, disp) }
                                    pendingPath?.let { p -> pendingPath = null; if (isPreviewUrl(url)) proxy?.let { view?.loadUrl(it.url(p)); return } }
                                    // 空白检测：3 秒后看 body；仍空白 8 秒再看一次
                                    val gen = ++pageGen
                                    scope.launch {
                                        for (wait in listOf(3000L, 5000L)) {
                                            delay(wait)
                                            if (gen != pageGen) return@launch
                                            val w = webView ?: return@launch
                                            val r = kotlinx.coroutines.suspendCancellableCoroutine<String> { cont -> w.evaluateJavascript(BLANK_JS) { v -> if (cont.isActive) cont.resumeWith(Result.success(v ?: "")) } }
                                            if (gen != pageGen) return@launch
                                            val v = r.trim('"')
                                            blankInfo = v
                                            val parts = v.split(',')
                                            val isBlank = v == "nobody" || (parts.size >= 3 && (parts[0].toIntOrNull() ?: 99) < 3 && (parts[2].toIntOrNull() ?: 1) == 0 && (parts[1].toIntOrNull() ?: 99) <= 8)
                                            blank = isBlank
                                            if (!isBlank) return@launch
                                        }
                                        step(L.t("页面加载完成但内容为空（$blankInfo）", "Page finished but rendered empty ($blankInfo)"))
                                    }
                                }
                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, err: WebResourceError?) {
                                    if (request?.isForMainFrame != true) {
                                        subErrors += "ERR ${err?.errorCode ?: 0} ${err?.description ?: ""} · ${request?.url?.toString()?.take(200) ?: ""}"
                                        if (subErrors.size > 40) subErrors.removeAt(0)
                                        return
                                    }
                                    loadingPage = false
                                    failure = PageFailure(0, "ERR ${err?.errorCode ?: 0}", err?.description?.toString() ?: "", request.url?.toString() ?: "")
                                    step("✗ ERR ${err?.errorCode ?: 0} ${err?.description ?: ""}")
                                }
                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, resp: WebResourceResponse?) {
                                    if (resp == null) return
                                    if (request?.isForMainFrame != true) {
                                        subErrors += "HTTP ${resp.statusCode} · ${request?.url?.toString()?.take(200) ?: ""}"
                                        if (subErrors.size > 40) subErrors.removeAt(0)
                                        return
                                    }
                                    // 页面本身（宿主失败页 / App 诊断页 / dev server 错误页）照常显示，顶部给一条可复制的提示
                                    httpWarn = PageFailure(resp.statusCode, resp.responseHeaders?.get("X-Dsh-Preview-Error")?.let { "preview-pipe $it" } ?: "", resp.reasonPhrase ?: "", request.url?.toString() ?: "")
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
                            f.desc.contains("TUNNEL") || f.desc.contains("PROXY") -> L.t("经 DSH 宿主的代理没有接通这个网站：宿主上的代理可能没运行、不能上网，或拒绝了这个地址。", "The proxy on the DSH host didn't connect to this site: it may not be running, may be offline, or refused this address.")
                            pageKind == "pc" && (f.desc.contains("CONNECTION_REFUSED") || f.desc.contains("EMPTY_RESPONSE") || f.desc.contains("CONNECTION_RESET")) ->
                                L.t("手机本机的预览代理没有给出响应：预览管道可能中途断开，或电脑上的服务停了。", "The phone's local preview proxy gave no response: the preview pipe may have dropped, or the service on the computer stopped.")
                            f.desc.contains("NAME_NOT_RESOLVED") -> L.t("找不到这个网站（域名解析失败）。检查网址，或切换线路。", "Site not found (DNS failed). Check the URL or switch route.")
                            f.desc.contains("TIMED_OUT") -> L.t("加载超时：当前线路较慢或目标离线。", "Timed out: the route is slow or the target is offline.")
                            f.desc.contains("CLEARTEXT") -> L.t("系统禁止明文 http：请改用 https 地址。", "Cleartext http is blocked by the system: use an https address.")
                            else -> L.t("WebView 报告加载失败。", "WebView reported a load failure.")
                        }, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusChip(if (f.http > 0) "HTTP ${f.http}" else L.t("无 HTTP 响应", "No HTTP response"), ok = false)
                            StatusChip(f.code, ok = false)
                            StatusChip(kindLabel(pageKind))
                            proxy?.lastHostCode?.takeIf { it.isNotBlank() && pageKind == "pc" }?.let { StatusChip(L.t("宿主：", "Host: ") + it, ok = false) }
                        }
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Text(listOfNotNull(f.desc.ifBlank { null }, BrowserUrl.stripToken(f.url), proxy?.takeIf { pageKind == "pc" }?.let { L.t("端点 ", "Endpoint ") + it.endpoint }).joinToString("\n"),
                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { failure = null; retry() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("重试", "Retry")) }
                            OutlinedButton(onClick = { copyDiag() }) { Text(L.t("复制诊断信息", "Copy diagnostics")) }
                        }
                    }
                }
                if (showStart) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(8.dp)) {
                        InfoBanner(L.t("地址栏可输入：端口（如 5173）或 localhost:3000/路径、私网地址 → 经加密通道打开电脑上的网页；其它网址（如 example.com）→ 按左侧图标选的线路打开：手机直连，或经 DSH 宿主上的代理。",
                            "Address bar accepts: a port (e.g. 5173), localhost:3000/path or a private address → opened on your computer through the encrypted channel; any other URL (e.g. example.com) → opened via the route chosen by the left icon: phone direct, or through a proxy on the DSH host."), "info")
                        NavRow(Icons.Default.Computer, L.t("服务器浏览器", "Server browser"), L.t("宿主服务器上常驻的 Chromium：实时查看、点击、输入，DSH agent 经 Playwright MCP 操作同一个浏览器", "A Chromium running on the host server: watch, tap and type live; the DSH agent drives the same browser via Playwright MCP")) { Nav.root(Route.ServerBrowser) }
                        NavRow(Icons.Default.Dashboard, L.t("打开 DSH 网页版", "Open DSH web UI"), L.t("电脑上 DSH 的完整管理界面，含全部插件页面（需要「管理」权限）", "The full DSH admin UI on your computer, including all plugin pages (requires Manage permission)")) { lastAction = { openWebapp() }; openWebapp() }
                        NavRow(if (route == "host") Icons.Default.Dns else Icons.Default.PhoneAndroid, L.t("公网网址线路：", "Public URL route: ") + routeLabel(route),
                            if (route == "host") (if (hostProxyPort.isBlank()) L.t("还没设置宿主代理端口，点此设置", "Host proxy port not set — tap to set") else L.t("宿主本机代理端口 $hostProxyPort · 点此修改", "Host proxy port $hostProxyPort · tap to change"))
                            else L.t("网页由手机直接上网打开。点左上图标可切到「经 DSH 宿主」", "Pages load over the phone's own network. Tap the icon at top-left to switch to \"Via DSH host\"")) {
                            if (route == "host") proxyPortDialog = true else routeMenu = true
                        }
                        if (bookmarks.isNotEmpty()) {
                            SectionHeader(L.t("书签", "Bookmarks"))
                            bookmarks.take(12).forEach { b -> NavRow(Icons.Default.Star, b.t.ifBlank { b.u }, b.u) { openInput(b.u) } }
                        }
                        if (history.isNotEmpty()) {
                            SectionHeader(L.t("最近访问", "Recent"))
                            history.take(8).forEach { h -> NavRow(Icons.Default.History, h.t.ifBlank { h.u }, h.u) { openInput(h.u) } }
                        }
                        val ports = store.recentPorts.split(',').filter { it.isNotBlank() }
                        if (ports.isNotEmpty()) {
                            SectionHeader(L.t("电脑端口", "Computer ports"))
                            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ports.forEach { p -> AssistChip(onClick = { openInput(p) }, label = { Text("localhost:$p") }, leadingIcon = { Icon(Icons.Default.Lan, null, Modifier.size(16.dp)) }) }
                            }
                        }
                    }
                }
                if (failure == null && !showStart && (busy || (loadingPage && progress < 30))) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(8.dp))
                            Text(if (busy) status else L.t("正在加载…", "Loading…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (proxyPortDialog) InputDialog(L.t("宿主代理端口", "Host proxy port"), hostProxyPort, L.t("宿主本机 HTTP 代理端口，如 7890 / 8888；留空 = 不用", "HTTP proxy port on the host, e.g. 7890 / 8888; empty = off"), number = true,
        onDismiss = { proxyPortDialog = false }) { v ->
        val p = v.filter(Char::isDigit).take(5)
        if (p.isNotBlank() && (p.toIntOrNull() ?: 0) !in 1..65535) { toast(ctx, L.t("端口无效", "Invalid port")); return@InputDialog }
        hostProxyPort = p; store.browserHostProxyPort = p
        if (proxyApplied || hostProxy != null) clearHostProxy()
        toast(ctx, if (p.isBlank()) L.t("已清除宿主代理端口", "Host proxy port cleared") else L.t("宿主代理端口：$p", "Host proxy port: $p"))
        if (openError?.proxySetup == true || openError?.code == "no-proxy-port") retry()
    }
    if (bookmarksDialog) EntryListDialog(L.t("书签", "Bookmarks"), bookmarks, onDismiss = { bookmarksDialog = false }, onOpen = { bookmarksDialog = false; openInput(it.u) },
        onDelete = { e -> BrowserBook.saveBookmarks(BrowserBook.bookmarks().filter { it.u != e.u }); bookmarks = BrowserBook.bookmarks(); bookmarked = BrowserBook.isBookmarked(displayOf(currentUrl)) }, onClear = null)
    if (historyDialog) EntryListDialog(L.t("历史记录", "History"), history, onDismiss = { historyDialog = false }, onOpen = { historyDialog = false; openInput(it.u) },
        onDelete = { e -> BrowserBook.saveHistory(BrowserBook.history().filter { it.u != e.u }); history = BrowserBook.history() },
        onClear = { BrowserBook.saveHistory(emptyList()); history = emptyList(); toast(ctx, L.t("已清空历史记录", "History cleared")) })
}

@Composable
private fun EntryListDialog(title: String, items: List<BrowserEntry>, onDismiss: () -> Unit, onOpen: (BrowserEntry) -> Unit, onDelete: (BrowserEntry) -> Unit, onClear: (() -> Unit)?) {
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            if (items.isEmpty()) Text(L.t("还没有记录", "Nothing yet"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                items.forEach { e ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(e) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.t.ifBlank { e.u }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (e.at > 0) fmt.format(Date(e.at)) + " · " else "") + e.u, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onDelete(e) }) { Icon(Icons.Default.DeleteOutline, L.t("删除", "Delete")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L.t("关闭", "Close")) } },
        dismissButton = if (onClear != null && items.isNotEmpty()) ({ TextButton(onClick = { onClear() }) { Text(L.t("清空", "Clear all"), color = MaterialTheme.colorScheme.error) } }) else null)
}
