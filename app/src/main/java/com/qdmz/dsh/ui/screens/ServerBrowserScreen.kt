package com.qdmz.dsh.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 服务器浏览器（v1.0.6）：DSH 宿主所在服务器上常驻的有界面 Chromium。
 * 经加密预览管道打开宿主 localhost:6080 的查看页（noVNC：触摸点击/拖动/双指滚动；文字经 CDP 输入，支持中文），
 * DSH agent 经 Playwright MCP（CDP 9222）操作同一个浏览器——遇到验证码时用户在这里接手。
 * 服务器端安装：host-tools/server-browser/install.sh。
 */
private enum class SbPhase { Connecting, NotInstalled, Degraded, Viewing, Failed }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ServerBrowserScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var proxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var phase by remember { mutableStateOf(SbPhase.Connecting) }
    var sbKind by remember { mutableStateOf("") }
    var stepText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<ServerBrowser.Status?>(null) }
    var mcpAdded by remember { mutableStateOf<Boolean?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var webKey by remember { mutableIntStateOf(0) }
    var pageError by remember { mutableStateOf("") }
    var moreMenu by remember { mutableStateOf(false) }
    var showStatus by remember { mutableStateOf(false) }
    var showDevPanel by remember { mutableStateOf(false) }
    var showHowTo by remember { mutableStateOf(false) }
    var showInstall by remember { mutableStateOf(false) }
    var addingMcp by remember { mutableStateOf(false) }
    // v1.1.8：没回应时唤醒 + 退避重试
    var waking by remember { mutableStateOf(false) }
    var skipWait by remember { mutableStateOf(false) }
    var wakeResult by remember { mutableStateOf<CompanionWake.Result?>(null) }
    var retries by remember { mutableIntStateOf(0) }

    fun checkMcp() {
        scope.launch {
            mcpAdded = try { ServerBrowser.findMcp(api.hostSettings())?.first?.let { it.str("url") == ServerBrowser.mcpUrl() } ?: false } catch (_: Exception) { null }
        }
    }

    fun refreshStatus(then: (ServerBrowser.Status) -> Unit = {}) {
        val p = proxy ?: return
        scope.launch {
            val st = withContext(Dispatchers.IO) { ServerBrowser.fetchStatus(p) }
            status = st; then(st)
        }
    }

    fun connect(forceView: Boolean = false, forceWake: Boolean = false) {
        if (forceWake) { webView?.destroy(); webView = null; val old = proxy; proxy = null; old?.let { Thread { it.close() }.start() } }
        phase = SbPhase.Connecting; error = ""; pageError = ""; retries = 0
        stepText = L.t("正在建立加密预览通道 → 宿主 localhost:${ServerBrowser.WEB_PORT}…", "Opening encrypted preview channel → host localhost:${ServerBrowser.WEB_PORT}…")
        scope.launch {
            try {
                val p = proxy ?: withContext(Dispatchers.IO) {
                    val np = api.previewProxy(ServerBrowser.WEB_PORT, preferredLocalPort = 0)
                    np.probe()?.let { np.close(); throw it }
                    np
                }
                proxy = p
                stepText = L.t("正在读取服务器浏览器状态…", "Reading server browser status…")
                var st = withContext(Dispatchers.IO) { ServerBrowser.fetchStatus(p) }
                // v1.1.8：没回应先唤醒（扩展包的唤醒器会顺带拉起服务器浏览器）+ 退避重试约 13 秒（6080 有 socket 激活，冷启动要几秒）
                if (!st.reachable && (forceWake || CompanionWake.retryable(st.reason))) {
                    waking = true; skipWait = false
                    stepText = L.t("服务器浏览器没有回应，正在唤醒…", "The server browser isn't answering — waking it up…")
                    try {
                        var got: CompanionWake.Result? = null
                        val w = async(Dispatchers.IO) { CompanionWake.wake(api).also { got = it } }
                        var last = st
                        val ok = CompanionWake.retry(cancelled = { skipWait }, onWait = { n, _ ->
                            retries = n
                            stepText = L.t("正在唤醒服务器浏览器…（第 $n 次重试，最多约 ${CompanionWake.BUDGET_MS / 1000} 秒）", "Waking the server browser… (retry $n, up to ~${CompanionWake.BUDGET_MS / 1000}s)")
                        }) { i -> if (i == 0) null else withContext(Dispatchers.IO) { ServerBrowser.fetchStatus(p) }.let { s -> if (s.reachable) s else { last = s; null } } }
                        st = if (ok != null) { w.cancel(); ok } else {
                            val wr = if (skipWait) { w.cancel(); got } else (kotlinx.coroutines.withTimeoutOrNull(12_000) { w.await() } ?: got)
                            wakeResult = wr
                            if (wr?.available == true && !skipWait) withContext(Dispatchers.IO) { ServerBrowser.fetchStatus(p) }.takeIf { it.reachable } ?: last else last
                        }
                        if (ok != null) wakeResult = got
                    } finally { waking = false }
                }
                status = st
                // v1.1.3：只有宿主确认「端口没服务」才算未安装；eof 先用对照端口分清线路截断还是 6080 不回话
                // v1.1.8：「未安装」只在唤醒器确认没有 /etc/dsh-browser 时才说，其它一律「可能未安装或未运行」
                var reason = if (st.reachable) "" else if (st.reason == "eof") DshCompanion.eofKind(withContext(Dispatchers.IO) { DshCompanion.diagnoseEof(api) }) else st.reason
                if (reason == "absent" && !CompanionWake.confirmsBrowserNotInstalled(wakeResult)) reason = "uncertain"
                if (reason == "uncertain" && CompanionWake.confirmsBrowserNotInstalled(wakeResult)) reason = "absent"
                sbKind = reason
                phase = when {
                    !st.reachable && (reason == "absent" || reason == "uncertain") -> SbPhase.NotInstalled
                    !st.reachable -> { error = st.error; SbPhase.Failed }
                    st.ok || forceView -> SbPhase.Viewing
                    else -> SbPhase.Degraded
                }
                if (phase == SbPhase.NotInstalled) error = st.error
                if (phase == SbPhase.Viewing) webKey++
                checkMcp()
            } catch (e: Exception) {
                error = (e as? ApiError)?.let { "${it.code}: ${it.hostMessage}" } ?: (e.message ?: e.javaClass.simpleName)
                sbKind = "pipe"
                phase = SbPhase.Failed
            }
        }
    }

    fun addMcp() {
        addingMcp = true
        scope.launch {
            try {
                val r = ServerBrowser.addMcp(api)
                if (r == null) { mcpAdded = true; toast(ctx, L.t("已把 Playwright MCP（browser）加到 DSH，新会话里即可使用", "Playwright MCP (browser) added to DSH; available in new sessions")) }
                else toast(ctx, r)
            } catch (e: Exception) {
                val msg = e.userText()
                toast(ctx, if (msg.contains("browser") || msg.contains("conflict", true) || msg.contains("占用")) msg + L.t("（可能已由 dsh-browser register-dsh 写入 profile）", " (it may already be registered by dsh-browser register-dsh)") else msg)
            } finally { addingMcp = false; checkMcp() }
        }
    }

    LaunchedEffect(Unit) { connect() }
    DisposableEffect(Unit) {
        onDispose { webView?.destroy(); webView = null; proxy?.let { p -> Thread { p.close() }.start() }; proxy = null }
    }
    BackHandler(enabled = showStatus || showHowTo || showInstall) { showStatus = false; showHowTo = false; showInstall = false }

    val st = status
    val subtitle = when (phase) {
        SbPhase.Viewing -> (st?.activeTitle?.ifBlank { null } ?: st?.activeUrl?.ifBlank { null } ?: L.t("宿主上的 Chromium", "Chromium on the host"))
        SbPhase.Connecting -> L.t("连接中…", "Connecting…")
        SbPhase.NotInstalled -> L.t("未安装", "Not installed")
        SbPhase.Degraded -> L.t("部分服务未运行", "Some services are down")
        SbPhase.Failed -> L.t("通道未建立", "Channel not open")
    }
    ScreenScaffold(L.t("服务器浏览器", "Server browser"), subtitle = subtitle, navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { if (phase == SbPhase.Viewing) { webView?.reload(); refreshStatus() } else connect() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            Box {
                IconButton(onClick = { moreMenu = true }) { Icon(Icons.Default.MoreVert, L.t("更多", "More")) }
                DropdownMenu(moreMenu, { moreMenu = false }) {
                    DropdownMenuItem(text = { Text(L.t("控制台 / 网络 / Cookie", "Console / Network / Cookies")) }, leadingIcon = { Icon(Icons.Default.BugReport, null) },
                        onClick = { moreMenu = false; showDevPanel = !showDevPanel })
                    DropdownMenuItem(text = { Text(L.t("状态详情", "Status details")) }, leadingIcon = { Icon(Icons.Default.Info, null) },
                        onClick = { moreMenu = false; refreshStatus(); showStatus = true })
                    DropdownMenuItem(text = { Text(if (mcpAdded == true) L.t("Playwright MCP 已加到 DSH", "Playwright MCP is in DSH") else L.t("把 Playwright MCP 加到 DSH", "Add Playwright MCP to DSH")) },
                        leadingIcon = { Icon(Icons.Default.Cable, null) }, enabled = mcpAdded != true && !addingMcp, onClick = { moreMenu = false; addMcp() })
                    DropdownMenuItem(text = { Text(L.t("在 DSH 里怎么让 agent 用", "How to use it from DSH")) }, leadingIcon = { Icon(Icons.Default.Psychology, null) },
                        onClick = { moreMenu = false; showHowTo = true })
                    DropdownMenuItem(text = { Text(L.t("服务器安装 / 管理命令", "Server install / admin commands")) }, leadingIcon = { Icon(Icons.Default.Terminal, null) },
                        onClick = { moreMenu = false; showInstall = true })
                    DropdownMenuItem(text = { Text(L.t("MCP 服务器", "MCP servers")) }, leadingIcon = { Icon(Icons.Default.Settings, null) },
                        onClick = { moreMenu = false; Nav.push(Route.Mcp) })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(L.t("重新连接", "Reconnect")) }, leadingIcon = { Icon(Icons.Default.Sync, null) }, onClick = {
                        moreMenu = false; webView?.destroy(); webView = null
                        val old = proxy; proxy = null; old?.let { Thread { it.close() }.start() }; connect()
                    })
                    DropdownMenuItem(text = { Text(L.t("复制诊断", "Copy diagnostics")) }, leadingIcon = { Icon(Icons.Default.BugReport, null) }, onClick = {
                        moreMenu = false
                        copyText(ctx, "DSH server browser", buildString {
                            append("phase=").append(phase).append('\n')
                            if (error.isNotBlank()) append("error=").append(error).append('\n')
                            if (pageError.isNotBlank()) append("page=").append(pageError).append('\n')
                            st?.raw?.let { append("status=").append(it.toString()).append('\n') }
                            proxy?.let { append(it.diagnostics()) }
                        })
                        toast(ctx, L.t("已复制诊断信息", "Diagnostics copied"))
                    })
                }
            }
        }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            if (showDevPanel) BrowserDevPanel(Modifier.fillMaxWidth().height(420.dp)) { showDevPanel = false }
            when (phase) {
                SbPhase.Connecting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        CircularProgressIndicator(); Spacer(Modifier.height(10.dp))
                        Text(stepText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (waking) TextButton(onClick = { skipWait = true }, enabled = !skipWait) { Text(L.t("不等了", "Stop waiting")) }
                    }
                }
                SbPhase.Failed -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    if (sbKind == "noanswer") {
                        InfoBanner(L.t("6080 端口上有进程，但没有回 HTTP：在服务器上运行 sudo dsh-browser status / restart。", "Something is on port 6080 but it doesn't answer HTTP: run sudo dsh-browser status / restart on the server.") + "\n" + error, "error")
                        Button(onClick = { connect(forceWake = true) }, modifier = Modifier.padding(horizontal = 12.dp)) { Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("尝试拉起", "Try to start it")) }
                    }
                    else if (sbKind == "foreign") InfoBanner(error, "error")
                    else InfoBanner(L.t("加密预览管道没有建立（手机到宿主的通道没打通）：", "The encrypted preview pipe didn't open (the phone-to-host channel isn't through): ") + error, "warn")
                    InfoBanner(L.t("服务器浏览器走的是和「内置浏览器」相同的预览管道（宿主插件 /preview）。如果内置浏览器打开电脑端口也失败，请先按那里的诊断处理（经中转时 nginx 需放行 WebSocket 升级）。",
                        "The server browser uses the same preview pipe as the Browser page (host plugin /preview). If opening computer ports in the Browser page also fails, fix that first (behind a relay, nginx must allow the WebSocket upgrade)."), "info")
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { connect() }) { Text(L.t("重试", "Retry")) }
                        OutlinedButton(onClick = { showInstall = true }) { Text(L.t("安装说明", "Install guide")) }
                    }
                }
                SbPhase.NotInstalled -> if (sbKind == "uncertain") Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    // v1.1.6：零字节关闭 → 「可能未安装或未运行」优先
                    val waited = if (retries > 0) L.t("已尝试唤醒并重试 $retries 次。", "Tried to wake it and retried $retries times. ") else ""
                    EmptyBox(waited + L.t("宿主去连电脑上的 localhost:6080 时没有拿到任何回应：服务器浏览器可能还没装，也可能装了但服务没在运行。没装不影响其它功能。",
                        "The host got no response from localhost:6080: the server browser may not be installed yet, or it's installed but not running. Everything else works without it."),
                        icon = Icons.Default.Language, title = L.t("服务器浏览器可能未安装或未运行", "The server browser may not be installed or running"))
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { connect(forceWake = true) }) { Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("尝试拉起", "Try to start it")) }
                        OutlinedButton(onClick = { copyText(ctx, "diagnostics", "server-browser 6080 kind=$sbKind retries=$retries\n$error\n" + (wakeResult?.summary() ?: "wake=not-called")); toast(ctx, L.t("已复制诊断", "Diagnostics copied")) }) { Text(L.t("复制诊断", "Copy diagnostics")) }
                    }
                    Text(L.t("已经安装？在服务器上拉起（1.0.7+ 的服务器浏览器在 App 连接时也会自动拉起）：", "Already installed? Start it on the server (server browser 1.0.7+ also starts automatically when the app connects):"),
                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CompanionCmdBox(ctx, CompanionWake.BROWSER_START)
                    CompanionCmdBox(ctx, "sudo dsh-browser status")
                    Text(L.t("还没装？在 DSH 所在服务器上执行：", "Not installed yet? Run on the DSH server:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("browser")))
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { OutlinedButton(onClick = { connect() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("装好了，重新检测", "Installed — check again")) } }
                    Text(L.t("服务确认在运行却仍然这样，才可能是中转截断了加密通道里的数据——点「复制诊断」把原文发给我们。", "Only if the service is definitely running and this persists might the relay be truncating data in the encrypted pipe — tap Copy diagnostics and send us the text."),
                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CollapsibleSection(L.t("更多安装方式", "More install options")) { InstallGuide(ctx) }
                } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    EmptyBox(L.t("服务器浏览器是可选组件：在 DSH 所在服务器上跑一个有界面的 Chromium，手机可看画面、agent 可经 MCP 操作。没装不影响其它功能。",
                        "The server browser is optional: a headed Chromium on the DSH server that you can watch from the phone and the agent can drive over MCP. Everything else works without it."),
                        icon = Icons.Default.Language, title = L.t("服务器上还没有服务器浏览器", "Server browser not installed"))
                    CollapsibleSection(L.t("安装命令", "Install commands")) { InstallGuide(ctx) }
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { connect() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("装好了，重新检测", "Installed — check again")) }
                    }
                }
                SbPhase.Degraded -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    InfoBanner(L.t("服务器浏览器已安装，但有服务没在运行：", "The server browser is installed, but some services are down:"), "warn")
                    st?.let { StatusCard(it) }
                    InfoBanner(L.t("在服务器上执行 sudo dsh-browser status 查看，sudo dsh-browser restart 重启，sudo dsh-browser logs chromium 看日志。",
                        "On the server run sudo dsh-browser status, sudo dsh-browser restart, or sudo dsh-browser logs chromium."), "info")
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { connect() }) { Text(L.t("重新检测", "Check again")) }
                        OutlinedButton(onClick = { connect(forceView = true) }, enabled = st?.vnc == true) { Text(L.t("仍然打开画面", "Open the view anyway")) }
                    }
                }
                SbPhase.Viewing -> {
                    // 状态条：三个组件 + MCP 是否已加到 DSH
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusChip("VNC", st?.vnc)
                        StatusChip("CDP", st?.cdp)
                        StatusChip("MCP", st?.mcp)
                        Spacer(Modifier.weight(1f))
                        when (mcpAdded) {
                            true -> StatusChip(L.t("已接入 DSH", "In DSH"), true)
                            false -> TextButton(onClick = { addMcp() }, enabled = !addingMcp, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(2.dp)); Text(L.t("加到 DSH", "Add to DSH"))
                            }
                            null -> {}
                        }
                    }
                    if (pageError.isNotBlank()) InfoBanner(pageError, "error") { TextButton(onClick = { pageError = ""; webView?.reload() }) { Text(L.t("重试", "Retry")) } }
                    val p = proxy
                    if (p != null) key(webKey) {
                        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                            WebView(c).apply {
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.setSupportZoom(false)
                                settings.builtInZoomControls = false
                                settings.displayZoomControls = false
                                settings.useWideViewPort = false
                                settings.allowFileAccess = false
                                settings.mediaPlaybackRequiresUserGesture = false
                                addJavascriptInterface(ViewerBridge(c.applicationContext), "DshApp")
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(m: ConsoleMessage?): Boolean = true
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val u = request?.url ?: return false
                                        return !(u.host == "localhost" || u.host == "127.0.0.1")
                                    }
                                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, err: WebResourceError?) {
                                        if (request?.isForMainFrame == true) pageError = L.t("查看页加载失败：", "Viewer failed to load: ") + (err?.description ?: "")
                                    }
                                    override fun onPageFinished(view: WebView?, url: String?) { refreshStatus() }
                                }
                                loadUrl(p.url("/"))
                                webView = this
                            }
                        })
                    }
                }
            }
        }
    }

    if (showStatus) AlertDialog(onDismissRequest = { showStatus = false }, title = { Text(L.t("服务器浏览器状态", "Server browser status")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { status?.let { StatusCard(it) } ?: Text(L.t("还没有读到状态", "No status yet")) } },
        confirmButton = { TextButton(onClick = { showStatus = false }) { Text(L.t("关闭", "Close")) } })

    if (showInstall) AlertDialog(onDismissRequest = { showInstall = false }, title = { Text(L.t("服务器端安装与管理", "Server install & admin")) },
        text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { InstallGuide(ctx) } },
        confirmButton = { TextButton(onClick = { showInstall = false }) { Text(L.t("关闭", "Close")) } })

    if (showHowTo) AlertDialog(onDismissRequest = { showHowTo = false }, title = { Text(L.t("让 DSH agent 用服务器浏览器", "Let the DSH agent use it")) },
        text = { Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState())) { HowToUse(ctx, mcpAdded == true) { addMcp() } } },
        confirmButton = { TextButton(onClick = { showHowTo = false }) { Text(L.t("关闭", "Close")) } })
}

/** 查看页里的「复制到手机 / 粘贴」桥。 */
private class ViewerBridge(private val ctx: Context) {
    private val cm get() = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    @JavascriptInterface fun copy(text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { cm.setPrimaryClip(android.content.ClipData.newPlainText("DSH server browser", text)) }
    }
    @JavascriptInterface fun paste(): String = try { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: "" } catch (_: Exception) { "" }
}

@Composable
private fun StatusCard(s: ServerBrowser.Status) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        @Composable fun line(name: String, ok: Boolean?, detail: String) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(if (ok == true) "✓" else if (ok == false) "✗" else "–", ok); Spacer(Modifier.width(8.dp))
                Column { Text(name, style = MaterialTheme.typography.bodyMedium); if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        line(L.t("画面（VNC 127.0.0.1:5900）", "Display (VNC 127.0.0.1:5900)"), s.vnc, listOf(s.resolution, s.scale.takeIf { it.isNotBlank() }?.let { "@${it}x" } ?: "").joinToString(" ").trim() +
            if (s.vncPassword) L.t(" · 已设 VNC 密码", " · VNC password set") else "")
        line(L.t("Chromium（CDP 127.0.0.1:9222）", "Chromium (CDP 127.0.0.1:9222)"), s.cdp, listOf(s.browser, if (s.cdp) L.t("${s.tabs} 个标签页", "${s.tabs} tab(s)") else "").filter { it.isNotBlank() }.joinToString(" · "))
        line(L.t("Playwright MCP（${s.mcpUrl.ifBlank { ServerBrowser.mcpUrl() }}）", "Playwright MCP (${s.mcpUrl.ifBlank { ServerBrowser.mcpUrl() }})"), s.mcp, "")
        line(L.t("本机 HTTP 代理", "Local HTTP proxy"), if (s.proxyPort > 0) s.proxy else null,
            if (s.proxyPort > 0) L.t("127.0.0.1:${s.proxyPort} · 内置浏览器「经 DSH 宿主」线路可填这个端口", "127.0.0.1:${s.proxyPort} · usable as the Browser page's host proxy port") else L.t("未安装（安装时加 --with-proxy）", "Not installed (add --with-proxy when installing)"))
        if (s.activeUrl.isNotBlank()) Text(L.t("当前页：", "Current page: ") + s.activeUrl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (s.version.isNotBlank()) Text("dsh-server-browser ${s.version}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun CmdBox(ctx: Context, cmd: String) = CompanionCmdBox(ctx, cmd)

@Composable
private fun InstallGuide(ctx: Context) {
    SectionHeader(L.t("在宿主服务器上执行（root）", "Run on the host server (as root)"))
    CmdBox(ctx, ServerBrowser.installCommand())
    Text(L.t("国内访问 jsDelivr 不通时改用 GitHub：", "If jsDelivr is unreachable, use GitHub:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 14.dp))
    CmdBox(ctx, ServerBrowser.installCommand(github = true))
    Text(L.t("同时装「经 DSH 宿主」上网用的本机代理（127.0.0.1:8888）：", "Also install the local proxy for the \"Via DSH host\" route (127.0.0.1:8888):"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 14.dp))
    CmdBox(ctx, ServerBrowser.installCommand(withProxy = true))
    Text(L.t("或用统一扩展包 DSH Mobile Companion 一起装（服务器浏览器 + 凭据 + 连接器 + 终端）：", "Or install it with the unified DSH Mobile Companion package (server browser + credentials + connectors + terminal):"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 14.dp))
    CmdBox(ctx, com.qdmz.dsh.core.DshCompanion.installCommand(listOf("all")))
    InfoBanner(L.t("脚本自动识别 apt / dnf / yum（Debian、Ubuntu、CentOS/Rocky/Alma、openEuler、华为云 EulerOS；x86_64 / arm64），装 Xvfb + Chromium + x11vnc + 查看页 + Playwright MCP，全部注册为开机自启的 systemd 服务，端口只绑 127.0.0.1。约需 3–10 分钟。",
        "The script detects apt / dnf / yum (Debian, Ubuntu, CentOS/Rocky/Alma, openEuler, Huawei Cloud EulerOS; x86_64 / arm64), installs Xvfb + Chromium + x11vnc + the viewer + Playwright MCP as auto-starting systemd services, all bound to 127.0.0.1. Takes about 3–10 minutes."), "info")
    SectionHeader(L.t("常用管理命令", "Admin commands"))
    CmdBox(ctx, "sudo dsh-browser status")
    CmdBox(ctx, "sudo dsh-browser restart")
    CmdBox(ctx, "sudo dsh-browser resolution 720x1560 1.4")
    CmdBox(ctx, "sudo dsh-browser password set")
    CmdBox(ctx, "sudo dsh-browser uninstall")
    TextButton(onClick = { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ServerBrowser.DOCS_URL))) } catch (_: Exception) {} }, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("完整说明（GitHub）", "Full guide (GitHub)"))
    }
}

@Composable
private fun HowToUse(ctx: Context, added: Boolean, onAdd: () -> Unit) {
    InfoBanner(if (added) L.t("Playwright MCP 已加到 DSH（服务器名 browser）。新建会话后 agent 会有 mcp__browser__* 工具（打开网页、点击、输入、截图、读取页面结构等）。",
        "Playwright MCP is in DSH (server name browser). New sessions give the agent mcp__browser__* tools (navigate, click, type, screenshot, page snapshot…).")
        else L.t("先把 Playwright MCP 加到 DSH：点下面的按钮（写入宿主 MCP 设置，即时生效），或在服务器上执行 sudo dsh-browser register-dsh 后重启 DSH。",
        "First add Playwright MCP to DSH: tap the button below (writes the host's MCP settings, applies immediately), or run sudo dsh-browser register-dsh on the server and restart DSH."), if (added) "ok" else "warn")
    if (!added) Button(onClick = onAdd, modifier = Modifier.padding(horizontal = 12.dp)) { Text(L.t("把 Playwright MCP 加到 DSH", "Add Playwright MCP to DSH")) }
    SectionHeader(L.t("示例提示词（点右侧复制）", "Example prompts (tap to copy)"))
    listOf(
        L.t("用服务器浏览器（browser 工具）打开 https://news.ycombinator.com ，把前 10 条标题和链接整理成表格。", "Use the server browser (browser tools) to open https://news.ycombinator.com and list the top 10 titles with links as a table."),
        L.t("用 browser 工具在 https://example.com 注册账号（用户名 xxx，邮箱 xxx）。遇到验证码或短信验证时停下来告诉我，我在手机「服务器浏览器」里处理完会说「继续」。", "Use the browser tools to sign up at https://example.com (username xxx, email xxx). If you hit a captcha or SMS check, stop and tell me; I'll solve it in the Server browser on my phone and say \"continue\"."),
        L.t("我已经在服务器浏览器里登录了 xxx 网站。用 browser 工具打开订单页，把最近 20 条订单导出成 CSV 保存到工作区。", "I've already signed in to xxx in the server browser. Use the browser tools to open the orders page and export the last 20 orders as CSV into the workspace."),
    ).forEach { prompt -> CmdBox(ctx, prompt) }
    InfoBanner(L.t("agent 与你操作的是同一个浏览器、同一套 cookie：你在这里登录过的网站，agent 直接就是登录状态。agent 的工具调用可能需要你在聊天里批准。",
        "The agent and you drive the same browser with the same cookies: sites you sign in to here are signed in for the agent too. Tool calls may need your approval in the chat."), "info")
}
