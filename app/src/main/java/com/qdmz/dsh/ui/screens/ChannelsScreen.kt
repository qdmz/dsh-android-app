package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

private val PROTOCOLS = listOf(
    "openai-completions" to "OpenAI Chat Completions 兼容",
    "openai-responses" to "OpenAI Responses",
    "anthropic-messages" to "Anthropic Messages",
    "google-generative-ai" to "Google Gemini",
)

/** 与宿主 channels.js credentialRefOf 同口径：自建渠道的 Key 引用名。 */
fun credentialRefOf(id: String) = "OFM_" + id.uppercase().replace(Regex("[^A-Z0-9]+"), "_") + "_KEY"

@Composable
fun ChannelsScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    val loader = rememberLoader { api.channels().objs("channels").distinctBy { it.str("source") + "/" + it.str("id") } }
    var edit by remember { mutableStateOf<JsonObject?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    var metaFor by remember { mutableStateOf<Pair<String, JsonObject>?>(null) }
    ScreenScaffold("模型与渠道", navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, "刷新") } },
        fab = { if (tab == 0) ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("自建渠道") }) }) { pad ->
        Column(Modifier.padding(pad)) {
            TabRow(tab) { listOf("渠道", "默认模型与提供方", "DeepSeek 账号").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) } }
            when (tab) {
                0 -> LoadView(loader) { list ->
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        item {
                            Text("自建渠道（llm-pi-ai 路由）可在手机上增删改、获取模型清单、调整模型能力；插件 / 宿主内置的渠道只读，官方内置渠道可一键导入为自建渠道。",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(list, key = { "ch:" + it.str("source") + "/" + it.str("id") }) { ch ->
                            val custom = ch.str("source") == "custom"
                            var open by remember { mutableStateOf(false) }
                            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { open = !open }) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(ch.str("name").ifBlank { ch.str("id") }, style = MaterialTheme.typography.titleSmall)
                                            Text(ch.str("id") + (ch.strOrNull("protocol")?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall)
                                        }
                                        Tag(if (custom) "自建" else "外部")
                                        if (ch.bool("active")) { Spacer(Modifier.width(4.dp)); Tag("可用", DshColors.addBg) }
                                    }
                                    if (ch.str("baseUrl").isNotBlank()) Text(ch.str("baseUrl"), style = MaterialTheme.typography.bodySmall)
                                    Text("${ch.objs("models").size} 个模型", style = MaterialTheme.typography.labelSmall)
                                    if (open) {
                                        ch.objs("models").forEach { m ->
                                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text("• " + m.str("name").ifBlank { m.str("id") }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                                if (custom) TextButton(onClick = { metaFor = ch.str("id") to m }) { Text("能力") }
                                            }
                                        }
                                        if (custom) Text("API Key 引用：${credentialRefOf(ch.str("id"))}（Key 本身由电脑端凭据/环境变量提供，契约不经手机传输 Key）",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (custom) {
                                                OutlinedButton(onClick = { edit = ch }) { Text("编辑") }
                                                OutlinedButton(onClick = { deleteFor = ch }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                                            } else if (ch.bool("importable")) OutlinedButton(onClick = {
                                                edit = jsonOf("name" to ch.str("name") + "（自建）", "protocol" to ch.str("protocol"), "baseUrl" to ch.str("baseUrl"), "models" to ch.objs("models"))
                                            }) { Text("导入为自建渠道") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> DefaultModelsTab()
                2 -> DeepSeekAccountTab()
            }
        }
    }
    if (creating) ChannelEditDialog(null, onDismiss = { creating = false }) { loader.reload() }
    edit?.let { ch -> ChannelEditDialog(ch, onDismiss = { edit = null }) { loader.reload() } }
    deleteFor?.let { ch -> ConfirmDialog("删除渠道", "删除自建渠道「${ch.str("name")}」？只删 providers.${ch.str("id")} 这一条。", "删除", true, { deleteFor = null }) {
        scope.act(ctx, "已删除", { loader.reload() }) { api.channelDelete(ch.str("id")) }
    } }
    metaFor?.let { (provider, m) -> ModelCapsDialog(provider, m, onDismiss = { metaFor = null }) }
}

/** 新建 / 编辑自建渠道：协议 + 地址 → 宿主代问模型清单 → 勾选保存。 */
@Composable
private fun ChannelEditDialog(ch: JsonObject?, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = ch?.strOrNull("id")
    var name by remember { mutableStateOf(ch?.str("name") ?: "") }
    var protocol by remember { mutableStateOf(ch?.str("protocol")?.ifBlank { null } ?: "openai-completions") }
    var baseUrl by remember { mutableStateOf(ch?.str("baseUrl") ?: "") }
    val models = remember { mutableStateListOf<JsonObject>().apply { ch?.objs("models")?.let { addAll(it) } } }
    val selected = remember { mutableStateListOf<String>().apply { ch?.objs("models")?.forEach { add(it.str("id")) } } }
    var discovering by remember { mutableStateOf(false) }
    var protoMenu by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (id == null) "新建自建渠道" else "编辑渠道") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Box {
                    OutlinedButton(onClick = { protoMenu = true }, Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text("协议：" + (PROTOCOLS.firstOrNull { it.first == protocol }?.second ?: protocol)) }
                    DropdownMenu(protoMenu, { protoMenu = false }) { PROTOCOLS.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { protocol = k; protoMenu = false }) } }
                }
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("https://api.example.com/v1") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        discovering = true
                        scope.launch {
                            try {
                                val r = api.channelDiscover(id, protocol, baseUrl.trim())
                                r.strOrNull("baseUrl")?.let { baseUrl = it }
                                val found = r.objs("models")
                                found.forEach { m -> if (models.none { it.str("id") == m.str("id") }) models += m }
                                toast(ctx, "获取到 ${found.size} 个模型")
                            } catch (e: Exception) { toast(ctx, e.userText()) }
                            discovering = false
                        }
                    }, enabled = baseUrl.isNotBlank() && !discovering) { Text(if (discovering) "获取中…" else "获取模型清单") }
                    TextButton(onClick = { manual = true }) { Text("手动添加") }
                }
                Text("新建渠道的 Key 由宿主按路由名从电脑端凭据读取（引用名形如 OFM_<ID>_KEY），获取模型清单时宿主代为请求。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                models.forEach { m ->
                    val mid = m.str("id")
                    Row(Modifier.fillMaxWidth().clickable { if (mid in selected) selected.remove(mid) else selected.add(mid) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mid in selected, null)
                        Column { Text(m.str("name").ifBlank { mid }, style = MaterialTheme.typography.bodySmall)
                            Text(listOfNotNull(m.longOrNull("contextWindow")?.let { "上下文 $it" }, if (m.bool("vision")) "读图" else null).joinToString(" · "), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                saving = true
                scope.launch {
                    try {
                        api.channelSave(id, name.trim(), protocol, baseUrl.trim(), models.filter { it.str("id") in selected }.map {
                            jsonOf("id" to it.str("id"), "name" to it.strOrNull("name"), "contextWindow" to it.longOrNull("contextWindow"),
                                "maxTokens" to it.longOrNull("maxTokens"), "vision" to it.boolOrNull("vision"))
                        })
                        toast(ctx, "已保存"); onDismiss(); onSaved()
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                    saving = false
                }
            }, enabled = !saving && name.isNotBlank() && baseUrl.isNotBlank() && selected.isNotEmpty()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
    if (manual) InputDialog("添加模型 ID", onDismiss = { manual = false }) { mid ->
        val t = mid.trim()
        if (t.isNotEmpty() && models.none { it.str("id") == t }) { models += jsonOf("id" to t, "name" to t); selected += t }
    }
}

/** 模型能力（上下文 / 最大输出 / 读图 / 推理档位）写回自建渠道（/model-meta/apply），可从公开参数库搜索填充。 */
@Composable
private fun ModelCapsDialog(provider: String, model: JsonObject, onDismiss: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ctxWin by remember { mutableStateOf("") }
    var maxTok by remember { mutableStateOf("") }
    var vision by remember { mutableStateOf<Boolean?>(null) }
    var reasoning by remember { mutableStateOf("") }
    var q by remember { mutableStateOf(model.str("id")) }
    var hits by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("模型能力：" + model.str("name").ifBlank { model.str("id") }) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(q, { q = it }, Modifier.weight(1f), singleLine = true, label = { Text("从公开参数库搜索") })
                    IconButton(onClick = { scope.act(ctx) { hits = api.modelMeta(q).objs("items").take(8) } }) { Icon(Icons.Default.Search, null) }
                }
                hits.forEach { h ->
                    Text("${h.str("id").ifBlank { h.str("model") }} · ${h.longOrNull("contextWindow") ?: "?"} / ${h.longOrNull("maxTokens") ?: "?"}" + if (h.bool("vision")) " · 读图" else "",
                        Modifier.fillMaxWidth().clickable {
                            h.longOrNull("contextWindow")?.let { ctxWin = it.toString() }; h.longOrNull("maxTokens")?.let { maxTok = it.toString() }
                            h.boolOrNull("vision")?.let { vision = it }; reasoning = h.strs("reasoning").joinToString(",")
                        }.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(ctxWin, { ctxWin = it.filter(Char::isDigit) }, label = { Text("上下文窗口（tokens）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(maxTok, { maxTok = it.filter(Char::isDigit) }, label = { Text("最大输出（tokens）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("读图能力", Modifier.weight(1f))
                    FilterChip(vision == true, { vision = true }, label = { Text("支持") }); Spacer(Modifier.width(4.dp))
                    FilterChip(vision == false, { vision = false }, label = { Text("不支持") })
                }
                OutlinedTextField(reasoning, { reasoning = it }, label = { Text("推理档位（逗号分隔，如 low,medium,high；留空不改）") }, modifier = Modifier.fillMaxWidth())
                Text("只提交填写了的字段，未填的沿用电脑上的原值。", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.act(ctx, "已写回", onDismiss) {
                    api.modelMetaApply(jsonOf("provider" to provider, "model" to model.str("id"), "contextWindow" to ctxWin.toLongOrNull(),
                        "maxTokens" to maxTok.toLongOrNull(), "vision" to vision,
                        "reasoning" to reasoning.split(',').map { it.trim() }.filter { it.isNotEmpty() }.takeIf { reasoning.isNotBlank() }))
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/** 默认模型（host-settings 的 agent-default-model 等命名空间）与提供方清单。 */
@Composable
private fun DefaultModelsTab() {
    val api = AppState.api ?: return
    val providers = rememberLoader { api.llmProviders() }
    val settings = rememberLoader { api.hostSettings() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionHeader("模型相关设置")
        Text("默认模型、子代理模型、各提供方参数都在宿主设置里，可直接编辑：", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        val nss = settings.state.data?.objs("namespaces")?.filter { ns ->
            val n = ns.str("ns"); n.contains("model") || n.startsWith("llm") || n.contains("subagent")
        } ?: emptyList()
        nss.forEach { ns -> HostNamespaceCard(ns) { settings.reload(true) } }
        settings.state.error?.let { ErrorCard(it, settings.state.cause) { settings.reload() } }
        TextButton(onClick = { Nav.push(Route.HostSettings) }, Modifier.padding(horizontal = 8.dp)) { Text("打开全部宿主设置 →") }
        SectionHeader("提供方（llm.providers）")
        val pd = providers.state.data
        when {
            pd != null -> {
                val list = pd.objs("providers")
                if (list.isEmpty()) EmptyBox("宿主没有报告任何提供方")
                list.forEach { p ->
                    ListItem(leadingContent = { PluginAvatar(p.str("displayName").ifBlank { p.str("provider") }, 36) },
                        headlineContent = { Text(p.str("displayName").ifBlank { p.str("provider") }) },
                        supportingContent = { Text(p.str("provider"), style = MaterialTheme.typography.labelSmall) },
                        trailingContent = { StatusChip(if (p.bool("active")) "可用" else "未启用", ok = if (p.bool("active")) true else null) })
                }
            }
            providers.state.error != null -> ErrorCard(providers.state.error!!, providers.state.cause) { providers.reload() }
            else -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

@Composable
private fun DeepSeekAccountTab() {
    val api = AppState.api ?: return
    val loader = rememberLoader { api.deepseekAccount() }
    LoadView(loader) { d ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
            Text("只读投影：账户资料、钱包余额与官方用量 / 充值链接（契约不开放登录操作或凭据）。", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
            JsonTree(d, startExpanded = true)
        }
    }
}
