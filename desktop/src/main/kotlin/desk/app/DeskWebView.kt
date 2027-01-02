package com.qdmz.dsh.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.DshCard
import com.qdmz.dsh.ui.components.InfoBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cef.CefApp
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefBeforeDownloadCallback
import org.cef.callback.CefDownloadItem
import org.cef.callback.CefDownloadItemCallback
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefDownloadHandlerAdapter
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandler
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import java.awt.BorderLayout
import java.io.File
import javax.swing.JPanel
import javax.swing.SwingUtilities

// 内嵌浏览器的两个偏好（存 dsh_prefs）：总用系统浏览器；内嵌浏览器经 DSH 宿主上网。
object DeskWebPrefs {
    private val prefs get() = android.content.DesktopContext.getSharedPreferences("dsh_prefs", 0)
    private var _system by mutableStateOf(prefs.getBoolean("desk_web_system", false))
    private var _viaHost by mutableStateOf(prefs.getBoolean("desk_web_via_host", false))
    var preferSystem: Boolean
        get() = _system
        set(v) { _system = v; prefs.edit().putBoolean("desk_web_system", v).apply() }
    var viaHost: Boolean
        get() = _viaHost
        set(v) { _viaHost = v; prefs.edit().putBoolean("desk_web_via_host", v).apply() }
    // 本机能不能内嵌（平台支持且用户没选总用系统浏览器）。
    val embed: Boolean get() = !preferSystem && DeskCef.pin != null
}

// 一个内嵌网页（JCEF 浏览器实例）。
// @param allowOrigin 非空时是「受限页」（扩展页）：主框架只能停在这个源内，跳出去的链接交给系统浏览器，新窗口也一样。
//                    为空时是普通浏览器页：新窗口在本页打开。
class DeskWeb(val startUrl: String, private val allowOrigin: String? = null) {
    var url by mutableStateOf(startUrl); private set
    var title by mutableStateOf(""); private set
    var loading by mutableStateOf(false); private set
    var canBack by mutableStateOf(false); private set
    var canForward by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var lastDownload by mutableStateOf<String?>(null); private set

    private var client: CefClient? = null
    private var browser: CefBrowser? = null
    private var failedUrl: String? = null
    private val panel = JPanel(BorderLayout())

    private fun ui(block: () -> Unit) = SwingUtilities.invokeLater(block)

    // 允许主框架停留的地址：同源，或 about:blank / devtools。
    fun allowed(u: String): Boolean {
        val o = allowOrigin ?: return true
        return u.startsWith("$o/") || u == o || u.startsWith("about:") || u.startsWith("devtools:") || u.startsWith("data:")
    }

    fun attach(app: CefApp): JPanel {
        if (browser != null) return panel
        val c = app.createClient()
        c.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onAddressChange(b: CefBrowser, f: CefFrame, u: String) { if (f.isMain) ui { url = u; if (failedUrl != null && u != failedUrl) { error = null; failedUrl = null } } }
            override fun onTitleChange(b: CefBrowser, t: String) { ui { title = t } }
        })
        c.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadingStateChange(b: CefBrowser, isLoading: Boolean, back: Boolean, fwd: Boolean) {
                ui { loading = isLoading; canBack = back; canForward = fwd }
            }
            override fun onLoadError(b: CefBrowser, f: CefFrame, code: CefLoadHandler.ErrorCode, text: String?, failed: String?) {
                if (f.isMain && code != CefLoadHandler.ErrorCode.ERR_ABORTED) ui { failedUrl = failed; error = "${code.name} · ${failed ?: ""}" }
            }
        })
        c.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            override fun onBeforePopup(b: CefBrowser, f: CefFrame?, target: String?, name: String?): Boolean {
                val t = target ?: return true
                if (allowed(t) && allowOrigin == null) b.loadURL(t)
                else if (!allowed(t) && (t.startsWith("http://") || t.startsWith("https://"))) DeskShell.browse(t)
                else if (allowed(t)) b.loadURL(t)
                return true
            }
        })
        c.addRequestHandler(object : CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(b: CefBrowser, f: CefFrame, req: CefRequest, gesture: Boolean, redirect: Boolean): Boolean {
                if (!f.isMain || allowed(req.url)) return false
                if (req.url.startsWith("http://") || req.url.startsWith("https://")) DeskShell.browse(req.url)
                return true
            }
        })
        c.addDownloadHandler(object : CefDownloadHandlerAdapter() {
            override fun onBeforeDownload(b: CefBrowser, item: CefDownloadItem, suggested: String, cb: CefBeforeDownloadCallback): Boolean {
                val name = suggested.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }
                var f = File(DeskPaths.downloads, name); var i = 1
                while (f.exists()) { f = File(DeskPaths.downloads, name.substringBeforeLast('.') + " ($i)" + (if ('.' in name) "." + name.substringAfterLast('.') else "")); i++ }
                cb.Continue(f.absolutePath, false)
                return true
            }
            override fun onDownloadUpdated(b: CefBrowser, item: CefDownloadItem, cb: CefDownloadItemCallback) {
                if (item.isComplete) ui { lastDownload = item.fullPath; DeskShell.toast(L.t("已下载到 ", "Downloaded to ") + item.fullPath) }
            }
        })
        val br = c.createBrowser(startUrl, false, false)
        client = c; browser = br
        panel.add(br.uiComponent, BorderLayout.CENTER)
        return panel
    }

    fun load(u: String) { error = null; failedUrl = null; browser?.loadURL(u) ?: run { url = u } }
    fun back() { browser?.goBack() }
    fun forward() { browser?.goForward() }
    fun reload() { error = null; failedUrl = null; browser?.reload() }
    fun stop() { browser?.stopLoad() }
    fun zoom(delta: Double) { browser?.let { it.zoomLevel = if (delta == 0.0) 0.0 else (it.zoomLevel + delta).coerceIn(-5.0, 5.0) } }
    fun find(text: String, forward: Boolean = true) { val b = browser ?: return; if (text.isEmpty()) b.stopFinding(true) else b.find(text, forward, false, true) }
    fun devTools() { browser?.openDevTools() }
    fun currentUrl(): String? = browser?.url
    fun js(code: String) { browser?.let { it.executeJavaScript(code, it.url, 0) } }

    fun dispose() {
        val b = browser; val c = client
        browser = null; client = null
        try { b?.close(true) } catch (_: Throwable) {}
        try { c?.dispose() } catch (_: Throwable) {}
        panel.removeAll()
    }
}

// 内嵌网页区域：组件就绪时显示浏览器；还没下载时显示下载卡片（可改用系统浏览器）。
// 浏览器实例随 [web] 创建一次，离开页面时由调用方 dispose。
@Composable
fun DeskWebView(web: DeskWeb, modifier: Modifier = Modifier, onSystemBrowser: (() -> Unit)? = null) {
    var app by remember { mutableStateOf<CefApp?>(null) }
    val st = DeskCef.state
    LaunchedEffect(Unit) { DeskCef.refresh() }
    LaunchedEffect(st) {
        if (app == null && (st == DeskCef.St.Installed || st == DeskCef.St.Ready)) {
            app = try { withContext(Dispatchers.IO) { DeskCef.ensure() } } catch (_: Throwable) { null }
        }
    }
    val a = app
    if (a != null) {
        SwingPanel(modifier = modifier, factory = { web.attach(a) })
    } else Box(modifier, contentAlignment = Alignment.TopCenter) {
        DeskCefSetupCard(Modifier.widthIn(max = 640.dp).padding(16.dp), onSystemBrowser)
    }
}

// 「内嵌浏览器组件」下载 / 状态卡片（内嵌页与设置页共用）。
@Composable
fun DeskCefSetupCard(modifier: Modifier = Modifier, onSystemBrowser: (() -> Unit)? = null) {
    val st = DeskCef.state
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { DeskCef.refresh() }
    LaunchedEffect(busy) {
        if (busy) { try { withContext(Dispatchers.IO) { DeskCef.ensure() } } catch (_: Throwable) {} ; busy = false }
    }
    val sizeMb = (DeskCef.pin?.first ?: 0L) / 1_000_000
    DshCard(modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Language, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(L.t("内嵌浏览器", "Embedded browser"), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        when (st) {
            is DeskCef.St.Unsupported -> InfoBanner(st.why, "info")
            DeskCef.St.Unknown, DeskCef.St.NotInstalled -> Text(L.t("在本程序窗口里直接显示网页需要 Chromium 组件（约 $sizeMb MB，只下载一次，优先走国内镜像，SHA-256 校验）。也可以继续用系统浏览器打开。",
                "Showing pages inside this window needs the Chromium component (about $sizeMb MB, downloaded once, checksum-verified). You can keep using your system browser instead."), style = MaterialTheme.typography.bodySmall)
            is DeskCef.St.Downloading -> {
                val pct = if (st.total > 0) st.done.toFloat() / st.total else 0f
                LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(L.t("正在从 ${st.source} 下载 ${st.done / 1_000_000} / ${st.total / 1_000_000} MB", "Downloading from ${st.source}: ${st.done / 1_000_000} / ${st.total / 1_000_000} MB"), style = MaterialTheme.typography.labelSmall)
            }
            DeskCef.St.Extracting -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(L.t("正在解包…", "Extracting…"), style = MaterialTheme.typography.labelSmall) }
            DeskCef.St.Initializing -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(L.t("正在启动内嵌浏览器…", "Starting the embedded browser…"), style = MaterialTheme.typography.labelSmall) }
            DeskCef.St.Installed -> Text(L.t("组件已下载，打开内嵌页时启动。", "Component installed; it starts when you open an embedded page."), style = MaterialTheme.typography.bodySmall)
            DeskCef.St.Ready -> Text(L.t("已就绪（Chromium 146）。", "Ready (Chromium 146)."), style = MaterialTheme.typography.bodySmall)
            is DeskCef.St.Failed -> InfoBanner(L.t("内嵌浏览器不可用：", "Embedded browser unavailable: ") + st.msg, "error")
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canStart = st == DeskCef.St.NotInstalled || st == DeskCef.St.Unknown || st is DeskCef.St.Failed
            if (st !is DeskCef.St.Unsupported && canStart)
                Button(enabled = !busy, onClick = { busy = true }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text(if (st is DeskCef.St.Failed) L.t("重试", "Retry") else L.t("下载并启用", "Download and enable")) }
            onSystemBrowser?.let { OutlinedButton(onClick = it) { Icon(Icons.Default.OpenInBrowser, null); Spacer(Modifier.width(6.dp)); Text(L.t("用系统浏览器打开", "Open in system browser")) } }
        }
        if (st !is DeskCef.St.Unsupported) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(DeskWebPrefs.preferSystem, { DeskWebPrefs.preferSystem = it })
            Text(L.t("扩展页与浏览器页总是用系统浏览器打开", "Always open extensions and web pages in the system browser"), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// 内嵌页通用工具条：后退 / 前进 / 刷新或停止 / 地址 / 缩放 / 查找 / 系统浏览器 / 开发者工具。
@Composable
fun DeskWebToolbar(web: DeskWeb, editable: Boolean, onGo: (String) -> Unit = { web.load(it) }, extra: @Composable RowScope.() -> Unit = {}) {
    var text by remember(web) { mutableStateOf(web.url) }
    var editing by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    LaunchedEffect(web.url) { if (!editing) text = web.url }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { web.back() }, enabled = web.canBack) { Icon(Icons.Default.ArrowBack, L.t("后退", "Back")) }
            IconButton(onClick = { web.forward() }, enabled = web.canForward) { Icon(Icons.Default.ArrowForward, L.t("前进", "Forward")) }
            if (web.loading) IconButton(onClick = { web.stop() }) { Icon(Icons.Default.Close, L.t("停止", "Stop")) }
            else IconButton(onClick = { web.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Reload")) }
            if (editable) OutlinedTextField(text, { text = it; editing = true }, Modifier.weight(1f), singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { editing = false; onGo(text.trim()) }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                trailingIcon = { IconButton(onClick = { editing = false; onGo(text.trim()) }) { Icon(Icons.Default.ArrowCircleRight, L.t("打开", "Go")) } })
            else Text(web.title.ifBlank { web.url }, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, style = MaterialTheme.typography.bodySmall)
            IconButton(onClick = { findOpen = !findOpen; if (!findOpen) web.find("") }) { Icon(Icons.Default.Search, L.t("页内查找", "Find in page")) }
            IconButton(onClick = { web.zoom(-0.5) }) { Icon(Icons.Default.ZoomOut, L.t("缩小", "Zoom out")) }
            IconButton(onClick = { web.zoom(0.5) }) { Icon(Icons.Default.ZoomIn, L.t("放大", "Zoom in")) }
            extra()
        }
        if (web.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        if (findOpen) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(findText, { findText = it; web.find(it) }, Modifier.weight(1f), singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
                placeholder = { Text(L.t("查找", "Find")) })
            IconButton(onClick = { web.find(findText, false) }) { Icon(Icons.Default.KeyboardArrowUp, L.t("上一个", "Previous")) }
            IconButton(onClick = { web.find(findText, true) }) { Icon(Icons.Default.KeyboardArrowDown, L.t("下一个", "Next")) }
            IconButton(onClick = { findOpen = false; findText = ""; web.find("") }) { Icon(Icons.Default.Close, L.t("关闭", "Close")) }
        }
        web.error?.let { InfoBanner(L.t("页面加载失败：", "Page failed to load: ") + it, "error") }
    }
}
