package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jediterm.terminal.TerminalColor
import com.jediterm.terminal.TextStyle
import com.jediterm.terminal.ui.JediTermWidget
import com.jediterm.terminal.ui.settings.DefaultSettingsProvider
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.desktop.DeskShell
import com.qdmz.dsh.desktop.DeskTerminals
import com.qdmz.dsh.desktop.DeskTunnels
import com.qdmz.dsh.desktop.WsTtyConnector
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * 桌面版终端（v0.3.0 起内置）：扩展包终端模块（方式 A，127.0.0.1:8933）经 DSH 加密预览管道映射到本机，
 * 用 JediTerm（JetBrains 的 Java 终端模拟器，完整 xterm 转义序列、鼠标、备用屏、滚动缓冲）直接画在窗口里。
 * 多标签，每个标签一个独立 shell；切到别的页面再回来会话还在（程序运行期间保留）。
 * 断线后「重新连接」沿用同一会话 id，扩展包会回放断线期间的输出并接上原 shell。
 * 「在系统浏览器打开」保留为备用（xterm.js 页面，同 0.1/0.2 版）。
 */
@Composable
fun TerminalScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val h = rememberCompanion()
    val host by AppState.host.collectAsState()
    val inst = host?.instanceId ?: ""
    var err by remember { mutableStateOf("") }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val sessions = DeskTerminals.sessions.filter { it.instanceId == inst }

    LaunchedEffect(inst) { DeskTerminals.keepOnly(inst) }

    /** 取票据 + 映射终端端口，返回 ws:// 地址（不含会话参数）。在 IO 线程调用。 */
    fun wsUrl(): String {
        val c = h.client ?: throw IllegalStateException(L.t("扩展包未连接", "Companion not connected"))
        val (ticket, port) = DeskTerminals.ticketOf(c.terminalTicket())
        val tunnel = runBlocking { DeskTunnels.open(api, L.t("终端", "Terminal"), port ?: DshCompanion.TERM_PORT) }
        return "ws://127.0.0.1:${tunnel.localPort}/term/ws?t=" + java.net.URLEncoder.encode(ticket, "UTF-8")
    }

    fun newSession() {
        val s = DeskTerminals.Session(DeskTerminals.newSid(), DeskTerminals.nextTitle(), inst)
        val conn = WsTtyConnector(s.sid, ::wsUrl) { st, msg -> s.state = st; s.message = msg }
        s.connector = conn
        DeskTerminals.sessions.add(s)
        DeskTerminals.selected = DeskTerminals.sessions.indexOf(s)
        scope.launch(Dispatchers.IO) { conn.connect() }
    }

    fun openInBrowser() {
        err = ""
        scope.launch {
            try {
                val t = withContext(Dispatchers.IO) { h.client!!.terminalTicket() }
                val (ticket, port) = DeskTerminals.ticketOf(t)
                val tunnel = DeskTunnels.open(api, L.t("终端", "Terminal"), port ?: DshCompanion.TERM_PORT)
                DeskShell.browse(tunnel.url("/term/?t=" + java.net.URLEncoder.encode(ticket, "UTF-8") + "&s=b" + System.currentTimeMillis().toString(36)))
            } catch (e: Exception) { err = (e as? ApiError)?.let { "${it.code}: ${it.hostMessage}" } ?: e.userText() }
        }
    }

    val cur = sessions.getOrNull(DeskTerminals.selected.coerceIn(0, (sessions.size - 1).coerceAtLeast(0)))
    ScreenScaffold(L.t("终端", "Terminal"), subtitle = when (cur?.state) {
        WsTtyConnector.State.Connected -> L.t("已连接 · 宿主 shell（经 DSH 加密通道）", "Connected · host shell (over DSH's encrypted channel)")
        WsTtyConnector.State.Connecting -> L.t("连接中…", "Connecting…")
        WsTtyConnector.State.Disconnected -> L.t("连接已断开", "Disconnected")
        WsTtyConnector.State.Exited -> L.t("会话已结束", "Session ended")
        WsTtyConnector.State.Failed -> L.t("连接失败", "Connection failed")
        null -> L.t("经 DSH 加密通道，不开 SSH 端口", "Over DSH's encrypted channel, no SSH port")
    }, navigationIcon = { DrawerButton() }, actions = {
        if (h.phase == CompPhase.Ready && h.status?.terminalInstalled != false) {
            IconButton(onClick = { newSession() }) { Icon(Icons.Default.Add, L.t("新终端", "New terminal")) }
            IconButton(onClick = { openInBrowser() }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, L.t("在系统浏览器打开（备用）", "Open in system browser (fallback)")) }
        }
    }) { pad ->
        if (CompanionGate(h, L.t("终端", "Terminal"), listOf("terminal"), Modifier.padding(pad)) { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }) return@ScreenScaffold
        val st = h.status
        if (st != null && !st.terminalInstalled) {
            Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InfoBanner(L.t("扩展包已安装，但没有终端模块。在服务器上追加 --terminal（终端以哪个系统用户登录用 --terminal-user 指定，默认 sudo 前的用户）：", "The companion is installed without the terminal module. Add --terminal on the server (pick the login user with --terminal-user; defaults to the user who ran sudo):"), "info")
                CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("credentials", "connectors", "terminal")))
            }
            return@ScreenScaffold
        }
        // 第一次进来自动开一个
        LaunchedEffect(h.version) { if (DeskTerminals.sessions.none { it.instanceId == inst }) newSession() }
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (err.isNotBlank()) InfoBanner(L.t("终端连接失败：", "Terminal failed: ") + err, "error")
            // 标签条
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                sessions.forEach { s ->
                    val sel = s === cur
                    val dot = when (s.state) {
                        WsTtyConnector.State.Connected -> Color(0xFF2E9E5B); WsTtyConnector.State.Connecting -> Color(0xFFE0A100)
                        WsTtyConnector.State.Exited -> Color(0xFF9E9E9E); else -> Color(0xFFD14343)
                    }
                    Surface(shape = MaterialTheme.shapes.small, color = if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { DeskTerminals.selected = DeskTerminals.sessions.indexOf(s) }) {
                        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                            Spacer(Modifier.width(6.dp))
                            Text(s.title, style = MaterialTheme.typography.labelLarge)
                            IconButton(onClick = { DeskTerminals.close(s, kill = true) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, L.t("关闭并结束会话", "Close and end session"), Modifier.size(16.dp)) }
                        }
                    }
                }
                TextButton(onClick = { newSession() }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("新终端", "New terminal")) }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { DeskTermFont.set(DeskTermFont.size - 1f) }, enabled = DeskTermFont.size > 8f) { Icon(Icons.Default.TextDecrease, L.t("缩小字号", "Smaller text")) }
                Text("${DeskTermFont.size.toInt()}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.clickable { DeskTermFont.set(14f) })
                IconButton(onClick = { DeskTermFont.set(DeskTermFont.size + 1f) }, enabled = DeskTermFont.size < 32f) { Icon(Icons.Default.TextIncrease, L.t("放大字号", "Larger text")) }
            }
            if (cur == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { newSession() }) { Icon(Icons.Default.Terminal, null); Spacer(Modifier.width(6.dp)); Text(L.t("打开终端", "Open terminal")) }
                }
                return@Column
            }
            // 断线 / 失败 / 结束时的提示条
            when (cur.state) {
                WsTtyConnector.State.Disconnected, WsTtyConnector.State.Failed -> Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (cur.state == WsTtyConnector.State.Failed) L.t("连接失败：", "Connection failed: ") else L.t("连接已断开：", "Disconnected: ")) +
                        (if (cur.message == "taken-over") L.t("这个会话在别处（另一个窗口 / 浏览器）打开了", "this session was opened elsewhere (another window / browser)") else cur.message.ifBlank { "-" }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { val c = cur.connector; scope.launch(Dispatchers.IO) { c?.connect() } }) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("重新连接", "Reconnect")) }
                }
                WsTtyConnector.State.Exited -> Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(L.t("这个 shell 已退出。", "This shell has exited."), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { DeskTerminals.close(cur, kill = false); newSession() }) { Text(L.t("关闭并新开", "Close and open new")) }
                }
                else -> {}
            }
            Text(L.t("复制 / 粘贴：选中即可右键复制，Ctrl+Shift+C / Ctrl+Shift+V（macOS ⌘C / ⌘V）；右键菜单还有查找、清屏。",
                "Copy / paste: select and right-click, or Ctrl+Shift+C / Ctrl+Shift+V (⌘C / ⌘V on macOS); the right-click menu also has Find and Clear."),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
            val bg = if (dark) Color(0xFF15171E) else Color(0xFFFBFBFD)
            key(cur.sid, dark) {
                SwingPanel(background = bg, modifier = Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), factory = {
                    (cur.widget as? JediTermWidget)?.takeIf { it.getClientProperty("dsh.dark") == dark } ?: run {
                        (cur.widget as? JediTermWidget)?.let { old -> try { old.stop() } catch (_: Exception) {} }
                        val w = JediTermWidget(cur.connector?.cols ?: 100, cur.connector?.rows ?: 30, DeskTermSettings(dark))
                        w.putClientProperty("dsh.dark", dark)
                        cur.connector?.let { w.setTtyConnector(it); w.start() }
                        cur.widget = w
                        w
                    }
                }, update = { it.requestFocusInWindow() })
            }
        }
    }
}

// 终端字号（0.5.0，与安卓终端的放大 / 缩小字号对应）：存偏好，改动后对已打开的终端就地重排。
object DeskTermFont {
    private fun prefs() = com.qdmz.dsh.data.AppState.store.prefs
    var size by mutableStateOf(try { prefs().getFloat("termFontSize", 14f) } catch (_: Exception) { 14f }.coerceIn(8f, 32f)); private set
    fun set(v: Float) {
        size = v.coerceIn(8f, 32f)
        prefs().edit().putFloat("termFontSize", size).apply()
        javax.swing.SwingUtilities.invokeLater {
            DeskTerminals.sessions.forEach { s ->
                val w = s.widget as? JediTermWidget ?: return@forEach
                try {
                    val m = com.jediterm.terminal.ui.TerminalPanel::class.java.getDeclaredMethod("reinitFontAndResize")
                    m.isAccessible = true; m.invoke(w.terminalPanel)
                } catch (_: Throwable) {}
            }
        }
    }
}

/** JediTerm 外观：跟随亮 / 暗主题，等宽字体（逻辑字体 Monospaced 在 Windows / Linux 都会回落到系统中文字体）。 */
class DeskTermSettings(private val dark: Boolean) : DefaultSettingsProvider() {
    private val fg = if (dark) TerminalColor.rgb(0xE6, 0xE8, 0xEF) else TerminalColor.rgb(0x1F, 0x23, 0x2B)
    private val bg = if (dark) TerminalColor.rgb(0x15, 0x17, 0x1E) else TerminalColor.rgb(0xFB, 0xFB, 0xFD)
    override fun getDefaultForeground(): TerminalColor = fg
    override fun getDefaultBackground(): TerminalColor = bg
    override fun getDefaultStyle(): TextStyle = TextStyle(fg, bg)
    override fun getTerminalFont(): java.awt.Font = java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, terminalFontSize.toInt())
    override fun getTerminalFontSize(): Float = DeskTermFont.size
    override fun getBufferMaxLinesCount(): Int = 5000
    override fun audibleBell(): Boolean = false
    override fun useAntialiasing(): Boolean = true
}
