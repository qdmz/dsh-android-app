package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

@Composable
fun DevicesScreen() {
    var tab by remember { mutableIntStateOf(0) }
    ScreenScaffold(L.t("设备与连接", "Devices"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad)) {
            ScrollableTabRow(tab, edgePadding = 8.dp) {
                listOf("本机连接", "已配对设备", "中转与局域网", "收件箱与开关").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            when (tab) { 0 -> ConnectionTab(); 1 -> PairedDevicesTab(); 2 -> RelayTab(); 3 -> InboxTogglesTab() }
        }
    }
}

@Composable
private fun ConnectionTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val host by AppState.host.collectAsState()
    val hosts by AppState.hosts.collectAsState()
    val api = AppState.api ?: return
    val status = rememberLoader(host?.instanceId) { api.status() }
    var health by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var addUrl by remember { mutableStateOf(false) }
    var unpair by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    val h = host ?: return
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionHeader("当前电脑") { TextButton(onClick = { rename = true }) { Text(L.t("改名", "Rename")) } }
        KeyValue("名称", h.hostName.ifBlank { "—" })
        KeyValue("实例号", h.instanceId, true)
        KeyValue("系统", h.hostPlatform.ifBlank { status.state.data?.str("platform") ?: "" })
        KeyValue("设备 ID", h.deviceId, true)
        KeyValue("凭据到期", if (h.credentialExpiresAt > 0) formatFullTime(h.credentialExpiresAt) else "—")
        KeyValue("时钟偏移", "${h.clockOffsetMs} ms")
        KeyValue("协议", "v${h.proto}（端到端加密）")
        SectionHeader("连接线路（按顺序尝试）") {
            Row {
                TextButton(onClick = { scope.act(ctx, "已从宿主刷新线路") { AppState.refreshCandidates() } }) { Text("从宿主刷新") }
                TextButton(onClick = { addUrl = true }) { Text(L.t("添加", "Add")) }
            }
        }
        h.candidates.forEachIndexed { i, c ->
            ListItem(
                modifier = Modifier.clickable { AppState.setCandidates(h.candidates, i); HostWatcher.refreshNow() },
                leadingContent = { RadioButton(i == h.activeCandidate, null) },
                headlineContent = { Text(c.url, style = MaterialTheme.typography.bodySmall) },
                supportingContent = { Text((if (c.kind == "relay") "中转" else "局域网/直连") + (health[c.url]?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { scope.launch { val r = withContext(Dispatchers.IO) { ApiClient.health(c.url) }; health = health + (c.url to if (r?.bool("ok") == true) "可达" else "不可达") } }) { Icon(Icons.Default.NetworkCheck, "探活") }
                        IconButton(onClick = { AppState.setCandidates(h.candidates.filterIndexed { j, _ -> j != i }, if (h.activeCandidate >= i) maxOf(0, h.activeCandidate - 1) else h.activeCandidate) }, enabled = h.candidates.size > 1) { Icon(Icons.Default.Close, "移除") }
                    }
                },
            )
        }
        SectionHeader("宿主状态") { TextButton(onClick = { status.reload() }) { Text(L.t("刷新", "Refresh")) } }
        status.state.data?.let { ReadableData(it, hideKeys = setOf("p2p", "cloudflare", "customRoutes", "forgeCapabilities", "subagentCapabilities", "relayUrls")) } ?: status.state.error?.let { ErrorCard(it, status.state.cause) { status.reload() } } ?: SkeletonList(2)
        SectionHeader("已配对的电脑（${hosts.size}）")
        hosts.forEach { hs ->
            ListItem(modifier = Modifier.clickable { AppState.switchTo(hs.instanceId); HostWatcher.resetForHost(); Nav.root(Route.Sessions) },
                leadingContent = { RadioButton(hs.instanceId == h.instanceId, null) },
                headlineContent = { Text(hs.hostName.ifBlank { hs.instanceId.take(12) }) },
                supportingContent = { Text("配对于 " + formatFullTime(hs.pairedAt), style = MaterialTheme.typography.labelSmall) })
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Nav.push(Route.Pair) }) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(4.dp)); Text(L.t("配对另一台电脑", "Pair another computer")) }
            OutlinedButton(onClick = { unpair = true }) { Text("解除配对", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (addUrl) InputDialog("添加线路", label = "http(s)://地址:端口", onDismiss = { addUrl = false }) { u ->
        val url = u.trim().trimEnd('/')
        if (url.startsWith("http")) AppState.setCandidates(h.candidates + ConnectCandidate(url, if (url.startsWith("https")) "relay" else "lan"), h.activeCandidate)
    }
    if (rename) InputDialog("电脑名称（仅本机显示）", h.hostName, onDismiss = { rename = false }) { AppState.renameHost(h.instanceId, it.trim()) }
    if (unpair) ConfirmDialog("解除配对", "将通知电脑吊销本机凭据并清除本地记录，之后需要重新扫码。", "解除", true, { unpair = false }) {
        scope.launch { AppState.unpair(h.instanceId, true); HostWatcher.resetForHost(); Nav.root(Route.Sessions) }
    }
}

@Composable
private fun PairedDevicesTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.pairedDevices() }
    var revoke by remember { mutableStateOf<JsonObject?>(null) }
    val me = AppState.host.value?.deviceId
    LoadView(loader) { d ->
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("这台电脑上仍有效的手机。吊销后对方需要重新扫码。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            d.objs("devices").forEach { dev ->
                val self = dev.str("deviceId") == me
                ListItem(
                    leadingContent = { Icon(Icons.Default.PhoneAndroid, null) },
                    headlineContent = { Text(dev.str("name").ifBlank { dev.str("model") }.ifBlank { "设备" } + if (self) "（本机）" else "") },
                    supportingContent = { Text(listOf(dev.str("platform"), dev.str("model"), "v" + dev.str("appVersion"), "最近 " + formatTime(dev.long("lastSeenAt"))).filter { it.isNotBlank() && it != "v" }.joinToString(" · "), style = MaterialTheme.typography.labelSmall) },
                    trailingContent = { if (!self) TextButton(onClick = { revoke = dev }) { Text("吊销", color = MaterialTheme.colorScheme.error) } },
                )
            }
        }
    }
    revoke?.let { dev -> ConfirmDialog("吊销设备", "吊销 ${dev.str("name")}？", "吊销", true, { revoke = null }) {
        scope.act(ctx, "已吊销", { loader.reload() }) { api.revokeDevice(dev.str("deviceId")) }
    } }
}

@Composable
private fun RelayTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.relayConfig() }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    var edit by remember { mutableStateOf<Pair<String, String>?>(null) }
    LoadView(loader) { d ->
        val c = d.o("config") ?: d
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("修改中转 / 局域网配置可能让当前连接断开（尤其是本机正在走的那条线路），请谨慎。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = DshColors.warn)
            @Composable fun toggle(label: String, key: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f)); Switch(c.bool(key), { v ->
                    scope.act(ctx, "已保存", { loader.reload(true) }) { if (key == "enabled") api.relayEnabled(v) else api.relayConfigSave(jsonOf(key to v)) }
                })
            }
            @Composable fun text(label: String, key: String) = ListItem(modifier = Modifier.clickable { edit = key to c[key].display() },
                headlineContent = { Text(label) }, supportingContent = { Text(c[key].display().ifBlank { "（未设置）" }) }, trailingContent = { Icon(Icons.Default.Edit, null) })
            toggle("远程控制（中转）总开关", "enabled")
            text("电脑名称", "name")
            text("中转地址 relayUrl", "relayUrl")
            toggle("局域网直连", "lanEnabled")
            toggle("局域网发现", "lanDiscoveryEnabled")
            toggle("固定局域网端口", "lanPortFixed")
            text("局域网端口", "lanPort")
            text("配对策略（code / deny）", "pairingPolicy")
            text("IP 版本策略", "ipVersionPolicy")
            toggle("上报连接状态到控制面", "controlReportEnabled")
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.act(ctx, "已请求重连") { result = api.relayReconnect() } }) { Text(L.t("重连", "Reconnect")) }
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayDiagnostics() } }) { Text(L.t("诊断", "Diagnostics")) }
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayProbe() } }) { Text("探测") }
            }
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayCheckPort() } }) { Text("检查端口") }
                OutlinedButton(onClick = { scope.act(ctx, "已重启中转边车") { result = api.relayRestartSidecar() } }) { Text("重启边车") }
            }
            result?.let { SectionHeader("结果"); ReadableData(it) }
            SectionHeader("完整配置")
            ReadableData(c)
        }
    }
    edit?.let { (key, cur) -> InputDialog("修改 $key", cur, number = key == "lanPort", onDismiss = { edit = null }) { v ->
        val value: Any? = if (key == "lanPort") v.trim().toIntOrNull() else v.trim()
        scope.act(ctx, "已保存", { loader.reload(true) }) { api.relayConfigSave(jsonOf(key to value)) }
    } }
}

@Composable
private fun InboxTogglesTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val inbox = rememberLoader { api.inboxStatus() }
    val narration = rememberLoader { try { api.narration() } catch (e: Exception) { jsonOf("error" to e.userText()) } }
    var clear by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionHeader("手机上传收件箱") { TextButton(onClick = { inbox.reload() }) { Text(L.t("刷新", "Refresh")) } }
        inbox.state.data?.let { d ->
            KeyValue("位置", d.str("root"), true)
            KeyValue("文件", "${d.long("files")} 个 · ${formatBytes(d.long("bytes"))}")
            KeyValue("可清理", "${d.long("deletableFiles")} 个 · ${formatBytes(d.long("deletableBytes"))}")
            KeyValue("保留", "${d.long("keepHours")} 小时")
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("按龄自动清理", Modifier.weight(1f)); Switch(d.bool("autoClear"), { v -> scope.act(ctx, onDone = { inbox.reload(true) }) { api.inboxAuto(v) } })
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                OutlinedButton(onClick = { Nav.push(Route.Files(d.str("root"), null, "收件箱")) }) { Text(L.t("浏览", "Browse")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { clear = true }) { Text("清理过期文件") }
            }
        } ?: Text(inbox.state.error ?: "加载中…", Modifier.padding(16.dp))
        SectionHeader("过程播报")
        narration.state.data?.let { d ->
            if (d.str("error").isNotEmpty()) Text(d.str("error"), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("让宿主在运行时播报过程", Modifier.weight(1f)); Switch(d.bool("enabled"), { v -> scope.act(ctx, onDone = { narration.reload(true) }) { api.setNarration(v) } })
            }
        }
    }
    if (clear) ConfirmDialog("清理收件箱", "删除超过保留时长的文件？", "清理", true, { clear = false }) { scope.act(ctx, "已清理", { inbox.reload() }) { api.inboxClear() } }
}
