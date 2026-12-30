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
 * 桌面版「浏览器」：不内嵌网页，而是把宿主电脑上的端口经加密通道映射到本机，再用系统浏览器打开。
 * - DSH 网页版：/host-web 取端口与登录令牌，本机用同号端口（网页版按 Origin 校验端口号）。
 * - 电脑上的端口 / localhost / 私网地址：映射后打开 http://localhost:<本机端口>。
 * - 公网网址：直接用系统浏览器打开；需要经宿主上网时，把宿主上的 HTTP 代理端口映射到本机，再在系统 / 浏览器代理里填 127.0.0.1:<端口>。
 */
@Composable
fun BrowserScreen() {
    val api = AppState.api ?: return
    val scope = rememberCoroutineScope()
    val store = AppState.store
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var proxyPort by remember { mutableStateOf(store.browserHostProxyPort) }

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
        DeskShell.browse(t.url(path))
        val rp = store.recentPorts.split(',').filter { it.isNotBlank() && it != port.toString() }
        store.recentPorts = (listOf(port.toString()) + rp).take(8).joinToString(",")
    }

    fun openWebapp() = run(L.t("正在打开 DSH 网页版…", "Opening the DSH web UI…")) {
        val hw = api.hostWeb()
        if (!hw.bool("available")) throw ApiError(0, "host-web-unavailable", L.t("宿主网页版不可用：", "Host web UI unavailable: ") + hw.str("reason"))
        val port = hw.int("port")
        val t = DeskTunnels.open(api, L.t("DSH 网页版", "DSH web UI") + " :$port", port, webapp = true)
        DeskShell.browse(t.url("/?token=" + hw.str("token")))
    }

    fun go() {
        val s = input.trim()
        if (s.isEmpty()) return
        when (val k = BrowserUrl.classify(s)) {
            is BrowserTarget.Port -> openPort(k.port)
            is BrowserTarget.DshWeb -> openWebapp()
            is BrowserTarget.Invalid -> err = k.reason
            is BrowserTarget.Preview -> run(L.t("正在映射 ${k.host}:${k.port}…", "Mapping ${k.host}:${k.port}…")) {
                val t = DeskTunnels.open(api, "${k.host}:${k.port}", k.port, k.host, k.scheme)
                DeskShell.browse(t.url(k.path))
            }
            is BrowserTarget.Web -> DeskShell.browse(k.url)
        }
    }

    ScreenScaffold(L.t("浏览器（端口映射）", "Browser (port mapping)"), subtitle = L.t("经 DSH 加密通道，用系统浏览器打开电脑上的网页", "Open the computer's web pages in your system browser over DSH's encrypted channel"),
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
                        IconButton(onClick = { DeskShell.browse(t.url()) }) { Icon(Icons.Default.OpenInBrowser, L.t("打开", "Open")) }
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
            }
            OutlinedButton(onClick = { Nav.push(Route.ServerBrowser) }) { Icon(Icons.Default.Computer, null); Spacer(Modifier.width(6.dp)); Text(L.t("服务器浏览器", "Server browser")) }
        }
    }
}
