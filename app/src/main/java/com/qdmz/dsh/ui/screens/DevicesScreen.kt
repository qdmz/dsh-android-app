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
                listOf(L.t("本机连接", "This connection"), L.t("已配对设备", "Paired devices"), L.t("中转与局域网", "Relay & LAN"), L.t("收件箱与开关", "Inbox & switches")).forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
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
        SectionHeader(L.t("当前电脑", "Current computer")) { TextButton(onClick = { rename = true }) { Text(L.t("改名", "Rename")) } }
        KeyValue(L.t("名称", "Name"), h.hostName.ifBlank { "—" })
        KeyValue(L.t("实例号", "Instance ID"), h.instanceId, true)
        KeyValue(L.t("系统", "System"), h.hostPlatform.ifBlank { status.state.data?.str("platform") ?: "" })
        KeyValue(L.t("设备 ID", "Device ID"), h.deviceId, true)
        KeyValue(L.t("凭据到期", "Credential expires"), if (h.credentialExpiresAt > 0) formatFullTime(h.credentialExpiresAt) else "—")
        KeyValue(L.t("时钟偏移", "Clock offset"), "${h.clockOffsetMs} ms")
        KeyValue(L.t("协议", "Protocol"), L.t("v${h.proto}（端到端加密）", "v${h.proto} (end-to-end encrypted)"))
        SectionHeader(L.t("连接线路（按顺序尝试）", "Routes (tried in order)")) {
            Row {
                TextButton(onClick = { scope.act(ctx, L.t("已从宿主刷新线路", "Routes refreshed from host")) { AppState.refreshCandidates() } }) { Text(L.t("从宿主刷新", "Refresh from host")) }
                TextButton(onClick = { addUrl = true }) { Text(L.t("添加", "Add")) }
            }
        }
        h.candidates.forEachIndexed { i, c ->
            ListItem(
                modifier = Modifier.clickable { AppState.setCandidates(h.candidates, i); HostWatcher.refreshNow() },
                leadingContent = { RadioButton(i == h.activeCandidate, null) },
                headlineContent = { Text(c.url, style = MaterialTheme.typography.bodySmall) },
                supportingContent = { Text((if (c.kind == "relay") L.t("中转", "Relay") else L.t("局域网/直连", "LAN / direct")) + (health[c.url]?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { scope.launch { val r = withContext(Dispatchers.IO) { ApiClient.health(c.url) }; health = health + (c.url to if (r?.bool("ok") == true) L.t("可达", "Reachable") else L.t("不可达", "Unreachable")) } }) { Icon(Icons.Default.NetworkCheck, L.t("探活", "Probe")) }
                        IconButton(onClick = { AppState.setCandidates(h.candidates.filterIndexed { j, _ -> j != i }, if (h.activeCandidate >= i) maxOf(0, h.activeCandidate - 1) else h.activeCandidate) }, enabled = h.candidates.size > 1) { Icon(Icons.Default.Close, L.t("移除", "Remove")) }
                    }
                },
            )
        }
        SectionHeader(L.t("宿主状态", "Host status")) { TextButton(onClick = { status.reload() }) { Text(L.t("刷新", "Refresh")) } }
        status.state.data?.let { ReadableData(it, hideKeys = setOf("p2p", "cloudflare", "customRoutes", "forgeCapabilities", "subagentCapabilities", "relayUrls")) } ?: status.state.error?.let { ErrorCard(it, status.state.cause) { status.reload() } } ?: SkeletonList(2)
        SectionHeader(L.t("已配对的电脑（${hosts.size}）", "Paired computers (${hosts.size})"))
        hosts.forEach { hs ->
            ListItem(modifier = Modifier.clickable { AppState.switchTo(hs.instanceId); HostWatcher.resetForHost(); Nav.root(Route.Home) },
                leadingContent = { RadioButton(hs.instanceId == h.instanceId, null) },
                headlineContent = { Text(hs.hostName.ifBlank { hs.instanceId.take(12) }) },
                supportingContent = { Text(L.t("配对于 ", "Paired ") + formatFullTime(hs.pairedAt), style = MaterialTheme.typography.labelSmall) })
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Nav.push(Route.Pair) }) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(4.dp)); Text(L.t("配对另一台电脑", "Pair another computer")) }
            OutlinedButton(onClick = { unpair = true }) { Text(L.t("解除配对", "Unpair"), color = MaterialTheme.colorScheme.error) }
        }
    }
    if (addUrl) InputDialog(L.t("添加线路", "Add route"), label = L.t("http(s)://地址:端口", "http(s)://address:port"), onDismiss = { addUrl = false }) { u ->
        val url = u.trim().trimEnd('/')
        // 用户手动添加的线路属于配对主机候选：协议须 http(s)、地址不带账号密码（明文策略见 CleartextPolicy）
        if (CleartextPolicy.isAllowedHostUrl(url, pairedCandidate = true)) AppState.setCandidates(h.candidates + ConnectCandidate(url, if (url.startsWith("https")) "relay" else "lan"), h.activeCandidate)
    }
    if (rename) InputDialog(L.t("电脑名称（仅本机显示）", "Computer name (shown only on this phone)"), h.hostName, onDismiss = { rename = false }) { AppState.renameHost(h.instanceId, it.trim()) }
    if (unpair) ConfirmDialog(L.t("解除配对", "Unpair"), L.t("将通知电脑吊销本机凭据并清除本地记录，之后需要重新扫码。", "The computer will be told to revoke this phone's credential and local records will be cleared; you'll need to scan again."), L.t("解除", "Unpair"), true, { unpair = false }) {
        scope.launch { AppState.unpair(h.instanceId, true); HostWatcher.resetForHost(); Nav.root(Route.Home) }
    }
}

@Composable
private fun PairedDevicesTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.pairedDevices() }
    var revoke by remember { mutableStateOf<JsonObject?>(null) }
    val host by AppState.host.collectAsState()
    val me = host?.deviceId
    LoadView(loader) { d ->
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(L.t("这台电脑上仍有效的手机。吊销后对方需要重新扫码。", "Phones still valid on this computer. A revoked phone must scan again."), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            d.objs("devices").forEach { dev ->
                val self = dev.str("deviceId") == me
                ListItem(
                    leadingContent = { Icon(Icons.Default.PhoneAndroid, null) },
                    headlineContent = { Text(dev.str("name").ifBlank { dev.str("model") }.ifBlank { L.t("设备", "Device") } + if (self) L.t("（本机）", " (this phone)") else "") },
                    supportingContent = { Text(listOf(dev.str("platform"), dev.str("model"), "v" + dev.str("appVersion"), L.t("最近 ", "Last ") + formatTime(dev.long("lastSeenAt"))).filter { it.isNotBlank() && it != "v" }.joinToString(" · "), style = MaterialTheme.typography.labelSmall) },
                    trailingContent = { if (!self) TextButton(onClick = { revoke = dev }) { Text(L.t("吊销", "Revoke"), color = MaterialTheme.colorScheme.error) } },
                )
            }
        }
    }
    revoke?.let { dev -> ConfirmDialog(L.t("吊销设备", "Revoke device"), L.t("吊销 ${dev.str("name")}？", "Revoke ${dev.str("name")}?"), L.t("吊销", "Revoke"), true, { revoke = null }) {
        scope.act(ctx, L.t("已吊销", "Revoked"), { loader.reload() }) { api.revokeDevice(dev.str("deviceId")) }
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
            Text(L.t("修改中转 / 局域网配置可能让当前连接断开（尤其是本机正在走的那条线路），请谨慎。", "Changing relay / LAN settings may drop the current connection (especially the route this phone is using). Be careful."), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = DshColors.warn)
            @Composable fun toggle(label: String, key: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f)); Switch(c.bool(key), { v ->
                    scope.act(ctx, L.t("已保存", "Saved"), { loader.reload(true) }) { if (key == "enabled") api.relayEnabled(v) else api.relayConfigSave(jsonOf(key to v)) }
                })
            }
            @Composable fun text(label: String, key: String) = ListItem(modifier = Modifier.clickable { edit = key to c[key].display() },
                headlineContent = { Text(label) }, supportingContent = { Text(c[key].display().ifBlank { L.t("（未设置）", "(not set)") }) }, trailingContent = { Icon(Icons.Default.Edit, null) })
            toggle(L.t("远程控制（中转）总开关", "Remote control (relay) master switch"), "enabled")
            text(L.t("电脑名称", "Computer name"), "name")
            text(L.t("中转地址 relayUrl", "Relay URL (relayUrl)"), "relayUrl")
            toggle(L.t("局域网直连", "LAN direct"), "lanEnabled")
            toggle(L.t("局域网发现", "LAN discovery"), "lanDiscoveryEnabled")
            toggle(L.t("固定局域网端口", "Fixed LAN port"), "lanPortFixed")
            text(L.t("局域网端口", "LAN port"), "lanPort")
            text(L.t("配对策略（code / deny）", "Pairing policy (code / deny)"), "pairingPolicy")
            text(L.t("IP 版本策略", "IP version policy"), "ipVersionPolicy")
            toggle(L.t("上报连接状态到控制面", "Report connection status to control plane"), "controlReportEnabled")
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.act(ctx, L.t("已请求重连", "Reconnect requested")) { result = api.relayReconnect() } }) { Text(L.t("重连", "Reconnect")) }
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayDiagnostics() } }) { Text(L.t("诊断", "Diagnostics")) }
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayProbe() } }) { Text(L.t("探测", "Probe")) }
            }
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { scope.act(ctx) { result = api.relayCheckPort() } }) { Text(L.t("检查端口", "Check port")) }
                OutlinedButton(onClick = { scope.act(ctx, L.t("已重启中转边车", "Relay sidecar restarted")) { result = api.relayRestartSidecar() } }) { Text(L.t("重启边车", "Restart sidecar")) }
            }
            result?.let { SectionHeader(L.t("结果", "Result")); ReadableData(it) }
            SectionHeader(L.t("完整配置", "Full config"))
            ReadableData(c)
        }
    }
    edit?.let { (key, cur) -> InputDialog(L.t("修改 $key", "Edit $key"), cur, number = key == "lanPort", onDismiss = { edit = null }) { v ->
        val value: Any? = if (key == "lanPort") v.trim().toIntOrNull() else v.trim()
        scope.act(ctx, L.t("已保存", "Saved"), { loader.reload(true) }) { api.relayConfigSave(jsonOf(key to value)) }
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
        SectionHeader(L.t("手机上传收件箱", "Phone upload inbox")) { TextButton(onClick = { inbox.reload() }) { Text(L.t("刷新", "Refresh")) } }
        inbox.state.data?.let { d ->
            KeyValue(L.t("位置", "Location"), d.str("root"), true)
            KeyValue(L.t("文件", "Files"), L.t("${d.long("files")} 个 · ${formatBytes(d.long("bytes"))}", "${d.long("files")} files · ${formatBytes(d.long("bytes"))}"))
            KeyValue(L.t("可清理", "Cleanable"), L.t("${d.long("deletableFiles")} 个 · ${formatBytes(d.long("deletableBytes"))}", "${d.long("deletableFiles")} files · ${formatBytes(d.long("deletableBytes"))}"))
            KeyValue(L.t("保留", "Keep"), L.t("${d.long("keepHours")} 小时", "${d.long("keepHours")} h"))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L.t("按龄自动清理", "Auto-clean by age"), Modifier.weight(1f)); Switch(d.bool("autoClear"), { v -> scope.act(ctx, onDone = { inbox.reload(true) }) { api.inboxAuto(v) } })
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                OutlinedButton(onClick = { Nav.push(Route.Files(d.str("root"), null, L.t("收件箱", "Inbox"))) }) { Text(L.t("浏览", "Browse")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { clear = true }) { Text(L.t("清理过期文件", "Clean expired files")) }
            }
        } ?: Text(inbox.state.error ?: L.t("加载中…", "Loading…"), Modifier.padding(16.dp))
        SectionHeader(L.t("过程播报", "Narration"))
        narration.state.data?.let { d ->
            if (d.str("error").isNotEmpty()) Text(d.str("error"), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L.t("让宿主在运行时播报过程", "Let the host narrate progress while running"), Modifier.weight(1f)); Switch(d.bool("enabled"), { v -> scope.act(ctx, onDone = { narration.reload(true) }) { api.setNarration(v) } })
            }
        }
    }
    if (clear) ConfirmDialog(L.t("清理收件箱", "Clean inbox"), L.t("删除超过保留时长的文件？", "Delete files older than the retention period?"), L.t("清理", "Clean"), true, { clear = false }) { scope.act(ctx, L.t("已清理", "Cleaned"), { inbox.reload() }) { api.inboxClear() } }
}
