package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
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
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    ScreenScaffold("接口控制台", "协议 v2 加密直连宿主端点", navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(method == "GET", { method = "GET" }, label = { Text("GET") }); Spacer(Modifier.width(6.dp))
                FilterChip(method == "POST", { method = "POST" }, label = { Text("POST") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { pick = true }) { Icon(Icons.Default.List, null); Text("端点清单") }
            }
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("端点（/api/mobile/v1 之后的部分）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(query, { query = it }, label = { Text("查询参数，每行 key=value（path/query/refs 会自动加密放入 X-Dsh-Params）") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            if (method == "POST") OutlinedTextField(body, { body = it }, label = { Text("JSON 请求体") }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            Button(onClick = {
                busy = true; error = null; result = null
                scope.launch {
                    try {
                        val pairs = query.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0].trim() to it[1].trim() } }
                        val priv = pairs.filter { it.first in setOf("path", "query", "refs") }
                        val pub = pairs.filter { it.first !in setOf("path", "query", "refs") }
                        val b = if (method == "POST") (parseJsonOrNull(body).obj() ?: throw IllegalArgumentException("请求体不是 JSON 对象")) else null
                        result = api.client.request(method, API_PREFIX + "/" + endpoint.trim().trimStart('/'), pub,
                            priv.takeIf { it.isNotEmpty() }?.let { p -> jsonOf(*p.map { it.first to it.second }.toTypedArray()) }, b)
                    } catch (e: Exception) { error = e.userText() }
                    busy = false
                }
            }, enabled = !busy) { Text(if (busy) "请求中…" else "发送") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            result?.let { JsonTree(it, startExpanded = true) }
        }
    }
    if (pick) ChoiceDialog("契约端点", CONTRACT_ENDPOINTS.map { it to it }, null, { pick = false }) { e ->
        val (m, rest) = e.split(' ', limit = 2)
        method = m
        endpoint = rest.substringBefore('?')
        query = rest.substringAfter('?', "").let { if (it.isEmpty()) "" else it.replace("&", "\n") }
    }
}
