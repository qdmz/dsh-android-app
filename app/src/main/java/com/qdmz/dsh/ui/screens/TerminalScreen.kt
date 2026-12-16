package com.qdmz.dsh.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 终端（方式 A，经 DSH 通道）：扩展包 --terminal 模块在宿主 127.0.0.1:8933 起 PTY 服务，
 * App 经加密预览管道连过去，xterm.js 在 WebView 里渲染。票据由 8932 签发（需配对令牌）。
 * 多标签：每个标签一个服务器端会话（断线 10 分钟内重连会回放输出）。
 * 方式 B（手机直连 SSH）不在本版。
 */
private data class TermTab(val sid: String, var title: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TerminalScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val h = rememberCompanion()
    val host by AppState.host.collectAsState()
    var termProxy by remember { mutableStateOf<PreviewProxy?>(null) }
    var ticket by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf("") }
    val tabs = remember { mutableStateListOf(TermTab("t" + System.currentTimeMillis().toString(36), "1")) }
    var current by remember { mutableIntStateOf(0) }
    val views = remember { mutableMapOf<String, WebView>() }
    var state by remember { mutableStateOf("") }
    var mods by remember { mutableStateOf("none") }

    fun js(code: String) { views[tabs.getOrNull(current)?.sid]?.evaluateJavascript(code, null) }

    LaunchedEffect(h.version) {
        if (h.phase != CompPhase.Ready) return@LaunchedEffect
        val st = h.status ?: return@LaunchedEffect
        if (!st.terminalInstalled) return@LaunchedEffect
        try {
            val t = withContext(Dispatchers.IO) { h.client!!.terminalTicket() }
            val p = withContext(Dispatchers.IO) {
                val np = api.previewProxy(t.int("port", DshCompanion.TERM_PORT), preferredLocalPort = 0)
                np.probe()?.let { np.close(); throw it }
                np
            }
            termProxy = p; ticket = t.str("ticket")
        } catch (e: Exception) { err = (e as? ApiError)?.let { "${it.code}: ${it.hostMessage}" } ?: e.userText() }
    }
    DisposableEffect(Unit) { onDispose { views.values.forEach { it.destroy() }; views.clear(); termProxy?.let { p -> Thread { p.close() }.start() } } }

    ScreenScaffold(L.t("终端", "Terminal"), subtitle = when (state) {
        "open" -> L.t("已连接 · 宿主 shell", "Connected · host shell"); "closed" -> L.t("连接已断开，正在重连…", "Disconnected, reconnecting…")
        "connecting" -> L.t("连接中…", "Connecting…"); "exit" -> L.t("会话已结束", "Session ended"); else -> L.t("经 DSH 加密通道，不开 SSH 端口", "Over DSH's encrypted channel, no SSH port")
    }, navigationIcon = { DrawerButton() }, actions = {
        IconButton(onClick = { js("window.dshFont(-1)") }) { Icon(Icons.Default.TextDecrease, L.t("缩小字号", "Smaller font")) }
        IconButton(onClick = { js("window.dshFont(1)") }) { Icon(Icons.Default.TextIncrease, L.t("放大字号", "Larger font")) }
        IconButton(onClick = { js("window.dshReconnect()") }) { Icon(Icons.Default.Refresh, L.t("重连", "Reconnect")) }
    }) { pad ->
        val gateModules = listOf("terminal")
        if (CompanionGate(h, L.t("终端", "Terminal"), gateModules, Modifier.padding(pad)) { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }) return@ScreenScaffold
        val st = h.status
        if (st != null && !st.terminalInstalled) {
            Column(Modifier.padding(pad).fillMaxSize()) {
                InfoBanner(L.t("扩展包已安装，但没有终端模块。在服务器上追加 --terminal（终端以哪个系统用户登录用 --terminal-user 指定，默认 sudo 前的用户）：", "The companion is installed without the terminal module. Add --terminal on the server (pick the login user with --terminal-user; defaults to the user who ran sudo):"), "info")
                CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("credentials", "connectors", "terminal")))
                InfoBanner(L.t("手机直连 SSH（方式 B）计划在下一版提供。", "Direct SSH from the phone (option B) is planned for the next release."), "info")
            }
            return@ScreenScaffold
        }
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (err.isNotBlank()) InfoBanner(L.t("终端连接失败：", "Terminal failed: ") + err, "error")
            ScrollableTabRow(selectedTabIndex = current.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)), edgePadding = 4.dp) {
                tabs.forEachIndexed { i, t ->
                    Tab(i == current, { current = i }, text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(L.t("会话 ", "Shell ") + t.title)
                            if (tabs.size > 1) Icon(Icons.Default.Close, L.t("关闭", "Close"), Modifier.size(16.dp).padding(start = 4.dp).clickable {
                                views.remove(t.sid)?.let { w -> w.evaluateJavascript("try{window.dshKill&&window.dshKill()}catch(e){}", null); w.destroy() }
                                tabs.removeAt(i); if (current >= tabs.size) current = tabs.size - 1
                            })
                        }
                    })
                }
                Tab(false, { tabs.add(TermTab("t" + System.currentTimeMillis().toString(36), (tabs.size + 1).toString())); current = tabs.size - 1 }, icon = { Icon(Icons.Default.Add, L.t("新标签", "New tab")) })
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val p = termProxy; val tk = ticket
                if (p == null || tk == null) {
                    if (err.isBlank()) CircularProgressIndicator(Modifier.align(Alignment.Center))
                } else {
                    val tab = tabs.getOrNull(current)
                    if (tab != null) key(tab.sid) {
                        AndroidView(factory = { c ->
                            views.getOrPut(tab.sid) {
                                WebView(c).apply {
                                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                    settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                                    webChromeClient = WebChromeClient(); webViewClient = WebViewClient()
                                    addJavascriptInterface(TermBridge(c, { s, _ -> post { state = s } }, { m -> post { mods = m } }), "DshTerm")
                                    loadUrl("http://127.0.0.1:${p.localPort}/term/?t=${java.net.URLEncoder.encode(tk, "UTF-8")}&s=${tab.sid}")
                                }
                            }.also { (it.parent as? ViewGroup)?.removeView(it) }
                        }, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            KeyBar(mods, send = { s -> js("window.dshSend(${JSONObject.quote(s)})") }, mod = { m -> js("window.dshMod('$m')") },
                copy = { js("window.dshCopy()") },
                paste = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                    if (t.isNotEmpty()) js("window.dshPaste(${JSONObject.quote(t)})")
                })
        }
    }
}

@Composable
private fun KeyBar(mods: String, send: (String) -> Unit, mod: (String) -> Unit, copy: () -> Unit, paste: () -> Unit) {
    val keys = listOf("Esc" to "\u001b", "Tab" to "\t", "↑" to "\u001b[A", "↓" to "\u001b[B", "←" to "\u001b[D", "→" to "\u001b[C",
        "|" to "|", "/" to "/", "~" to "~", "-" to "-", "Home" to "\u001b[H", "End" to "\u001b[F", "PgUp" to "\u001b[5~", "PgDn" to "\u001b[6~", "^C" to "\u0003", "^D" to "\u0004", "^L" to "\u000c")
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(mods.contains("ctrl"), { mod("ctrl") }, label = { Text("Ctrl", fontSize = 13.sp) }, modifier = Modifier.padding(horizontal = 2.dp))
            FilterChip(mods.contains("alt"), { mod("alt") }, label = { Text("Alt", fontSize = 13.sp) }, modifier = Modifier.padding(horizontal = 2.dp))
            keys.forEach { (label, seq) -> TextButton(onClick = { send(seq) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.heightIn(min = 36.dp)) { Text(label, fontSize = 14.sp) } }
            IconButton(onClick = copy) { Icon(Icons.Default.ContentCopy, L.t("复制选中", "Copy selection"), Modifier.size(20.dp)) }
            IconButton(onClick = paste) { Icon(Icons.Default.ContentPaste, L.t("粘贴", "Paste"), Modifier.size(20.dp)) }
        }
    }
}

private class TermBridge(private val ctx: Context, private val onState: (String, String) -> Unit, private val onMods: (String) -> Unit) {
    @JavascriptInterface fun onState(s: String, d: String) { if (s == "mods") onMods(d) else onState(s, d) }
    @JavascriptInterface fun copy(text: String) {
        if (text.isEmpty()) return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("terminal", text))
    }
}
