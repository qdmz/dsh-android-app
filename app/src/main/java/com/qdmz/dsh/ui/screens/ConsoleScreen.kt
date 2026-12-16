package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** 契约 §4 端点清单（不含流式与升级路由），供控制台挑选。GET 读、POST 写。 */
val CONTRACT_ENDPOINTS = listOf(
    "GET /status", "GET /connection-info", "GET /monitor", "GET /session?sessionId=", "GET /session/head?sessionId=", "GET /session/delivery?sessionId=",
    "GET /session/stats?sessionId=", "GET /stats/overview", "GET /session/goal?sessionId=", "POST /session/goal", "POST /session/queue/update",
    "GET /commands?sessionId=", "GET /session/changes?sessionId=", "GET /session/artifacts?sessionId=", "GET /session/run-timeline?sessionId=",
    "GET /session/stop-summary?sessionId=", "POST /session/side-question", "POST /session/team-mode", "POST /session/model-option", "GET /session/answer-sources?sessionId=",
    "GET /agent-presets", "GET /directory/roots", "POST /workspace/move", "GET /git/overview?workspaceId=",
    "GET /git/forge/capabilities?workspaceId=", "GET /git/forge/state?workspaceId=", "GET /git/worktree/state?workspaceId=",
    "GET /host-settings", "GET /llm/providers", "GET /llm/models", "GET /model-meta?q=", "GET /channels", "GET /deepseek-account",
    "GET /skills?sessionId=", "GET /skill/list", "GET /skill/trash", "GET /file-references?sessionId=", "GET /session-references?sessionId=",
    "GET /schedule/catalog", "GET /schedule/list?sessionId=", "GET /schedule/view?id=", "GET /schedule/history?id=",
    "POST /jobs/start", "POST /jobs/cancel", "GET /plugins", "GET /plugin/self", "GET /plugin/market", "GET /plugin/market/registries",
    "GET /plugin/update/status", "POST /plugin/update/check", "GET /extension/cards", "GET /extension/catalog", "GET /extension/dev/packages",
    "GET /inbox/status", "GET /narration", "GET /supervisor/tasks", "GET /supervisor/knowledge", "GET /paired-devices", "GET /device-profile",
    "GET /learning-switches", "GET /relay/config", "GET /relay/diagnostics", "POST /relay/probe", "GET /phone/status", "GET /phone/devices",
    "GET /pet/packs", "GET /voice/capabilities", "POST /host-web", "GET /history-key", "GET /sync/tickets",
)

/** 接口控制台：对任意契约端点发一条 v2 加密请求，查看解封后的回包（高级 / 排障用）。 */
@Composable
fun ConsoleScreen() {
    val api = AppState.api ?: return
    val scope = rememberCoroutineScope()
    var method by remember { mutableStateOf("GET") }
    var endpoint by remember { mutableStateOf("/status") }
    var query by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("{}") }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorCause by remember { mutableStateOf<Throwable?>(null) }
    var latency by remember { mutableLongStateOf(0L) }
    var sentLabel by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var confirmWrite by remember { mutableStateOf(false) }
    // 实时校验请求体：空 = 合法；否则是错误说明
    val bodyProblem = remember(body, method) {
        if (method != "POST" || body.isBlank()) null
        else when (val el = parseJsonOrNull(body)) {
            null -> L.t("不是合法的 JSON（检查引号、逗号、括号）", "Not valid JSON (check quotes, commas, brackets)")
            !is JsonObject -> L.t("请求体必须是 JSON 对象 { … }", "Body must be a JSON object { … }")
            else -> null
        }
    }
    /** 规范化端点：去掉 /api/mobile/v1 前缀与首尾空白；端点里带 ?a=b 时拆进查询参数。 */
    fun normalize() {
        var e = endpoint.trim()
        if (e.startsWith("http://") || e.startsWith("https://")) e = e.substringAfter("://").substringAfter('/', "").let { "/$it" }
        e = e.removePrefix(API_PREFIX).removePrefix("api/mobile/v1")
        if (e.contains('?')) {
            val q = e.substringAfter('?'); e = e.substringBefore('?')
            val extra = q.split('&').filter { it.contains('=') }.joinToString("\n")
            if (extra.isNotEmpty()) query = listOf(query.trim(), extra).filter { it.isNotEmpty() }.joinToString("\n")
        }
        endpoint = "/" + e.trimStart('/')
    }
    fun send() {
        busy = true; error = null; errorCause = null; result = null
        sentLabel = method + " /" + endpoint.trim().trimStart('/')
        scope.launch {
            val t0 = System.currentTimeMillis()
            try {
                val pairs = query.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0].trim() to it[1].trim() } }
                val priv = pairs.filter { it.first in setOf("path", "query", "refs") }
                val pub = pairs.filter { it.first !in setOf("path", "query", "refs") }
                val b = if (method == "POST") (parseJsonOrNull(body.ifBlank { "{}" }).obj() ?: throw IllegalArgumentException(L.t("请求体不是 JSON 对象", "Body is not a JSON object"))) else null
                result = api.client.request(method, API_PREFIX + "/" + endpoint.trim().trimStart('/'), pub,
                    priv.takeIf { it.isNotEmpty() }?.let { p -> jsonOf(*p.map { it.first to it.second }.toTypedArray()) }, b)
            } catch (e: Exception) { error = e.userText(); errorCause = e }
            latency = System.currentTimeMillis() - t0
            busy = false
        }
    }
    ScreenScaffold(L.t("接口控制台", "API console"), L.t("协议 v2 加密直连宿主端点", "Protocol v2, end-to-end encrypted"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(method == "GET", { method = "GET" }, label = { Text("GET") }); Spacer(Modifier.width(6.dp))
                FilterChip(method == "POST", { method = "POST" }, label = { Text("POST") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { pick = true }) { Icon(Icons.Default.List, null); Text(L.t("端点清单", "Endpoints")) }
            }
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text(L.t("端点（/api/mobile/v1 之后的部分，可直接粘贴完整路径）", "Endpoint (after /api/mobile/v1; full paths are accepted)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(query, { query = it }, label = { Text(L.t("查询参数，每行 key=value（path/query/refs 会自动加密放入 X-Dsh-Params）", "Query, one key=value per line (path/query/refs are encrypted into X-Dsh-Params)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (method == "POST") OutlinedTextField(body, { body = it }, label = { Text(L.t("JSON 请求体", "JSON body")) }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            if (method == "POST") {
                if (bodyProblem != null) Text("✗ " + bodyProblem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                else Text(L.t("✓ JSON 格式正确", "✓ Valid JSON"), color = com.qdmz.dsh.ui.theme.DshColors.add, style = MaterialTheme.typography.labelSmall)
                Row {
                    TextButton(onClick = { parseJsonOrNull(body)?.let { body = prettyJson(it) } }, enabled = bodyProblem == null && body.isNotBlank()) { Text(L.t("格式化", "Format")) }
                    TextButton(onClick = { body = "{}" }) { Text(L.t("清空", "Clear")) }
                }
                InfoBanner(L.t("POST 是写操作，会改动电脑上的数据或状态；发送前会再确认一次。", "POST is a write request and may change data on the host; you'll be asked to confirm."), "warn")
            }
            Button(onClick = {
                normalize()
                if (method == "POST") confirmWrite = true else send()
            }, enabled = !busy && (method != "POST" || bodyProblem == null)) { Text(if (busy) L.t("请求中…", "Sending…") else L.t("发送", "Send")) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (result != null || error != null) ConsoleResult(sentLabel, result, error, errorCause, latency)
        }
    }
    if (confirmWrite) ConfirmDialog(L.t("确认写操作", "Confirm write request"),
        L.t("即将向电脑上的 DSH 发送写请求：\n\nPOST ", "About to send a write request to the host:\n\nPOST ") + endpoint + "\n\n" + body.take(400) +
            L.t("\n\n这可能改动宿主数据、设置或正在运行的会话。确定发送？", "\n\nThis may change host data, settings or running sessions. Send it?"),
        L.t("发送", "Send"), danger = true, onDismiss = { confirmWrite = false }) { send() }
    if (pick) ChoiceDialog(L.t("契约端点", "Contract endpoints"), CONTRACT_ENDPOINTS.map { it to it }, null, { pick = false }) { e ->
        val (m, rest) = e.split(' ', limit = 2)
        method = m
        endpoint = rest.substringBefore('?')
        query = rest.substringAfter('?', "").let { if (it.isEmpty()) "" else it.replace("&", "\n") }
    }
}

/** 控制台回包：状态 / 耗时 / 大小药丸 + 复制 + 「树形 / 原文（高亮）」两种视图。 */
@Composable
private fun ConsoleResult(label: String, result: JsonObject?, error: String?, cause: Throwable?, latencyMs: Long) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var view by remember { mutableIntStateOf(0) }
    val api = cause as? ApiError
    val shown: kotlinx.serialization.json.JsonElement? = result ?: api?.details
    val text = remember(shown) { shown?.let { prettyJson(it) } ?: "" }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (result != null) StatusChip(if (result.boolOrNull("ok") == false) "200 · ok:false" else "200 OK", ok = result.boolOrNull("ok") != false)
                else StatusChip(api?.chip?.ifBlank { null } ?: L.t("失败", "Failed"), ok = false)
                StatusChip(formatDuration(latencyMs))
                if (text.isNotEmpty()) StatusChip(formatBytes(text.toByteArray().size.toLong()))
                Spacer(Modifier.weight(1f))
                if (text.isNotEmpty()) IconButton(onClick = { copyText(ctx, L.t("DSH 回包", "DSH response"), text); toast(ctx, L.t("已复制 JSON", "JSON copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy")) }
            }
            Text(label, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error != null) ErrorCard(error, cause, Modifier.padding(0.dp))
            if (shown != null) {
                TabRow(view) {
                    Tab(view == 0, { view = 0 }, text = { Text(L.t("树形", "Tree")) })
                    Tab(view == 1, { view = 1 }, text = { Text(L.t("原文（高亮）", "Raw (highlighted)")) })
                }
                if (view == 0) Column(Modifier.fillMaxWidth()) { JsonTree(shown, null, startExpanded = true) }
                else JsonCodeView(shown)
            }
        }
    }
}
