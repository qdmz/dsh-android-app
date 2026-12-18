@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** 成员权限三档（顺序即 pill 下拉顺序；第一项高亮）。 */
@Composable
fun permOptions() = listOf(
    Triple("auto", L.t("自动编辑", "Auto edit"), Icons.Default.DoneAll),
    Triple("ask", L.t("每次询问", "Ask each time"), Icons.Default.Shield),
    Triple("readonly", L.t("只读", "Read-only"), Icons.Default.Visibility),
)

fun permLabel(p: String) = when (p) { "auto" -> L.t("自动编辑", "Auto edit"); "readonly" -> L.t("只读", "Read-only"); else -> L.t("每次询问", "Ask each time") }

/** 「版本 x · 本机 · 命令可用」。 */
fun agentSubtitle(a: JsonObject): String {
    val parts = mutableListOf<String>()
    if (a.str("version").isNotBlank()) parts += (if (a.str("type") == "openai") L.t("模型 ", "Model ") else L.t("版本 ", "Version ")) + a.str("version")
    parts += if (a.str("location") == "remote") L.t("HTTP 服务", "HTTP service") else if (a.str("kind") == "custom") L.t("自定义", "Custom") else L.t("本机", "Local")
    parts += when {
        a.str("type") == "openai" -> if (a.bool("available")) L.t("已配置", "Configured") else L.t("未配置", "Not configured")
        a.bool("available") -> L.t("命令可用", "Command available")
        a.str("error") == "not-scanned" -> L.t("未扫描", "Not scanned")
        else -> L.t("未找到命令 ", "Command not found ") + a.str("command")
    }
    return parts.joinToString(" · ")
}

/**
 * 扩展包已连上但没有 agents 模块（旧版本 / 没装 --agents / root 安装时 agents 服务没起）：显示升级命令，不报错。
 * 返回 true 表示已画了提示。
 */
@Composable
fun AgentsUpgradeGate(h: CompanionHandle, onRetry: () -> Unit): Boolean {
    val st = h.status ?: return false
    if (st.hasAgents) return false
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val down = st.agentsInstalled && !st.agentsUp
        InfoBanner(when {
            down -> L.t("Agent 服务（127.0.0.1:8934，用户 ${st.agentsUser.ifBlank { "?" }}）没有运行。在服务器上运行下面的命令重启扩展包：", "The agents service (127.0.0.1:8934) isn't running. Restart the companion on the server:")
            st.agentsTooOld -> L.t("服务器上的扩展包是 ${st.version}，Agent 管理与协作群需要 ${DshCompanion.AGENTS_MIN_VERSION}+。重新运行安装命令即可升级（已装模块、凭据库与配对都会保留）：",
                "The companion on the server is ${st.version}; agents & groups need ${DshCompanion.AGENTS_MIN_VERSION}+. Re-run the installer to upgrade (installed modules, vault and pairing are kept):")
            else -> L.t("扩展包还没装 Agent / 协作群模块。在服务器上运行（会保留已装模块）：", "The companion doesn't have the agents / groups module yet. Run on the server (keeps installed modules):")
        }, if (down) "warn" else "info")
        if (down) CompanionCmdBox(ctx, "sudo dsh-companion restart && dsh-companion status")
        else {
            CompanionCmdBox(ctx, DshCompanion.agentsCommand())
            Text(L.t("jsDelivr 不通时：", "If jsDelivr is unreachable:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            CompanionCmdBox(ctx, DshCompanion.agentsCommand(github = true))
            Text(L.t("非 root 安装：", "Non-root install:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            CompanionCmdBox(ctx, DshCompanion.agentsCommand(sudo = false))
            FooterNote(L.t("root 安装时 agent 以 --agent-user 指定的用户运行（默认 sudo 前的用户），需要能在它的 PATH 里找到 claude / codex / gemini / qwen / opencode / pi / dsh 并已登录。",
                "With a root install the agents run as --agent-user (default: the user before sudo); claude / codex / gemini / qwen / opencode / pi / dsh must be on that user's PATH and logged in."))
        }
        Box(Modifier.fillMaxWidth().padding(16.dp)) { PrimaryButton(L.t("已处理，重新检测", "Done — check again"), onRetry) }
    }
    return true
}

@Composable
fun rememberCompanionRetry(h: CompanionHandle): () -> Unit {
    val scope = rememberCoroutineScope()
    return { val api = AppState.api; val host = AppState.host.value; if (api != null && host != null) scope.launch { h.close(); h.connect(api, host.instanceId) } }
}

@Composable
fun AgentsScreen() {
    val h = rememberCompanion()
    val retry = rememberCompanionRetry(h)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JsonObject>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var adding by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    val ready = h.phase == CompPhase.Ready && h.status?.hasAgents == true

    fun load(scan: Boolean = false) {
        val c = h.client ?: return
        scope.launch {
            if (scan) scanning = true
            try { items = withContext(Dispatchers.IO) { (if (scan) c.scanAgents() else c.agents()).objs("items") }; error = null }
            catch (e: Exception) { error = e.message ?: e.javaClass.simpleName }
            scanning = false
        }
    }
    LaunchedEffect(ready, h.version) { if (ready) load() }

    ScreenScaffold(
        title = L.t("Agent 管理", "Agents"),
        subtitle = h.status?.takeIf { ready }?.let { L.t("扩展包 ${it.version} · 以 ${it.agentsUser.ifBlank { "?" }} 运行", "Companion ${it.version} · runs as ${it.agentsUser.ifBlank { "?" }}") },
        navigationIcon = { if (Nav.canPop) IconButton(onClick = { Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back")) } else DrawerButton() },
        actions = {
            if (ready) {
                IconButton(onClick = { Nav.push(Route.Groups) }) { Icon(Icons.Default.Groups, L.t("协作群", "Groups")) }
                IconButton(onClick = { load() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (CompanionGate(h, L.t("Agent 管理", "Agents"), listOf("agents"), onRetry = retry)) return@Box
            if (AgentsUpgradeGate(h, retry)) return@Box
            val list = items
            when {
                list == null && error != null -> ErrorBox(error!!) { load() }
                list == null -> SkeletonList()
                else -> AgentsContent(list, scanning, error, onScan = { load(true) }, onOpen = { openId = it.str("id") }, onAdd = { adding = true }, onNewGroup = { newGroup = true },
                    onToggle = { a, on -> scope.act(ctx, onDone = { load() }) { withContext(Dispatchers.IO) { h.client!!.saveAgent(mapOf("id" to a.str("id"), "enabled" to on)) } } })
            }
        }
    }
    val open = items?.firstOrNull { it.str("id") == openId }
    if (open != null) AgentDetailSheet(open, h.client!!, onDismiss = { openId = null }, onChanged = { load() }, onEdit = { openId = null; editing = open })
    if (adding || editing != null) AgentEditSheet(editing, onDismiss = { adding = false; editing = null }) { body ->
        withContext(Dispatchers.IO) { h.client!!.saveAgent(body) }
        adding = false; editing = null; load()
    }
    if (newGroup) NewGroupSheet(onDismiss = { newGroup = false })
}

/** 无状态列表（截图测试也用）。 */
@Composable
fun AgentsContent(items: List<JsonObject>, scanning: Boolean, error: String?, onScan: () -> Unit, onOpen: (JsonObject) -> Unit, onToggle: (JsonObject, Boolean) -> Unit,
                  onAdd: () -> Unit, onNewGroup: () -> Unit) {
    val builtins = items.filter { it.str("kind") == "builtin" }
    val custom = items.filter { it.str("kind") != "builtin" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        if (error != null) InfoBanner(error, "error")
        Spacer(Modifier.height(8.dp))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L.t("Agent 列表", "Agent list"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onScan, enabled = !scanning) {
                    if (scanning) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(6.dp)) }
                    Text(L.t("扫描 Agent", "Scan agents"))
                }
            }
            builtins.forEachIndexed { i, a -> if (i > 0) RowDivider(start = 68.dp); AgentRow(a, onOpen, onToggle) }
            val n = builtins.count { it.bool("available") }
            Text(L.t("扫描到 $n / ${builtins.size} 个内置 Agent 可用。DSH 用 dsh headless 运行。", "$n of ${builtins.size} built-in agents available. DSH runs via dsh headless."),
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionHeader(L.t("自定义 Agent", "Custom agents"))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
            custom.forEachIndexed { i, a -> if (i > 0) RowDivider(start = 68.dp); AgentRow(a, onOpen, onToggle) }
            if (custom.isNotEmpty()) RowDivider(start = 18.dp)
            GroupRow(L.t("添加自定义 Agent", "Add a custom agent"), L.t("任意命令行（命令模板）或 OpenAI 兼容 HTTP 服务", "Any CLI (command template) or an OpenAI-compatible HTTP service"),
                leading = { Icon(Icons.Default.AddCircleOutline, null, tint = MaterialTheme.colorScheme.primary) }, onClick = onAdd)
        }
        SectionHeader(L.t("协作群", "Groups"))
        Box(Modifier.padding(horizontal = 16.dp)) { PrimaryButton(L.t("拉一个群", "Start a group"), onNewGroup, icon = Icons.Default.GroupAdd) }
        FooterNote(L.t("让几个 Agent 一起做：分工做（拆成几件各做一份）或各想各的（都答一遍再合成结论）。", "Get several agents on one goal: split the work, or let each answer and merge a conclusion."))
    }
}

@Composable
private fun AgentRow(a: JsonObject, onOpen: (JsonObject) -> Unit, onToggle: (JsonObject, Boolean) -> Unit) {
    GroupRow(a.str("name"), agentSubtitle(a), leading = { AgentIcon(a.str("id"), a.str("type")) }, onClick = { onOpen(a) }) {
        Switch(checked = a.bool("enabled"), enabled = a.bool("available"), onCheckedChange = { onToggle(a, it) })
    }
}

@Composable
private fun AgentDetailSheet(a: JsonObject, client: DshCompanion.Client, onDismiss: () -> Unit, onChanged: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    var confirmDel by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AgentIcon(a.str("id"), a.str("type"), 48); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.str("name"), style = MaterialTheme.typography.titleLarge)
                    Text(agentSubtitle(a), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingsGroup(L.t("设置", "Settings")) {
                GroupRow(L.t("启用", "Enabled"), if (a.bool("available")) null else L.t("命令不可用时不能启用", "Can't enable while the command is missing")) {
                    Switch(a.bool("enabled"), enabled = a.bool("available"), onCheckedChange = { on -> scope.act(ctx, onDone = onChanged) { withContext(Dispatchers.IO) { client.saveAgent(mapOf("id" to a.str("id"), "enabled" to on)) } } })
                }
                if (a.strs("permissions").size > 1) {
                    RowDivider(start = 18.dp)
                    GroupRow(L.t("默认权限", "Default permission"), L.t("拉群时的初始值，可按成员再改", "Initial value when starting a group")) {
                        PillDropdown(a.str("defaultPermission"), permOptions(), { p -> scope.act(ctx, onDone = onChanged) { withContext(Dispatchers.IO) { client.saveAgent(mapOf("id" to a.str("id"), "defaultPermission" to p)) } } })
                    }
                }
                if (a.str("path").isNotBlank() || a.str("template").isNotBlank() || a.str("baseUrl").isNotBlank()) {
                    RowDivider(start = 18.dp)
                    GroupRow(L.t("命令 / 地址", "Command / URL"), a.str("template").ifBlank { a.str("baseUrl").ifBlank { a.str("path") } })
                }
            }
            SectionHeader(L.t("测试", "Test"))
            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedButton(onClick = {
                    testing = true; result = null
                    scope.launch { result = try { withContext(Dispatchers.IO) { client.testAgent(a.str("id")) } } catch (e: Exception) { jsonOf("ok" to false, "error" to (e.message ?: "")) }; testing = false }
                }, enabled = !testing && a.bool("available"), shape = RoundedCornerShape(50)) {
                    if (testing) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) } else { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)) }
                    Text(if (testing) L.t("正在跑一句 hello…（只读）", "Running a hello (read-only)…") else L.t("跑一句 hello", "Run a hello"))
                }
                result?.let { r ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(if (r.bool("ok")) L.t("通过", "OK") else L.t("失败", "Failed"), r.bool("ok"))
                        Spacer(Modifier.width(8.dp)); Text(L.t("耗时 ", "Took ") + "%.1f s".format(r.long("ms") / 1000.0), style = MaterialTheme.typography.bodySmall)
                    }
                    val text = r.str("output").ifBlank { r.str("error") }
                    if (text.isNotBlank()) Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        SelectionContainer { Text(text, Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (a.str("kind") == "custom") Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                FilledTonalButton(onClick = onEdit) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(4.dp)); Text(L.t("编辑", "Edit")) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { confirmDel = true }) { Text(L.t("删除", "Delete"), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirmDel) ConfirmDialog(L.t("删除 Agent", "Delete agent"), L.t("删除「${a.str("name")}」及其保存的密钥？", "Delete \"${a.str("name")}\" and its saved secrets?"), L.t("删除", "Delete"), true, { confirmDel = false }) {
        scope.act(ctx, L.t("已删除", "Deleted"), { onDismiss(); onChanged() }) { withContext(Dispatchers.IO) { client.deleteAgent(a.str("id")) } }
    }
}

private class EnvRow(key: String, value: String, secret: Boolean, val had: Boolean) { var key by mutableStateOf(key); var value by mutableStateOf(value); var secret by mutableStateOf(secret) }

/** 添加 / 编辑自定义 Agent。initial=null 为新建。 */
@Composable
fun AgentEditSheet(initial: JsonObject?, onDismiss: () -> Unit, onSave: suspend (Map<String, Any?>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf(initial?.str("type")?.ifBlank { null } ?: "cli") }
    var name by remember { mutableStateOf(initial?.str("name") ?: "") }
    var template by remember { mutableStateOf(initial?.str("template") ?: "") }
    var cwd by remember { mutableStateOf(initial?.str("cwd") ?: "") }
    var timeout by remember { mutableStateOf(initial?.long("timeoutSec")?.takeIf { it > 0 }?.toString() ?: "") }
    var autoArgs by remember { mutableStateOf(initial?.o("permissionArgs")?.str("auto") ?: "") }
    var roArgs by remember { mutableStateOf(initial?.o("permissionArgs")?.str("readonly") ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.str("baseUrl") ?: "") }
    var model by remember { mutableStateOf(initial?.str("model") ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var sys by remember { mutableStateOf(initial?.str("systemPrompt") ?: "") }
    val env = remember { mutableStateListOf<EnvRow>().apply { initial?.objs("env")?.forEach { add(EnvRow(it.str("key"), it.str("value"), it.bool("secret"), it.bool("hasValue"))) } } }
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (initial == null) L.t("添加自定义 Agent", "Add a custom agent") else L.t("编辑 ${initial.str("name")}", "Edit ${initial.str("name")}"), style = MaterialTheme.typography.titleLarge)
            if (initial == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillChip(L.t("命令行 CLI", "Command line"), type == "cli", { type = "cli" })
                PillChip(L.t("OpenAI 兼容", "OpenAI-compatible"), type == "openai", { type = "openai" })
            }
            OutlinedTextField(name, { name = it }, label = { Text(L.t("名称", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (type == "cli") {
                OutlinedTextField(template, { template = it }, label = { Text(L.t("命令模板", "Command template")) }, placeholder = { Text("mycli -p {prompt}") }, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(L.t("{prompt} 替换为提示词（作为一个参数）；模板里没有 {prompt} 时提示词走 stdin。{cwd} = 工作目录。不经 shell。", "{prompt} becomes one argument; without it the prompt goes to stdin. {cwd} = working dir. No shell.")) })
                OutlinedTextField(cwd, { cwd = it }, label = { Text(L.t("默认工作目录（可空）", "Default working dir (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(autoArgs, { autoArgs = it }, label = { Text(L.t("可写时追加的参数（自动编辑）", "Extra args when allowed to write")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(roArgs, { roArgs = it }, label = { Text(L.t("只读时追加的参数", "Extra args when read-only")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(timeout, { timeout = it.filter { c -> c.isDigit() } }, label = { Text(L.t("超时（秒，默认 1800）", "Timeout (s, default 1800)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(L.t("环境变量（勾选「敏感」的值存服务器加密库，不再回显）", "Environment (values marked secret are stored in the server vault and never shown again)"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                env.forEachIndexed { i, e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(e.key, { e.key = it.trim() }, Modifier.weight(0.4f), singleLine = true, placeholder = { Text("KEY") })
                        Spacer(Modifier.width(6.dp))
                        OutlinedTextField(e.value, { e.value = it }, Modifier.weight(0.6f), singleLine = true,
                            placeholder = { Text(if (e.secret && e.had) L.t("已保存，留空不变", "Saved; blank = keep") else "value") },
                            visualTransformation = if (e.secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
                        IconButton(onClick = { e.secret = !e.secret }) { Icon(if (e.secret) Icons.Default.Lock else Icons.Default.LockOpen, L.t("敏感", "Secret"), tint = if (e.secret) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) }
                        IconButton(onClick = { env.removeAt(i) }) { Icon(Icons.Default.Close, L.t("删除", "Remove")) }
                    }
                }
                TextButton(onClick = { env.add(EnvRow("", "", true, false)) }) { Icon(Icons.Default.Add, null); Text(L.t("添加环境变量", "Add variable")) }
            } else {
                OutlinedTextField(baseUrl, { baseUrl = it.trim() }, label = { Text("Base URL") }, placeholder = { Text("https://api.deepseek.com/v1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it.trim() }, label = { Text(L.t("模型", "Model")) }, placeholder = { Text("deepseek-chat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(apiKey, { apiKey = it.trim() }, label = { Text("API Key") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                    placeholder = { if (initial?.bool("hasApiKey") == true) Text(L.t("已保存，留空不变", "Saved; blank = keep")) },
                    supportingText = { Text(L.t("存在服务器扩展包的加密库里，不会再传回手机。", "Kept in the companion's encrypted vault; never sent back to the phone.")) })
                OutlinedTextField(sys, { sys = it }, label = { Text(L.t("系统提示词（可空）", "System prompt (optional)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text(L.t("HTTP 型 Agent 只回答文字，不改文件，成员权限固定为只读。", "HTTP agents only answer in text and never touch files, so their permission is always read-only."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            PrimaryButton(L.t("保存", "Save"), enabled = name.isNotBlank() && (if (type == "cli") template.isNotBlank() else baseUrl.isNotBlank() && model.isNotBlank()), busy = busy, onClick = {
                val body = linkedMapOf<String, Any?>("name" to name.trim())
                if (initial != null) body["id"] = initial.str("id") else body["type"] = type
                if (type == "cli") {
                    body["template"] = template.trim(); body["cwd"] = cwd.trim(); timeout.toLongOrNull()?.let { body["timeoutSec"] = it }
                    body["permissionArgs"] = mapOf("auto" to autoArgs.trim(), "readonly" to roArgs.trim())
                    body["env"] = env.filter { it.key.isNotBlank() }.map { e -> if (e.secret) mapOf("key" to e.key, "secret" to true, "value" to e.value.ifEmpty { null }) else mapOf("key" to e.key, "secret" to false, "value" to e.value) }
                } else {
                    body["baseUrl"] = baseUrl; body["model"] = model; body["systemPrompt"] = sys
                    if (apiKey.isNotBlank()) body["apiKey"] = apiKey
                }
                busy = true
                scope.launch { try { onSave(body); toast(ctx, L.t("已保存", "Saved")) } catch (e: Exception) { toast(ctx, e.message ?: e.javaClass.simpleName) }; busy = false }
            })
        }
    }
}
