package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.desktop.DeskShell
import com.qdmz.dsh.desktop.DeskTunnels
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 桌面版终端（扩展包终端模块，方式 A）：向扩展包要一次性票据，把终端端口（默认 8933）经加密通道映射到本机，
 * 再用系统浏览器打开 xterm.js 终端页——桌面有完整键盘，不需要安卓版的快捷键条。每点一次「新终端」开一个独立 shell。
 */
@Composable
fun TerminalScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val h = rememberCompanion()
    val host by AppState.host.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var opened by remember { mutableIntStateOf(0) }

    fun openTerminal() {
        busy = true; err = ""
        scope.launch {
            try {
                val t = withContext(Dispatchers.IO) { h.client!!.terminalTicket() }
                val tunnel = DeskTunnels.open(api, L.t("终端", "Terminal"), t.int("port", DshCompanion.TERM_PORT))
                val sid = "d" + System.currentTimeMillis().toString(36)
                DeskShell.browse(tunnel.url("/term/?t=" + java.net.URLEncoder.encode(t.str("ticket"), "UTF-8") + "&s=" + sid))
                opened++
            } catch (e: Exception) { err = (e as? ApiError)?.let { "${it.code}: ${it.hostMessage}" } ?: e.userText() }
            busy = false
        }
    }

    ScreenScaffold(L.t("终端", "Terminal"), subtitle = L.t("经 DSH 加密通道，不开 SSH 端口", "Over DSH's encrypted channel, no SSH port"), navigationIcon = { DrawerButton() }) { pad ->
        if (CompanionGate(h, L.t("终端", "Terminal"), listOf("terminal"), Modifier.padding(pad)) { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }) return@ScreenScaffold
        val st = h.status
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (st != null && !st.terminalInstalled) {
                InfoBanner(L.t("扩展包已安装，但没有终端模块。在服务器上追加 --terminal（终端以哪个系统用户登录用 --terminal-user 指定，默认 sudo 前的用户）：", "The companion is installed without the terminal module. Add --terminal on the server (pick the login user with --terminal-user; defaults to the user who ran sudo):"), "info")
                CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("credentials", "connectors", "terminal")))
                return@Column
            }
            DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Text(L.t("在系统浏览器里打开宿主 shell。每个窗口是一个独立会话，关掉浏览器标签即结束。", "Open a host shell in your system browser. Each window is an independent session; closing the tab ends it."),
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { openTerminal() }, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(6.dp))
                    Text(if (opened == 0) L.t("打开终端", "Open terminal") else L.t("再开一个终端", "Open another terminal"))
                }
                if (busy) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            if (err.isNotBlank()) InfoBanner(L.t("终端连接失败：", "Terminal failed: ") + err, "error")
        }
    }
}
