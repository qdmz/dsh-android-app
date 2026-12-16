package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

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
import androidx.compose.ui.draw.clip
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
    ScreenScaffold(L.t("模型与渠道", "Models & channels"), navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } },
        fab = { if (tab == 0) ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("自建渠道") }) }) { pad ->
        Column(Modifier.padding(pad)) {
            DshTabs(listOf("渠道", "默认模型与提供方", "DeepSeek 账号"), tab) { tab = it }
            when (tab) {
                0 -> if (loader.state.data == null && loader.state.error != null) ChannelsFallback(loader.state.error!!, loader.state.cause) { loader.reload() }
                else LoadView(loader) { list ->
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
                                                OutlinedButton(onClick = { edit = ch }) { Text(L.t("编辑", "Edit")) }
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
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var discoverNote by remember { mutableStateOf<String?>(null) }
    var keyGuide by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (id == null) "新建自建渠道" else "编辑渠道") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Box {
                    OutlinedButton(onClick = { protoMenu = true }, Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text("协议：" + (PROTOCOLS.firstOrNull { it.first == protocol }?.second ?: protocol)) }
                    DropdownMenu(protoMenu, { protoMenu = false }) { PROTOCOLS.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { protocol = k; protoMenu = false }) } }
                }
                OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("https://api.example.com/v1") })
                OutlinedTextField(apiKey, { apiKey = it.trim() }, label = { Text("API Key（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showKey) "隐藏" else "显示") } })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        discovering = true
                        scope.launch {
                            try {
                                val (found, used, via) = try {
                                    val r = api.channelDiscover(id, protocol, baseUrl.trim())
                                    Triple(r.objs("models"), r.strOrNull("baseUrl"), "宿主代取")
                                } catch (e: ApiError) {
                                    // 宿主手里没有这条渠道的 Key（新建时必然如此）：有 Key 就由手机直接问一次清单
                                    if (e.code != "discover-failed" || apiKey.isBlank()) throw e
                                    val (list, u) = phoneDiscover(protocol, baseUrl.trim(), apiKey)
                                    Triple(list, u, "手机直连（宿主没有这条渠道的 Key）")
                                }
                                used?.let { baseUrl = it }
                                found.forEach { m -> if (models.none { it.str("id") == m.str("id") }) { models += m; selected += m.str("id") } }
                                discoverNote = "获取到 ${found.size} 个模型 · $via"
                            } catch (e: Exception) { discoverNote = null; toast(ctx, friendlyMessage(e.userText(), e) + if (apiKey.isBlank() && e is ApiError && e.code == "discover-failed") "：填上 API Key 再试，或手动添加模型" else "") }
                            discovering = false
                        }
                    }, enabled = baseUrl.isNotBlank() && !discovering) { Text(if (discovering) "获取中…" else "获取模型清单") }
                    TextButton(onClick = { manual = true }) { Text("手动添加") }
                }
                discoverNote?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = DshColors.add) }
                Text("说明：手机协议不把 Key 传给电脑（宿主按 OFM_<渠道ID>_KEY 在电脑上读取）。这里填的 Key 只用于手机直接获取模型清单；保存后会告诉你怎样把 Key 配到电脑上，聊天才能用这条渠道。不填 Key 也可以手动添加模型后保存。",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        val r = api.channelSave(id, name.trim(), protocol, baseUrl.trim(), models.filter { it.str("id") in selected }.map {
                            jsonOf("id" to it.str("id"), "name" to it.strOrNull("name"), "contextWindow" to it.longOrNull("contextWindow"),
                                "maxTokens" to it.longOrNull("maxTokens"), "vision" to it.boolOrNull("vision"))
                        })
                        toast(ctx, "已保存"); onSaved()
                        val cid = r.o("channel").str("id").ifBlank { id ?: "" }
                        if (cid.isNotBlank()) keyGuide = cid else onDismiss()
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                    saving = false
                }
            }, enabled = !saving && name.isNotBlank() && baseUrl.isNotBlank() && selected.isNotEmpty()) { Text(L.t("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
    keyGuide?.let { cid -> KeyGuideDialog(cid, apiKey) { keyGuide = null; onDismiss() } }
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
            }) { Text(L.t("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

/** 默认模型（host-settings 的 agent-default-model 等命名空间）与提供方清单。 */
@Composable
private fun DefaultModelsTab() {
    val api = AppState.api ?: return
    val providers = rememberLoader { api.llmProviders() }
    val settings = rememberLoader { api.hostSettings() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        DefaultModelCard()
        SectionHeader(L.t("高级：模型相关设置", "Advanced: model settings"))
        Text(L.t("子代理模型、各提供方参数等都在宿主设置里，可直接编辑（默认模型建议用上面的选择器，会读回校验）：", "Subagent models and provider options live in host settings (prefer the picker above for the default model; it verifies by read-back):"), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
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
    val ctx = LocalContext.current
    val loader = rememberLoader { api.deepseekAccount(com.qdmz.dsh.BuildConfig.VERSION_NAME) }
    LoadView(loader) { d ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            val signedIn = d.str("status") == "credential-stored"
            val prof = d.o("profile")
            Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val avatar = prof.strOrNull("avatarUrl")
                    if (avatar != null && avatar.startsWith("https://")) coil.compose.AsyncImage(avatar, null, Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape))
                    else IconBadge(Icons.Default.AccountCircle, MaterialTheme.colorScheme.primary, 52)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (signedIn) (prof.strOrNull("name") ?: "DeepSeek 账号") else "未登录 DeepSeek 账号", style = MaterialTheme.typography.titleMedium)
                        Text(if (signedIn) (prof.strOrNull("contact") ?: "已在电脑上登录") else "在电脑上的 DSH 里登录后，这里会显示资料与余额", style = MaterialTheme.typography.bodySmall)
                    }
                    StatusChip(if (signedIn) "已登录" else "未登录", ok = if (signedIn) true else null)
                }
            }
            val bal = d.o("balance")
            if (bal.str("status") == "ready") {
                SectionHeader("余额")
                val all = bal.objs("wallets").map { it to "充值余额" } + bal.objs("bonusWallets").map { it to "赠送余额" }
                if (all.isEmpty()) EmptyBox("没有可显示的钱包")
                Row(Modifier.padding(horizontal = 8.dp)) {
                    all.forEach { (w, kind) -> StatCard(kind, (if (w.str("currency") == "CNY") "¥" else "$") + w.str("balance"), Modifier.weight(1f).padding(4.dp), icon = Icons.Default.AccountBalanceWallet) }
                }
            } else if (signedIn) InfoBanner("余额暂时读不到（宿主返回 ${bal.str("status").ifBlank { "unavailable" }}）", "warn")
            SectionHeader("链接")
            d.o("links").strOrNull("usageUrl")?.let { u -> NavRow(Icons.Default.Insights, "官方用量明细", u) { openUrl(ctx, u) } }
            d.o("links").strOrNull("topUpUrl")?.let { u -> NavRow(Icons.Default.Payments, "充值", u) { openUrl(ctx, u) } }
            Text("只读：契约不开放登录操作或凭据，登录 / 退出请在电脑上进行。", Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun openUrl(ctx: android.content.Context, url: String) {
    try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast(ctx, "没有可打开链接的应用") }
}

/**
 * 宿主拿不到渠道清单（多半是设置服务没挂载）时：先给修复说明，再用 /llm/models 把宿主已注册的提供方与模型只读列出来。
 */
@Composable
private fun ChannelsFallback(err: String, cause: Throwable?, onRetry: () -> Unit) {
    val api = AppState.api ?: return
    val models = rememberLoader { api.llmModels() }
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        item { ErrorCard(err, cause, onRetry = onRetry) }
        item { InfoBanner("下面是宿主当前已注册的提供方与模型（只读）。增删改自建渠道需要设置服务。", "info") }
        val groups = models.state.data?.objs("groups") ?: emptyList()
        if (models.state.loading && groups.isEmpty()) item { SkeletonList(3) }
        models.state.error?.let { e -> item { ErrorCard(e, models.state.cause) { models.reload() } } }
        items(groups, key = { "g:" + it.str("provider") }) { g ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PluginAvatar(g.str("displayName").ifBlank { g.str("provider") }, 36)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.str("displayName").ifBlank { g.str("provider") }, style = MaterialTheme.typography.titleSmall)
                            Text(g.str("provider") + " · ${g.objs("models").size} 个模型", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Tag("只读")
                    }
                    g.objs("models").take(20).forEach { m -> Text("• " + m.str("name").ifBlank { m.str("id") }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
        }
    }
}

/** 保存后告诉用户怎样把 Key 配到电脑上（契约不经手机传 Key）。 */
@Composable
private fun KeyGuideDialog(channelId: String, key: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val ref = credentialRefOf(channelId)
    val line = "$ref=" + key.ifBlank { "<你的 API Key>" }
    AlertDialog(onDismissRequest = onDone, icon = { Icon(Icons.Default.Key, null) }, title = { Text("还差一步：把 Key 配到电脑上") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("渠道已保存（ID：$channelId）。电脑上的 DSH 会按环境变量名 $ref 读取这条渠道的 Key：", style = MaterialTheme.typography.bodySmall)
                FixStepsView(HostHint("", "", listOf(
                    FixStep("在运行 DSH 的电脑上，把下面这一行追加到 DSH 数据目录的 .env 文件（默认 ~/.dsh/.env；自定义了 DSH_HOME 就放在那个目录下）：", line),
                    FixStep("重启 DSH（.env 只在启动时读取）。"),
                    FixStep("回到这里编辑渠道，点「获取模型清单」，这次由宿主代取，说明 Key 已生效。"),
                )))
                if (key.isNotBlank()) Text("复制的这一行含明文 Key，请只粘贴到你自己的电脑上。", style = MaterialTheme.typography.labelSmall, color = DshColors.warn)
            }
        },
        confirmButton = { TextButton(onClick = { copyText(ctx, "Key 配置", line); toast(ctx, "已复制"); onDone() }) { Text("复制这一行") } },
        dismissButton = { TextButton(onClick = onDone) { Text(L.t("完成", "Done")) } })
}

/**
 * 手机直接问渠道的模型清单（宿主没有 Key 时的回退）：与宿主 pi-ai 的 listingUrl / 鉴权头同口径，
 * 地址不带 /v1 时再试一次 /v1。返回 (模型, 问通的 baseUrl)。
 */
private suspend fun phoneDiscover(protocol: String, base: String, key: String): Pair<List<JsonObject>, String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val trimmed = base.trimEnd('/')
    val candidates = if (protocol == "anthropic-messages" || trimmed.endsWith("/v1") || protocol == "google-generative-ai") listOf(trimmed) else listOf(trimmed, "$trimmed/v1")
    var last: Exception? = null
    for (b in candidates) {
        try {
            val url = when (protocol) {
                "google-generative-ai" -> "$b/models?pageSize=200"
                "anthropic-messages" -> (if (b.endsWith("/v1")) b.dropLast(3) else b) + "/v1/models?limit=200"
                else -> "$b/models"
            }
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/json")
            when (protocol) {
                "anthropic-messages" -> { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01") }
                "google-generative-ai" -> c.setRequestProperty("x-goog-api-key", key)
                else -> c.setRequestProperty("Authorization", "Bearer $key")
            }
            val code = c.responseCode
            if (code == 401 || code == 403) throw java.io.IOException("Key 不对（HTTP $code）")
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            val body = parseJsonOrNull(c.inputStream.use { it.readBytes().decodeToString() }).obj() ?: throw java.io.IOException("回包不是 JSON")
            val rows = (body.objs("data") + body.objs("models"))
            val list = rows.mapNotNull { r ->
                val mid = r.str("id").ifBlank { r.str("name").removePrefix("models/") }
                if (mid.isBlank()) null else jsonOf("id" to mid, "name" to r.str("display_name").ifBlank { r.str("displayName").ifBlank { mid } },
                    "contextWindow" to (r.longOrNull("context_length") ?: r.longOrNull("inputTokenLimit")), "maxTokens" to r.longOrNull("outputTokenLimit"))
            }
            return@withContext list.take(200) to b
        } catch (e: Exception) { last = e }
    }
    throw last ?: java.io.IOException("获取失败")
}
