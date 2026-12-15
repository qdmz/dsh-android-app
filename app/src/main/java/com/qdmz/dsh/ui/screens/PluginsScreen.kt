package com.qdmz.dsh.ui.screens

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Composable
fun PluginsScreen() {
    var tab by remember { mutableIntStateOf(0) }
    ScreenScaffold("插件管理", navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad)) {
            TabRow(tab) { listOf("已安装", "插件市场", "移动端插件").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) } }
            when (tab) { 0 -> InstalledPlugins(); 1 -> PluginMarket(); 2 -> MobilePluginSelf() }
        }
    }
}

/** 一次后台插件任务（安装 / 更新 / 卸载）的进度轮询。 */
@Composable
fun PluginTaskDialog(requestId: String, title: String, onDone: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<JsonObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(requestId) {
        while (true) {
            try {
                val p = api.pluginProgress(requestId)
                progress = p
                if (p.str("state") != "running") break
            } catch (e: Exception) { err = e.userText() }
            delay(1500)
        }
    }
    val p = progress
    val done = p != null && p.str("state") != "running"
    val result = p.o("result")
    AlertDialog(onDismissRequest = {}, title = { Text(title) },
        text = {
            Column {
                if (!done) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("阶段：" + (p.str("phase").ifBlank { "进行中" }), style = MaterialTheme.typography.bodySmall) }
                else if (p.str("state") == "unknown") Text("宿主已不记得这次任务（可能已重启），请刷新查看结果")
                else if (result.bool("ok")) {
                    val op = result.o("operation")
                    Text("完成" + (op.strOrNull("version")?.let { " · v$it" } ?: ""), color = DshColors.add)
                    when (op.str("application")) {
                        "restart-required" -> Text("需要重启 DSH 才生效" + (op.strOrNull("restartReason")?.let { "：$it" } ?: ""), color = DshColors.warn)
                        "applied" -> Text("已即时生效")
                        "" -> {}
                        else -> Text(op.str("application"))
                    }
                } else Text("失败：" + (result.o("error").str("message").ifBlank { result.o("error").str("code") }.ifBlank { result.o("operation").o("error").str("message") }), color = DshColors.del)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
            }
        },
        confirmButton = { if (done) TextButton(onClick = onDone) { Text("好") } },
        dismissButton = {
            if (!done) TextButton(onClick = { scope.act(ctx, "已请求取消") { api.pluginCancel(requestId) } }) { Text("取消任务") }
        })
}

/** 「已安装」页的数据：插件管理器的包清单（可能拿不到）+ 运行中的模块清单（/plugins，作为回落）。 */
private class InstalledData(val bundles: List<JsonObject>?, val marketError: Throwable?, val runtime: List<JsonObject>, val runtimeError: Throwable?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstalledPlugins() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 两条并发拿：/plugin/market 依赖宿主的插件管理器（pluginManager），某些宿主上它不可用（HTTP 503
    // plugin-market-unavailable）；那时像鸿蒙版一样回落到只读的 /plugins 运行模块清单，而不是整页报错。
    val loader = rememberLoader {
        coroutineScope {
            val m = async { try { api.pluginBundles().objs("bundles") to null } catch (e: Exception) { null to e } }
            val r = async { try { api.plugins().objs("items") to null } catch (e: Exception) { emptyList<JsonObject>() to e } }
            val (bundles, mErr) = m.await()
            val (rt, rErr) = r.await()
            if (bundles == null && rErr != null) throw mErr ?: rErr
            InstalledData(bundles?.distinctBy { it.str("name") }, mErr, rt.distinctBy { it.str("entryId") }, rErr)
        }
    }
    var task by remember { mutableStateOf<Pair<String, String>?>(null) }
    var readme by remember { mutableStateOf<String?>(null) }
    var updateFor by remember { mutableStateOf<JsonObject?>(null) }
    var removeFor by remember { mutableStateOf<JsonObject?>(null) }
    LoadView(loader) { data ->
        val bundles = data.bundles ?: emptyList()
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (data.bundles != null) {
                        StatPill("${bundles.count { it.bool("installed") }}", "已安装")
                        Spacer(Modifier.width(8.dp))
                        StatPill("${bundles.count { it.bool("installed") && it.bool("enabled") }}", "已启用")
                        Spacer(Modifier.width(8.dp))
                    }
                    StatPill("${data.runtime.size}", "运行模块")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { loader.reload() }) { Text("刷新") }
                }
            }
            data.marketError?.let { e ->
                item {
                    ErrorCard(e.userText() + "\n\n下面先列出宿主正在运行的插件模块（只读）；安装 / 卸载 / 启停需要插件管理器可用。", e) { loader.reload() }
                }
            }
            items(bundles, key = { "b:" + it.str("name") }) { b ->
                val name = b.str("name")
                var expanded by remember { mutableStateOf(false) }
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { expanded = !expanded }) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PluginAvatar(localizedText(b["title"]).ifBlank { name })
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(localizedText(b["title"]).ifBlank { name }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(name + (b.strOrNull("version")?.let { " · v$it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (b.bool("installed")) Switch(b.bool("enabled"), { on ->
                                scope.act(ctx, if (on) "已启用" else "已停用", { loader.reload(true) }) {
                                    val r = api.pluginEnabled(name, on)
                                    if (r.o("operation").str("application") == "restart-required") toast(ctx, "需要重启 DSH 才生效")
                                }
                            }, enabled = !b.bool("protectedSelf"))
                            else FilledTonalButton(onClick = {
                                scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginInstall(b.str("source").ifBlank { name }, id, null); task = id to "安装 $name" }
                            }) { Text("安装") }
                        }
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (b.bool("installed")) StatusChip(if (b.bool("enabled")) "运行中" else "已停用", ok = if (b.bool("enabled")) true else null)
                            if (b.bool("official")) Tag("官方")
                            if (b.bool("optional")) Tag("可选")
                            if (b.bool("protectedSelf")) Tag("本 App 依赖")
                            b.strOrNull("availability")?.let { Tag(it) }
                            b.o("error")?.let { Tag("错误：" + it.str("code"), MaterialTheme.colorScheme.errorContainer) }
                        }
                        val desc = localizedText(b["description"])
                        if (desc.isNotBlank()) Text(desc, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = if (expanded) 20 else 2, overflow = TextOverflow.Ellipsis)
                        if (expanded) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { scope.act(ctx) {
                                val d = api.pluginDetail(name)
                                readme = if (d.str("status") == "none") "这个插件没有说明文档" else d.str("markdown").ifBlank { "（宿主没有返回说明文档）" }
                            } }) { Text("说明") }
                            if (b.bool("installed")) OutlinedButton(onClick = { updateFor = b }) { Text("更新/版本") }
                            if (b.bool("installed")) OutlinedButton(onClick = { Nav.push(Route.HostSettings) }) { Text("设置") }
                            if (b.bool("removable")) OutlinedButton(onClick = { removeFor = b }) { Text("卸载", color = MaterialTheme.colorScheme.error) }
                        }
                        b.strOrNull("source")?.let { if (expanded) Text("来源：$it", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            val rt = data.runtime
            if (rt.isNotEmpty()) {
                item { SectionHeader("运行中的插件模块（${rt.size}）") }
                items(rt, key = { "rt:" + it.str("entryId") }) { p ->
                    ListItem(headlineContent = { Text(p.str("moduleName").ifBlank { p.str("entryId") }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(p.str("entryId") + (p.strOrNull("fiberPhase")?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        trailingContent = { StatusChip(if (p.bool("enabled")) "启用" else "停用", ok = if (p.bool("enabled")) true else null) })
                }
            } else data.runtimeError?.let { e -> item { ErrorCard("运行模块清单读取失败：" + e.userText(), e) } }
        }
    }
    task?.let { (id, t) -> PluginTaskDialog(id, t) { task = null; loader.reload() } }
    readme?.let { md -> AlertDialog(onDismissRequest = { readme = null }, confirmButton = { TextButton(onClick = { readme = null }) { Text("关闭") } },
        title = { Text("插件说明") }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { MarkdownText(md) } }) }
    removeFor?.let { b -> ConfirmDialog("卸载插件", "卸载 ${b.str("name")}？", "卸载", true, { removeFor = null }) {
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginRemove(b.str("name"), id); task = id to "卸载 ${b.str("name")}" }
    } }
    updateFor?.let { b -> PluginVersionsDialog(b.str("name"), onDismiss = { updateFor = null }) { version, registry ->
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginUpdate(b.str("name"), version, id, registry); task = id to "更新 ${b.str("name")} → $version" }
    } }
}

@Composable
private fun PluginVersionsDialog(name: String, onDismiss: () -> Unit, onPick: (version: String, registry: String?) -> Unit) {
    val api = AppState.api ?: return
    var registry by remember { mutableStateOf<String?>(null) }
    val regs = rememberLoader { try { api.pluginRegistries() } catch (_: Exception) { null } }
    val loader = rememberLoader(registry) { api.pluginVersions(name, registry) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("$name 的版本") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                RegistryChooser(regs.state.data, registry) { registry = it }
                val d = loader.state.data
                when {
                    d == null -> Text(loader.state.error ?: "加载中…", color = if (loader.state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    d.str("status") != "listed" -> Text("宿主拒绝列出版本：" + d.str("reason").ifBlank { d.toString() })
                    else -> {
                        Text("已安装：" + d.str("installed").ifBlank { "—" }, style = MaterialTheme.typography.labelMedium)
                        d.objs("versions").forEach { v ->
                            val inc = v.o("incompatible")
                            Row(Modifier.fillMaxWidth().clickable(enabled = inc == null) { onDismiss(); onPick(v.str("version"), registry) }.padding(vertical = 8.dp)) {
                                Text("v" + v.str("version"), Modifier.weight(1f))
                                if (v.str("version") == d.str("installed")) Tag("当前")
                                if (inc != null) Tag("不兼容", MaterialTheme.colorScheme.errorContainer)
                            }
                        }
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
private fun RegistryChooser(regs: JsonObject?, current: String?, onPick: (String?) -> Unit) {
    if (regs == null) return
    val all = listOfNotNull(regs.strOrNull("registry")) + regs.strs("fallbackRegistries")
    if (all.size <= 1) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("npm 源：" + (current ?: "默认（${regs.str("resolved").ifBlank { all.first() }}）"), maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("默认") }, onClick = { open = false; onPick(null) })
            all.distinct().forEach { r -> DropdownMenuItem(text = { Text(r) }, onClick = { open = false; onPick(r) }) }
        }
    }
}

@Composable
private fun PluginMarket() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var categories by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var total by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Pair<String, Throwable>?>(null) }
    var installFor by remember { mutableStateOf<String?>(null) }
    var task by remember { mutableStateOf<Pair<String, String>?>(null) }
    var manual by remember { mutableStateOf(false) }
    fun keyOf(o: JsonObject) = o.str("installSpec").ifBlank { o.str("npm") }.ifBlank { o.str("name") }
    fun load(reset: Boolean) {
        loading = true
        scope.launch {
            try {
                val p = api.pluginCatalog(submitted, if (reset) 0 else items.size, 30)
                val got = p.objs("items")
                // 翻页期间清单可能重排：按安装名去重，避免 LazyColumn 重复 key 直接崩溃
                items = (if (reset) got else items + got).distinctBy { keyOf(it) }
                hasMore = p.bool("hasMore"); total = p.int("total", items.size)
                if (reset) categories = p.objs("categories").associate { it.str("id") to localizedText(it["title"]).ifBlank { it.str("id") } }
                error = null
            } catch (e: Exception) { error = e.userText() to e }
            loading = false
        }
    }
    LaunchedEffect(submitted) { load(true) }
    Column {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("搜索社区插件") }, leadingIcon = { Icon(Icons.Default.Search, null) })
            IconButton(onClick = { submitted = q }) { Icon(Icons.Default.ArrowForward, "搜索") }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (total > 0) Text("共 ${formatNumber(total)} 个插件" + if (submitted.isNotBlank()) "（“$submitted”）" else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { manual = true }) { Text("按包名 / git 地址安装…") }
        }
        if (loading && items.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { (msg, e) -> ErrorCard(msg, e) { load(items.isEmpty()) } }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(items, key = { "c:" + keyOf(it) }) { it2 ->
                CatalogCard(it2, categories[it2.str("category")]) { installFor = keyOf(it2) }
            }
            if (hasMore) item { TextButton(onClick = { if (!loading) load(false) }, Modifier.fillMaxWidth()) { Text(if (loading) "加载中…" else "加载更多") } }
        }
    }
    if (manual) InputDialog("安装插件", label = "npm 包名 / git 地址（spec）", onDismiss = { manual = false }) { s -> if (s.isNotBlank()) installFor = s.trim() }
    installFor?.let { spec -> InstallConfirmDialog(spec, onDismiss = { installFor = null }) { registry ->
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginInstall(spec, id, registry); task = id to "安装 $spec" }
    } }
    task?.let { (id, t) -> PluginTaskDialog(id, t) { task = null } }
}

@Composable
private fun CatalogCard(it2: JsonObject, categoryTitle: String?, onInstall: () -> Unit) {
    val title = localizedText(it2["title"]).ifBlank { it2.str("name") }
    val repo = it2.str("repo").removePrefix("https://").removePrefix("http://").removePrefix("github.com/")
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = it2.str("icon")
                if (icon.startsWith("https://")) coil.compose.AsyncImage(icon, null, Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)))
                else PluginAvatar(title)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(it2.str("owner").ifBlank { null }, it2.strOrNull("version")?.let { "v$it" }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                FilledTonalButton(onClick = onInstall, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("安装") }
            }
            val desc = localizedText(it2["description"])
            if (desc.isNotBlank()) Text(desc, Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconStat(Icons.Default.Star, formatCompact(it2.long("stars")))
                it2.longOrNull("downloads")?.let { IconStat(Icons.Default.Download, formatCompact(it)) }
                categoryTitle?.let { Tag(it) } ?: it2.strOrNull("category")?.let { Tag(it) }
            }
            val caps = it2.strs("capabilities")
            if (caps.isNotEmpty()) Text("权限：" + caps.joinToString(" · ") { capLabel(it) }, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall,
                color = if ("shell" in caps || "credentials" in caps) DshColors.warn else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (repo.isNotBlank()) Text(repo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun capLabel(c: String) = when (c) {
    "shell" -> "执行命令"; "fs-write" -> "写文件"; "fs-read" -> "读文件"; "network" -> "联网"; "credentials" -> "凭据"
    "env" -> "环境变量"; "llm" -> "调用模型"; "dynamic-code" -> "动态代码"; "subagent" -> "子代理"; "host-runtime" -> "宿主运行时"
    else -> c
}

/** 安装前先 inspect 看包是什么，再选 npm 源确认。 */
@Composable
private fun InstallConfirmDialog(spec: String, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    val api = AppState.api ?: return
    val inspect = rememberLoader(spec) { api.pluginInspect(spec) }
    val regs = rememberLoader { try { api.pluginRegistries() } catch (_: Exception) { null } }
    var registry by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("安装插件") },
        text = {
            Column {
                Text(spec, style = MaterialTheme.typography.bodySmall)
                val d = inspect.state.data
                when {
                    d == null -> Text(inspect.state.error ?: "检查中…")
                    !d.bool("accepted") -> Text("宿主拒绝：" + d.str("reason").ifBlank { d.str("problem") }, color = MaterialTheme.colorScheme.error)
                    else -> {
                        Text("${d.str("name")} ${d.strOrNull("version")?.let { "v$it" } ?: ""}", style = MaterialTheme.typography.titleSmall)
                        d.strOrNull("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                RegistryChooser(regs.state.data, registry) { registry = it }
                Text("插件会在电脑上运行代码，请只安装可信来源的插件。", style = MaterialTheme.typography.labelSmall, color = DshColors.warn)
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm(registry) }, enabled = inspect.state.data?.bool("accepted") != false) { Text("安装") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/** dsh-mobile-plugin 自身：版本、检查更新、应用更新、自动更新、推迟。 */
@Composable
private fun MobilePluginSelf() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val self = rememberLoader { api.pluginSelf() }
    val status = rememberLoader { api.pluginUpdateStatus() }
    var checkResult by remember { mutableStateOf<JsonObject?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionHeader("插件信息") { TextButton(onClick = { self.reload(); status.reload() }) { Text("刷新") } }
        self.state.data?.o("plugin")?.let { p ->
            KeyValue("版本", p.str("version").ifBlank { p.str("runningVersion") })
            p.boolOrNull("autoUpdate")?.let { on ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("自动更新（约每 2 分钟检查一次）", Modifier.weight(1f))
                    Switch(on, { v -> scope.act(ctx, onDone = { self.reload(true) }) { api.pluginSelfAuto(v) } })
                }
            } ?: Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("自动更新", Modifier.weight(1f))
                TextButton(onClick = { scope.act(ctx, "已开启", { self.reload(true) }) { api.pluginSelfAuto(true) } }) { Text("开启") }
                TextButton(onClick = { scope.act(ctx, "已关闭", { self.reload(true) }) { api.pluginSelfAuto(false) } }) { Text("关闭") }
            }
            JsonTree(p, "详情", startExpanded = false)
        } ?: self.state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        SectionHeader("更新")
        status.state.data?.o("status")?.let { JsonTree(it, "更新状态", startExpanded = true) } ?: status.state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.act(ctx) { checkResult = api.pluginUpdateCheck(); status.reload(true) } }) { Text("检查更新") }
            Button(onClick = { scope.act(ctx, "已开始更新，DSH 将就地换代", { status.reload(true) }) { api.pluginUpdateApply() } }) { Text("立即更新") }
            TextButton(onClick = { scope.act(ctx, "已推迟 24 小时") { api.pluginUpdateDefer(24 * 60) } }) { Text("推迟") }
        }
        checkResult?.let { JsonTree(it.o("update") ?: it, "检查结果", startExpanded = true) }
    }
}
