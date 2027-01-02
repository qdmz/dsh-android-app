package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.ApiError
import com.qdmz.dsh.core.BrowserUrl
import com.qdmz.dsh.core.BrowserTarget
import com.qdmz.dsh.core.bool
import com.qdmz.dsh.core.int
import com.qdmz.dsh.core.str
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.desktop.DeskShell
import com.qdmz.dsh.desktop.DeskTunnels
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

/**
 * 桌面版「浏览器」：把宿主电脑上的端口经加密通道映射到本机；0.4.0 起默认在窗口内用 JCEF 显示（DeskWeb），
 * 没下载组件 / 选了系统浏览器时仍交给系统浏览器。内嵌时公网网址可选「经 DSH 宿主」线路（DeskWebRouter → 宿主 HTTP 代理）。
 * - DSH 网页版：/host-web 取端口与登录令牌，本机用同号端口（网页版按 Origin 校验端口号）。
 * - 电脑上的端口 / localhost / 私网地址：映射后打开 http://localhost:<本机端口>。
 * - 公网网址：直接用系统浏览器打开；需要经宿主上网时，把宿主上的 HTTP 代理端口映射到本机，再在系统 / 浏览器代理里填 127.0.0.1:<端口>。
 */
// 书签与历史（0.5.0，与安卓同一份偏好键 browserBookmarks / browserHistory、同一 JSON 格式，换机同步 / 导出可互通）。
// 存「显示地址」：电脑端口写成 localhost:端口/路径，DSH 网页版写成 dsh-web:/路径（不含登录令牌），重新打开时按地址栏规则再映射。
@kotlinx.serialization.Serializable
internal data class DeskBrowserEntry(val t: String = "", val u: String = "", val at: Long = 0)

internal object DeskBrowserBook {
    private val ser = kotlinx.serialization.builtins.ListSerializer(DeskBrowserEntry.serializer())
    var version by mutableStateOf(0); private set
    private fun read(s: String) = try { com.qdmz.dsh.core.DshJson.decodeFromString(ser, s) } catch (_: Exception) { emptyList() }
    fun bookmarks() = read(AppState.store.browserBookmarks)
    fun history() = read(AppState.store.browserHistory)
    fun saveBookmarks(l: List<DeskBrowserEntry>) { AppState.store.browserBookmarks = com.qdmz.dsh.core.DshJson.encodeToString(ser, l.take(200)); version++ }
    fun saveHistory(l: List<DeskBrowserEntry>) { AppState.store.browserHistory = com.qdmz.dsh.core.DshJson.encodeToString(ser, l.take(60)); version++ }
    fun addHistory(title: String, url: String) {
        if (url.isBlank()) return
        val l = history()
        if (l.firstOrNull()?.let { it.u == url && it.t == title } == true) return
        saveHistory(listOf(DeskBrowserEntry(title.ifBlank { l.firstOrNull { it.u == url }?.t ?: "" }, url, System.currentTimeMillis())) + l.filter { it.u != url })
    }
    fun isBookmarked(url: String) = url.isNotBlank() && bookmarks().any { it.u == url }
    fun toggleBookmark(title: String, url: String): Boolean {
        val l = bookmarks()
        return if (l.any { it.u == url }) { saveBookmarks(l.filter { it.u != url }); false }
        else { saveBookmarks(listOf(DeskBrowserEntry(title, url, System.currentTimeMillis())) + l); true }
    }

    // 本机映射地址 → 显示地址（书签 / 历史 / 诊断用）；公网网址原样（去掉 token 参数）。
    fun displayOf(url: String?): String {
        if (url.isNullOrBlank() || url == "about:blank") return ""
        val u = try { java.net.URI(url) } catch (_: Exception) { return BrowserUrl.stripToken(url) }
        val local = (u.host == "127.0.0.1" || u.host == "localhost") && u.port > 0
        val t = if (local) DeskTunnels.list.firstOrNull { it.localPort == u.port } else null
        if (t == null) return BrowserUrl.stripToken(url)
        val path = BrowserUrl.stripToken((u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "") + (u.rawFragment?.let { "#$it" } ?: ""))
        val p = t.proxy
        if (p.webapp) return BrowserUrl.DSH_WEB_PREFIX + path
        val h = if (p.targetHost.contains(':')) "[${p.targetHost}]" else p.targetHost
        val def = (p.scheme == "http" && p.targetPort == 80) || (p.scheme == "https" && p.targetPort == 443)
        return (if (p.scheme == "https") "https://" else "") + h + (if (def) "" else ":${p.targetPort}") + path
    }
}

// 诊断信息（与安卓「复制诊断」同类字段；不含令牌与密钥）。
internal fun deskBrowserDiagnostics(web: com.qdmz.dsh.desktop.DeskWeb?, status: String?, error: String?): String = buildString {
    appendLine("DSH browser diagnostics · " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date()))
    appendLine("App ${com.qdmz.dsh.BuildConfig.VERSION_NAME} (${com.qdmz.dsh.BuildConfig.VERSION_CODE}) · ${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")} · Java ${System.getProperty("java.version")}")
    appendLine("Embedded: ${com.qdmz.dsh.desktop.DeskWebPrefs.embed} · CEF ${com.qdmz.dsh.desktop.DeskCef.state} · pin ${com.qdmz.dsh.desktop.DeskCef.pin?.let { "ok" } ?: "unsupported"}")
    appendLine("Route: ${if (com.qdmz.dsh.desktop.DeskWebPrefs.viaHost) "via host" else "direct"} · host proxy port: ${AppState.store.browserHostProxyPort.ifBlank { "—" }} · upstream: ${com.qdmz.dsh.desktop.DeskWebRouter.upstream ?: "—"}")
    AppState.api?.let { a -> appendLine("Connection: " + (a.client.session.candidates.getOrNull(a.client.session.activeCandidate)?.let { "${it.kind} ${it.url}" } ?: "—")) }
    DeskTunnels.list.forEach { t -> appendLine("Tunnel: ${t.label} → 127.0.0.1:${t.localPort} (${t.proxy.scheme}://${t.proxy.targetHost}:${t.proxy.targetPort}${if (t.proxy.webapp) " webapp" else ""})") }
    web?.let { w -> appendLine("Page: ${DeskBrowserBook.displayOf(w.url).ifBlank { "—" }} · title ${w.title.ifBlank { "—" }} · loading ${w.loading}"); w.error?.let { appendLine("Page error: $it") } }
    status?.let { appendLine("Status: $it") }
    error?.let { appendLine("Open error: $it") }
}

/** 书签 / 历史列表（开始页与网页菜单共用）。 */
@Composable
internal fun DeskBrowserBookList(onOpen: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val v = DeskBrowserBook.version
    val bms = DeskBrowserBook.bookmarks()
    val hist = DeskBrowserBook.history()
    SectionHeader(L.t("书签", "Bookmarks"))
    if (bms.isEmpty()) Text(L.t("还没有书签。打开网页后点工具条上的星标加入。", "No bookmarks yet. Open a page and click the star in the toolbar."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    bms.forEach { e -> DeskBookRow(e, Icons.Default.Star, onOpen) { DeskBrowserBook.saveBookmarks(DeskBrowserBook.bookmarks().filter { it.u != e.u }); DeskShell.toast(L.t("已移除书签", "Bookmark removed")) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SectionHeader(L.t("最近访问", "Recent")) }
        if (hist.isNotEmpty()) TextButton(onClick = { DeskBrowserBook.saveHistory(emptyList()); DeskShell.toast(L.t("已清空历史记录", "History cleared")) }) { Text(L.t("清空", "Clear")) }
    }
    if (hist.isEmpty()) Text(L.t("还没有记录", "Nothing yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    hist.take(20).forEach { e -> DeskBookRow(e, Icons.Default.History, onOpen) { DeskBrowserBook.saveHistory(DeskBrowserBook.history().filter { it.u != e.u }) } }
}

@Composable
private fun DeskBookRow(e: DeskBrowserEntry, icon: androidx.compose.ui.graphics.vector.ImageVector, onOpen: (String) -> Unit, onRemove: () -> Unit) {
    DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), onClick = { onOpen(e.u) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(e.t.ifBlank { e.u }, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(e.u, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Close, L.t("删除", "Delete")) }
        }
    }
}

@Composable
fun BrowserScreen() {
    val api = AppState.api ?: return
    val scope = rememberCoroutineScope()
    val store = AppState.store
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var proxyPort by remember { mutableStateOf(store.browserHostProxyPort) }
    val embed = com.qdmz.dsh.desktop.DeskWebPrefs.embed
    var view by remember { mutableStateOf<com.qdmz.dsh.desktop.DeskWeb?>(null) }
    DisposableEffect(Unit) { onDispose { view?.dispose() } }
    // 内嵌模式下在本页显示，否则交给系统浏览器。
    fun show(u: String) {
        if (!embed) { DeskShell.browse(u); return }
        val v = view
        if (v != null) v.load(u) else view = com.qdmz.dsh.desktop.DeskWeb(u)
    }
    // 「经 DSH 宿主」线路：把宿主代理映射到本机并交给路由代理。
    suspend fun ensureHostRoute() {
        if (!com.qdmz.dsh.desktop.DeskWebPrefs.viaHost) { com.qdmz.dsh.desktop.DeskWebRouter.upstream = null; return }
        val port = store.browserHostProxyPort.toIntOrNull() ?: throw ApiError(0, "host-proxy-unset", L.t("先在下面填宿主代理端口。", "Set the host proxy port below first."))
        val t = DeskTunnels.open(api, L.t("宿主代理", "Host proxy") + " :$port", port)
        com.qdmz.dsh.desktop.DeskWebRouter.upstream = java.net.InetSocketAddress("127.0.0.1", t.localPort)
    }

    fun run(label: String, block: suspend () -> Unit) {
        err = null; busy = label
        scope.launch {
            try { block() } catch (e: Exception) {
                val c = (e as? ApiError)?.code ?: ""
                err = when {
                    DeskTunnels.isPortBusy(e) -> L.t("本机同号端口已被占用：如果宿主就是这台电脑，直接在浏览器打开 http://localhost:<端口> 即可。", "The same port is busy locally: if the host is this computer, just open http://localhost:<port> in your browser.")
                    c == "preview-timeout" || c == "preview-eof" || c.startsWith("preview-http-5") -> L.t("预览通道没有建立（${c}）：检查宿主在线；经中转时中转需放行 WebSocket 升级。", "Preview channel failed (${c}): check the host is online; relays must allow WebSocket upgrades.")
                    c == "preview-http-403" -> L.t("宿主拒绝了预览：本设备可能没有「查看 / 管理」权限。", "The host refused the preview: this device may lack View/Manage permission.")
                    else -> e.userText()
                }
            }
            busy = null
        }
    }

    fun openPort(port: Int, path: String = "/") = run(L.t("正在映射端口 $port…", "Mapping port $port…")) {
        val t = DeskTunnels.open(api, "localhost:$port", port, samePort = true)
        show(t.url(path))
        val rp = store.recentPorts.split(',').filter { it.isNotBlank() && it != port.toString() }
        store.recentPorts = (listOf(port.toString()) + rp).take(8).joinToString(",")
    }

    fun openWebapp() = run(L.t("正在打开 DSH 网页版…", "Opening the DSH web UI…")) {
        val hw = api.hostWeb()
        if (!hw.bool("available")) throw ApiError(0, "host-web-unavailable", L.t("宿主网页版不可用：", "Host web UI unavailable: ") + hw.str("reason"))
        val port = hw.int("port")
        val t = DeskTunnels.open(api, L.t("DSH 网页版", "DSH web UI") + " :$port", port, webapp = true)
        show(t.url("/?token=" + hw.str("token")))
    }

    fun go(raw: String = input) {
        val s = raw.trim()
        if (s.isEmpty()) return
        if (!embed) DeskBrowserBook.addHistory("", s)
        when (val k = BrowserUrl.classify(s)) {
            is BrowserTarget.Port -> openPort(k.port)
            is BrowserTarget.DshWeb -> openWebapp()
            is BrowserTarget.Invalid -> err = k.reason
            is BrowserTarget.Preview -> run(L.t("正在映射 ${k.host}:${k.port}…", "Mapping ${k.host}:${k.port}…")) {
                val t = DeskTunnels.open(api, "${k.host}:${k.port}", k.port, k.host, k.scheme)
                show(t.url(k.path))
            }
            is BrowserTarget.Web -> if (!embed) DeskShell.browse(k.url) else run(L.t("正在打开…", "Opening…")) { ensureHostRoute(); show(k.url) }
        }
    }

    val v = view
    if (v != null) LaunchedEffect(v.url, v.title, v.loading) {
        if (!v.loading) DeskBrowserBook.displayOf(v.url).takeIf { it.isNotBlank() }?.let { DeskBrowserBook.addHistory(v.title, it) }
    }
    var bookMenu by remember { mutableStateOf(false) }
    if (v != null) {
        ScreenScaffold(v.title.ifBlank { L.t("浏览器", "Browser") }, subtitle = if (com.qdmz.dsh.desktop.DeskWebPrefs.viaHost) L.t("公网经 DSH 宿主", "Public sites via the DSH host") else null,
            navigationIcon = { IconButton(onClick = { view = null; v.dispose() }) { Icon(Icons.Default.Close, L.t("关闭网页", "Close page")) } },
            actions = {
                IconButton(onClick = { DeskShell.browse(v.url) }) { Icon(Icons.Default.OpenInBrowser, L.t("在系统浏览器打开", "Open in system browser")) }
                IconButton(onClick = { v.devTools() }) { Icon(Icons.Default.Code, L.t("开发者工具", "Developer tools")) }
                IconButton(onClick = { DeskShell.copy(deskBrowserDiagnostics(v, busy, err)); DeskShell.toast(L.t("已复制诊断信息", "Diagnostics copied")) }) { Icon(Icons.Default.BugReport, L.t("复制诊断", "Copy diagnostics")) }
            }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE") val bv = DeskBrowserBook.version
                val disp = DeskBrowserBook.displayOf(v.url)
                com.qdmz.dsh.desktop.DeskWebToolbar(v, editable = true, onGo = { go(it) }) {
                    val marked = DeskBrowserBook.isBookmarked(disp)
                    IconButton(enabled = disp.isNotBlank(), onClick = {
                        val on = DeskBrowserBook.toggleBookmark(v.title, disp)
                        DeskShell.toast(if (on) L.t("已加入书签", "Bookmarked") else L.t("已移除书签", "Bookmark removed"))
                    }) { Icon(if (marked) Icons.Default.Star else Icons.Default.StarBorder, if (marked) L.t("移除书签", "Remove bookmark") else L.t("添加书签", "Add bookmark")) }
                    Box {
                        IconButton(onClick = { bookMenu = true }) { Icon(Icons.Default.Bookmarks, L.t("书签与历史", "Bookmarks & history")) }
                        DropdownMenu(bookMenu, { bookMenu = false }) {
                            val items = (DeskBrowserBook.bookmarks().map { it to true } + DeskBrowserBook.history().take(15).map { it to false }).distinctBy { it.first.u }
                            if (items.isEmpty()) DropdownMenuItem(text = { Text(L.t("还没有记录", "Nothing yet")) }, onClick = { bookMenu = false }, enabled = false)
                            items.forEach { (e, bm) ->
                                DropdownMenuItem(leadingIcon = { Icon(if (bm) Icons.Default.Star else Icons.Default.History, null) },
                                    text = { Text(e.t.ifBlank { e.u }, maxLines = 1) }, onClick = { bookMenu = false; go(e.u) })
                            }
                        }
                    }
                    IconButton(onClick = { view = null; v.dispose() }) { Icon(Icons.Default.Home, L.t("起始页", "Start page")) }
                    IconButton(onClick = { DeskShell.copy(disp.ifBlank { v.url }); DeskShell.toast(L.t("已复制链接", "Link copied")) }) { Icon(Icons.Default.Link, L.t("复制当前链接", "Copy current link")) }
                }
                busy?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall) }
                err?.let { InfoBanner(it, "error") }
                com.qdmz.dsh.desktop.DeskWebView(v, Modifier.fillMaxSize(), onSystemBrowser = { DeskShell.browse(v.url) })
            }
        }
        return
    }

    ScreenScaffold(L.t("浏览器", "Browser"), subtitle = if (embed) L.t("经 DSH 加密通道，在本窗口打开电脑上的网页", "Open the computer's web pages in this window over DSH's encrypted channel") else L.t("经 DSH 加密通道，用系统浏览器打开电脑上的网页", "Open the computer's web pages in your system browser over DSH's encrypted channel"),
        navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Text(L.t("打开", "Open"), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(input, { input = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text(L.t("端口号、localhost:端口、私网地址或网址", "Port, localhost:port, private address or URL")) })
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { go() }, enabled = busy == null) { Text(L.t("打开", "Open")) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = { openWebapp() }, enabled = busy == null) { Icon(Icons.Default.Dashboard, null); Spacer(Modifier.width(6.dp)); Text(L.t("DSH 网页版", "DSH web UI")) }
                    store.recentPorts.split(',').filter { it.isNotBlank() }.take(6).forEach { p ->
                        AssistChip(onClick = { p.toIntOrNull()?.let { openPort(it) } }, label = { Text(":$p") })
                    }
                }
                busy?.let { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it, style = MaterialTheme.typography.labelSmall) }
                err?.let { Spacer(Modifier.height(8.dp)); InfoBanner(it, "error") }
            }
            DeskBrowserBookList { go(it) }
            SectionHeader(L.t("当前映射", "Active mappings"))
            if (DeskTunnels.list.isEmpty()) Text(L.t("还没有映射。打开一个端口后会列在这里，关闭本程序时自动断开。", "No mappings yet. Opened ports are listed here and closed when the app exits."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DeskTunnels.list.toList().forEach { t ->
                DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.label, style = MaterialTheme.typography.bodyMedium)
                            Text("http://localhost:${t.localPort}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { show(t.url()) }) { Icon(Icons.Default.OpenInBrowser, L.t("打开", "Open")) }
                        IconButton(onClick = { DeskShell.copy(t.url()); DeskShell.toast(L.t("已复制", "Copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制地址", "Copy URL")) }
                        IconButton(onClick = { DeskTunnels.close(t) }) { Icon(Icons.Default.LinkOff, L.t("断开", "Disconnect")) }
                    }
                }
            }
            SectionHeader(L.t("经宿主上网（可选）", "Browse via the host (optional)"))
            DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Text(L.t("宿主电脑上有 HTTP 代理（如 Clash 7890、tinyproxy 8888）时，可以把它映射到本机，再在系统或浏览器的代理设置里填 127.0.0.1 和下面显示的端口，公网网页就经宿主访问。",
                    "If the host runs an HTTP proxy (e.g. Clash 7890, tinyproxy 8888), map it here and set 127.0.0.1 with the shown port as the proxy in your system or browser to browse via the host."),
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(proxyPort, { proxyPort = it.filter(Char::isDigit).take(5) }, Modifier.width(200.dp), singleLine = true, label = { Text(L.t("宿主代理端口", "Host proxy port")) })
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(enabled = busy == null && proxyPort.toIntOrNull() in 1..65535, onClick = {
                        store.browserHostProxyPort = proxyPort
                        val port = proxyPort.toInt()
                        run(L.t("正在映射宿主代理…", "Mapping the host proxy…")) {
                            val t = DeskTunnels.open(api, L.t("宿主代理", "Host proxy") + " :$port", port)
                            t.proxy.checkHttpProxy()?.let { throw ApiError(0, "host-proxy-unreachable", it) }
                            DeskShell.copy("127.0.0.1:${t.localPort}")
                            DeskShell.toast(L.t("代理地址 127.0.0.1:${t.localPort} 已复制", "Proxy 127.0.0.1:${t.localPort} copied"))
                        }
                    }) { Text(L.t("映射代理", "Map proxy")) }
                }
                if (com.qdmz.dsh.desktop.DeskCef.pin != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(com.qdmz.dsh.desktop.DeskWebPrefs.viaHost, { on ->
                            store.browserHostProxyPort = proxyPort
                            com.qdmz.dsh.desktop.DeskWebPrefs.viaHost = on
                            if (!on) com.qdmz.dsh.desktop.DeskWebRouter.upstream = null
                            else run(L.t("正在映射宿主代理…", "Mapping the host proxy…")) {
                                try { ensureHostRoute() } catch (e: Exception) { com.qdmz.dsh.desktop.DeskWebPrefs.viaHost = false; throw e }
                            }
                        }, enabled = busy == null && (proxyPort.toIntOrNull() in 1..65535 || com.qdmz.dsh.desktop.DeskWebPrefs.viaHost))
                        Spacer(Modifier.width(8.dp))
                        Text(L.t("本窗口里的公网网页经 DSH 宿主访问（即时切换，不影响系统浏览器）", "Public sites in this window go through the DSH host (switches instantly; system browser unaffected)"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            SectionHeader(L.t("内嵌浏览器", "Embedded browser"))
            com.qdmz.dsh.desktop.DeskCefSetupCard()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Nav.push(Route.ServerBrowser) }) { Icon(Icons.Default.Computer, null); Spacer(Modifier.width(6.dp)); Text(L.t("服务器浏览器", "Server browser")) }
                OutlinedButton(onClick = { DeskShell.copy(deskBrowserDiagnostics(null, busy, err)); DeskShell.toast(L.t("已复制诊断信息", "Diagnostics copied")) }) { Icon(Icons.Default.BugReport, null); Spacer(Modifier.width(6.dp)); Text(L.t("复制诊断", "Copy diagnostics")) }
            }
        }
    }
}
