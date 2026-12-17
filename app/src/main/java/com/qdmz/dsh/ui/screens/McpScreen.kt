package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.serialization.json.JsonObject

/**
 * MCP 服务器：宿主 @deepseek-ai/dsh-mcp-manager 的配置在设置命名空间 `mcp-manager` 的 `servers`（字典，键是服务器 ID）。
 * 读写都走 /host-settings 与 /host-settings/mutate（按路径 set / unset，带 revision），这一项是 live 配置，改完即生效、无需重启。
 * 条目字段（宿主 schema）：transport = stdio | streamable-http；command / args / env / cwd；url / headers；enabled；startupTimeoutMs；toolLoading。
 * 契约没有暴露 MCP 连接状态或「测试连接」接口，所以只能显示配置层面的状态。
 */
private const val MCP_NS = "mcp-manager"

@Composable
fun McpScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.hostSettings() }
    var edit by remember { mutableStateOf<Pair<String?, JsonObject?>?>(null) }
    var deleteFor by remember { mutableStateOf<String?>(null) }
    val ns = loader.state.data?.objs("namespaces")?.firstOrNull { it.str("ns") == MCP_NS }
    fun mutate(ops: List<JsonObject>, ok: String) {
        scope.act(ctx, ok, { loader.reload(true) }) { api.hostSettingsMutate(MCP_NS, ops, ns?.longOrNull("revision")) }
    }
    ScreenScaffold(L.t("MCP 服务器", "MCP servers"), subtitle = L.t("宿主 mcp-manager · 改动即时生效", "Host mcp-manager · changes apply immediately"), navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } },
        fab = { if (ns != null) ExtendedFloatingActionButton(onClick = { edit = null to null }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("添加服务器", "Add server")) }) }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { d ->
            val servers = ns?.o("value")?.o("servers")?.entries?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } } ?: emptyList()
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                if (ns == null) item { InfoBanner(L.t("这台宿主的设置里没有 mcp-manager（MCP 管理器没有加载）。", "This host's settings have no mcp-manager (the MCP manager isn't loaded)."), "warn") }
                else item { InfoBanner(L.t("MCP 服务器给 AI 提供额外工具。stdio 型在电脑上启动一个进程；HTTP 型连接一个 Streamable HTTP 地址。手机上无法测试连接，保存后在新会话里看工具是否出现。", "MCP servers give the AI extra tools. stdio servers start a process on the computer; HTTP servers connect to a Streamable HTTP URL. Connections can't be tested from the phone; after saving, check in a new session whether the tools appear."), "info") }
                if (ns != null && servers.isEmpty()) item { EmptyBox(L.t("还没有配置 MCP 服务器", "No MCP servers configured yet")) }
                items(servers, key = { "mcp:" + it.first }) { (id, sv) ->
                    val http = sv.str("transport") == "streamable-http"
                    val enabled = sv.boolOrNull("enabled") != false
                    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), onClick = { edit = id to sv }) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconBadge(if (http) Icons.Default.Cloud else Icons.Default.Terminal, if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, 40)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(id, style = MaterialTheme.typography.titleSmall)
                                    Text(if (http) "HTTP · " + sv.str("url") else "stdio · " + (listOf(sv.str("command")) + sv.strs("args")).joinToString(" "),
                                        style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(enabled, { on -> mutate(listOf(DshApi.opSet(listOf("servers", id, "enabled"), on)), if (on) L.t("已启用", "Enabled") else L.t("已停用", "Disabled")) })
                            }
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusChip(if (enabled) L.t("已启用", "Enabled") else L.t("已停用", "Disabled"), ok = if (enabled) true else null)
                                if (sv.o("env")?.isNotEmpty() == true) Tag(L.t("环境变量 ${sv.o("env")!!.size}", "Env ${sv.o("env")!!.size}"))
                                if (sv.o("headers")?.isNotEmpty() == true) Tag(L.t("请求头 ${sv.o("headers")!!.size}", "Headers ${sv.o("headers")!!.size}"))
                                if (sv.str("toolLoading") == "on-demand") Tag(L.t("按需加载工具", "Load tools on demand"))
                            }
                        }
                    }
                }
            }
        }
    }
    edit?.let { (id, sv) -> McpEditDialog(id, sv, onDismiss = { edit = null }) { newId, entry ->
        val ops = mutableListOf<JsonObject>()
        if (id != null && id != newId) ops += DshApi.opUnset(listOf("servers", id))
        ops += DshApi.opSet(listOf("servers", newId), entry)
        mutate(ops, L.t("已保存", "Saved"))
    } }
    deleteFor?.let { id -> ConfirmDialog(L.t("删除 MCP 服务器", "Delete MCP server"), L.t("删除 $id？", "Delete $id?"), L.t("删除", "Delete"), true, { deleteFor = null }) { mutate(listOf(DshApi.opUnset(listOf("servers", id))), L.t("已删除", "Deleted")) } }
}

private fun parseKv(text: String): Map<String, String> = text.lines().mapNotNull { l ->
    val t = l.trim(); val i = t.indexOf('=').takeIf { it > 0 } ?: t.indexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
    t.substring(0, i).trim() to t.substring(i + 1).trim()
}.filter { it.first.isNotEmpty() }.toMap()

private fun kvText(o: JsonObject?): String = o?.entries?.joinToString("\n") { (k, v) -> "$k=" + ((v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: v.toString()) } ?: ""

@Composable
private fun McpEditDialog(id: String?, sv: JsonObject?, onDismiss: () -> Unit, onSave: (String, Map<String, Any?>) -> Unit) {
    var sid by remember { mutableStateOf(id ?: "") }
    var http by remember { mutableStateOf(sv?.str("transport") == "streamable-http") }
    var command by remember { mutableStateOf(sv?.str("command") ?: "") }
    var args by remember { mutableStateOf(sv?.strs("args")?.joinToString("\n") ?: "") }
    var env by remember { mutableStateOf(kvText(sv?.o("env"))) }
    var cwd by remember { mutableStateOf(sv?.str("cwd") ?: "") }
    var url by remember { mutableStateOf(sv?.str("url") ?: "") }
    var headers by remember { mutableStateOf(kvText(sv?.o("headers"))) }
    var enabled by remember { mutableStateOf(sv?.boolOrNull("enabled") != false) }
    var onDemand by remember { mutableStateOf(sv?.str("toolLoading") == "on-demand") }
    val idOk = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$").matches(sid)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (id == null) L.t("添加 MCP 服务器", "Add MCP server") else L.t("编辑 $id", "Edit $id")) },
        text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(sid, { sid = it.trim() }, label = { Text(L.t("服务器 ID（字母数字 . _ -）", "Server ID (letters, digits, . _ -)")) }, singleLine = true, isError = sid.isNotEmpty() && !idOk, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(vertical = 6.dp)) {
                FilterChip(!http, { http = false }, label = { Text(L.t("stdio（本机进程）", "stdio (local process)")) }); Spacer(Modifier.width(6.dp))
                FilterChip(http, { http = true }, label = { Text("Streamable HTTP") })
            }
            if (!http) {
                OutlinedTextField(command, { command = it }, label = { Text(L.t("命令（如 npx / uvx / node）", "Command (e.g. npx / uvx / node)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(args, { args = it }, label = { Text(L.t("参数（每行一个）", "Arguments (one per line)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(env, { env = it }, label = { Text(L.t("环境变量（每行 KEY=VALUE）", "Environment (one KEY=VALUE per line)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(cwd, { cwd = it }, label = { Text(L.t("工作目录（可空）", "Working directory (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedTextField(url, { url = it.trim() }, label = { Text(L.t("地址（https://…/mcp）", "URL (https://…/mcp)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(headers, { headers = it }, label = { Text(L.t("请求头（每行 Name: value）", "Headers (one Name: value per line)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text(L.t("启用", "Enabled"), Modifier.weight(1f)); Switch(enabled, { enabled = it }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text(L.t("按需加载工具（省上下文）", "Load tools on demand (saves context)"), Modifier.weight(1f)); Switch(onDemand, { onDemand = it }) }
            Text(L.t("密钥类值（Token / API Key）会以明文写进电脑上的设置文件。", "Secret values (tokens / API keys) are written in plain text to the settings file on the computer."), style = MaterialTheme.typography.labelSmall, color = com.qdmz.dsh.ui.theme.DshColors.warn)
        } },
        confirmButton = { TextButton(enabled = idOk && (if (http) url.startsWith("http") else command.isNotBlank()), onClick = {
            val entry = linkedMapOf<String, Any?>("transport" to if (http) "streamable-http" else "stdio", "enabled" to enabled, "toolLoading" to if (onDemand) "on-demand" else "eager")
            if (http) { entry["url"] = url; entry["headers"] = parseKv(headers) }
            else { entry["command"] = command.trim(); entry["args"] = args.lines().map { it.trim() }.filter { it.isNotEmpty() }; entry["env"] = parseKv(env); if (cwd.isNotBlank()) entry["cwd"] = cwd.trim() }
            onDismiss(); onSave(sid, entry)
        }) { Text(L.t("保存", "Save")) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) }
            }
        })
}
