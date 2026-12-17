@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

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
    ScreenScaffold(L.t("插件管理", "Plugins"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad)) {
            DshTabs(listOf(L.t("已安装", "Installed"), L.t("插件市场", "Plugin market"), L.t("移动端插件", "Mobile plugin")), tab) { tab = it }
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
                if (!done) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(L.t("阶段：", "Stage: ") + (p.str("phase").ifBlank { L.t("进行中", "Open") }), style = MaterialTheme.typography.bodySmall) }
                else if (p.str("state") == "unknown") Text(L.t("宿主已不记得这次任务（可能已重启），请刷新查看结果", "The host no longer remembers this task (it may have restarted); refresh to see the result"))
                else if (result.bool("ok")) {
                    val op = result.o("operation")
                    Text(L.t("完成", "Done") + (op.strOrNull("version")?.let { " · v$it" } ?: ""), color = DshColors.add)
                    when (op.str("application")) {
                        "restart-required" -> Text(L.t("需要重启 DSH 才生效", "Restart DSH to apply") + (op.strOrNull("restartReason")?.let { L.t("：$it", ": $it") } ?: ""), color = DshColors.warn)
                        "applied" -> Text(L.t("已即时生效", "Applied immediately"))
                        "" -> {}
                        else -> Text(op.str("application"))
                    }
                } else Text(L.t("失败：", "Failed: ") + (result.o("error").str("message").ifBlank { result.o("error").str("code") }.ifBlank { result.o("operation").o("error").str("message") }), color = DshColors.del)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
            }
        },
        confirmButton = { if (done) TextButton(onClick = onDone) { Text(L.t("好", "OK")) } },
        dismissButton = {
            if (!done) TextButton(onClick = { scope.act(ctx, L.t("已请求取消", "Cancellation requested")) { api.pluginCancel(requestId) } }) { Text(L.t("取消任务", "Cancel task")) }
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
                        StatPill("${bundles.count { it.bool("installed") }}", L.t("已安装", "Installed"))
                        Spacer(Modifier.width(8.dp))
                        StatPill("${bundles.count { it.bool("installed") && it.bool("enabled") }}", L.t("已启用", "Enabled"))
                        Spacer(Modifier.width(8.dp))
                    }
                    StatPill("${data.runtime.size}", L.t("运行模块", "Running modules"))
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { loader.reload() }) { Text(L.t("刷新", "Refresh")) }
                }
            }
            data.marketError?.let { e ->
                item { ErrorCard(e.userText(), e) { loader.reload() } }
                item { InfoBanner(L.t("插件管理器不可用：安装、卸载、启停、更新按钮已停用。下面是宿主正在运行的模块（只读）。", "Plugin manager unavailable: install, uninstall, toggle and update are disabled. Below are the modules running on the host (read-only)."), "warn") }
            }
            items(bundles, key = { "b:" + it.str("name") }) { b ->
                val name = b.str("name")
                var expanded by remember { mutableStateOf(false) }
                DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), onClick = { expanded = !expanded }) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PluginAvatar(localizedText(b["title"]).ifBlank { name })
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(localizedText(b["title"]).ifBlank { name }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(name + (b.strOrNull("version")?.let { " · v$it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (b.bool("installed")) Switch(b.bool("enabled"), { on ->
                                scope.act(ctx, if (on) L.t("已启用", "Enabled") else L.t("已停用", "Disabled"), { loader.reload(true) }) {
                                    val r = api.pluginEnabled(name, on)
                                    if (r.o("operation").str("application") == "restart-required") toast(ctx, L.t("需要重启 DSH 才生效", "Restart DSH to apply"))
                                }
                            }, enabled = !b.bool("protectedSelf"))
                            else FilledTonalButton(onClick = {
                                scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginInstall(b.str("source").ifBlank { name }, id, null); task = id to L.t("安装 $name", "Install $name") }
                            }) { Text(L.t("安装", "Install")) }
                        }
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (b["update"] != null && b["update"] !is kotlinx.serialization.json.JsonNull && b.bool("installed")) StatusChip(L.t("可更新", "Update available"), ok = true)
                            if (b.bool("installed")) StatusChip(if (b.bool("enabled")) L.t("运行中", "Running") else L.t("已停用", "Disabled"), ok = if (b.bool("enabled")) true else null)
                            if (b.bool("official")) Tag(L.t("官方", "Official"))
                            if (b.bool("optional")) Tag(L.t("可选", "Optional"))
                            if (b.bool("protectedSelf")) Tag(L.t("本 App 依赖", "Required by this app"))
                            b.strOrNull("availability")?.let { Tag(availabilityLabel(it)) }
                            b.o("error")?.let { if (it.str("code") != "management-required") Tag(L.t("错误：", "Error: ") + it.str("code"), MaterialTheme.colorScheme.errorContainer) }
                        }
                        val desc = localizedText(b["description"])
                        if (desc.isNotBlank()) Text(desc, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = if (expanded) 20 else 2, overflow = TextOverflow.Ellipsis)
                        if (expanded) androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { scope.act(ctx) {
                                val d = api.pluginDetail(name)
                                readme = if (d.str("status") == "none") L.t("这个插件没有说明文档", "This plugin has no documentation") else d.str("markdown").ifBlank { L.t("（宿主没有返回说明文档）", "(the host returned no documentation)") }
                            } }) { Text(L.t("说明", "Readme")) }
                            if (b.bool("installed")) OutlinedButton(onClick = { updateFor = b }) { Text(L.t("更新/版本", "Update / versions")) }
                            if (b.bool("installed")) OutlinedButton(onClick = { Nav.push(Route.HostSettings) }) { Text(L.t("设置", "Settings")) }
                            if (b.bool("removable")) OutlinedButton(onClick = { removeFor = b }) { Text(L.t("卸载", "Uninstall"), color = MaterialTheme.colorScheme.error) }
                        }
                        b.strOrNull("source")?.let { if (expanded) Text(L.t("来源：$it", "Source: $it"), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            val rt = data.runtime
            if (rt.isNotEmpty()) {
                item { SectionHeader(L.t("运行中的插件模块（${rt.size}）", "Running plugin modules (${rt.size})")) }
                val key = rt.filter { !it.bool("enabled") && it.str("moduleName") in KEY_MODULES }
                if (key.isNotEmpty()) item {
                    InfoBanner(L.t("关键模块被停用：", "Key modules disabled: ") + key.joinToString(L.t("、", ", ")) { KEY_MODULES[it.str("moduleName")] ?: it.str("moduleName") } +
                        L.t("。这通常说明 DSH 没按 profile 方式启动，宿主设置 / 渠道 / 插件管理都会受影响（修复步骤见上方或「宿主设置」页）。", ". This usually means DSH wasn't started with a profile; host settings / channels / plugin management are affected (see the fix steps above or on the Host settings page)."), "error")
                }
                items(rt, key = { "rt:" + it.str("entryId") }) { p ->
                    val managerDown = data.bundles == null
                    ListItem(leadingContent = { PluginAvatar(p.str("moduleName").substringAfterLast('/').ifBlank { p.str("entryId") }, 34) },
                        headlineContent = { Text(p.str("moduleName").ifBlank { p.str("entryId") }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(listOfNotNull(KEY_MODULES[p.str("moduleName")], p.str("entryId"), phaseLabel(p.strOrNull("fiberPhase"))).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusChip(if (p.bool("enabled")) L.t("启用", "Enabled") else L.t("停用", "Disabled"), ok = if (p.bool("enabled")) true else false.takeIf { p.str("moduleName") in KEY_MODULES })
                                if (managerDown) IconButton(onClick = { toast(ctx, L.t("启停 / 卸载 / 更新需要宿主的插件管理器；它当前没有运行（见上方修复步骤）", "Toggle / uninstall / update need the host's plugin manager, which isn't running (see fix steps above)")) }) {
                                    Icon(Icons.Default.MoreVert, L.t("管理（不可用）", "Manage (unavailable)"), tint = MaterialTheme.colorScheme.outline)
                                }
                            }
                        })
                }
            } else data.runtimeError?.let { e -> item { ErrorCard(L.t("运行模块清单读取失败：", "Failed to read running modules: ") + e.userText(), e) } }
        }
    }
    task?.let { (id, t) -> PluginTaskDialog(id, t) { task = null; loader.reload() } }
    readme?.let { md -> AlertDialog(onDismissRequest = { readme = null }, confirmButton = { TextButton(onClick = { readme = null }) { Text(L.t("关闭", "Close")) } },
        title = { Text(L.t("插件说明", "Plugin readme")) }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { MarkdownText(md) } }) }
    removeFor?.let { b -> ConfirmDialog(L.t("卸载插件", "Uninstall plugin"), L.t("卸载 ${b.str("name")}？", "Uninstall ${b.str("name")}?"), L.t("卸载", "Uninstall"), true, { removeFor = null }) {
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginRemove(b.str("name"), id); task = id to L.t("卸载 ${b.str("name")}", "Uninstall ${b.str("name")}") }
    } }
    updateFor?.let { b -> PluginVersionsDialog(b.str("name"), onDismiss = { updateFor = null }) { version, registry ->
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginUpdate(b.str("name"), version, id, registry); task = id to L.t("更新 ${b.str("name")} → $version", "Update ${b.str("name")} → $version") }
    } }
}

@Composable
private fun PluginVersionsDialog(name: String, onDismiss: () -> Unit, onPick: (version: String, registry: String?) -> Unit) {
    val api = AppState.api ?: return
    var registry by remember { mutableStateOf<String?>(null) }
    val regs = rememberLoader { try { api.pluginRegistries() } catch (_: Exception) { null } }
    val loader = rememberLoader(registry) { api.pluginVersions(name, registry) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("$name 的版本", "Versions of $name")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                RegistryChooser(regs.state.data, registry) { registry = it }
                val d = loader.state.data
                when {
                    d == null -> Text(loader.state.error ?: L.t("加载中…", "Loading…"), color = if (loader.state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    d.str("status") != "listed" -> Text(L.t("宿主拒绝列出版本：", "The host refused to list versions: ") + d.str("reason").ifBlank { d.toString() })
                    else -> {
                        Text(L.t("已安装：", "Installed: ") + d.str("installed").ifBlank { "—" }, style = MaterialTheme.typography.labelMedium)
                        d.objs("versions").forEach { v ->
                            val inc = v.o("incompatible")
                            Row(Modifier.fillMaxWidth().clickable(enabled = inc == null) { onDismiss(); onPick(v.str("version"), registry) }.padding(vertical = 8.dp)) {
                                Text("v" + v.str("version"), Modifier.weight(1f))
                                if (v.str("version") == d.str("installed")) Tag(L.t("当前", "Current"))
                                if (inc != null) Tag(L.t("不兼容", "Incompatible"), MaterialTheme.colorScheme.errorContainer)
                            }
                        }
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

@Composable
private fun RegistryChooser(regs: JsonObject?, current: String?, onPick: (String?) -> Unit) {
    if (regs == null) return
    val all = listOfNotNull(regs.strOrNull("registry")) + regs.strs("fallbackRegistries")
    if (all.size <= 1) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(L.t("npm 源：", "npm registry: ") + (current ?: L.t("默认（${regs.str("resolved").ifBlank { all.first() }}）", "Default (${regs.str("resolved").ifBlank { all.first() }})")), maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(L.t("默认", "Default")) }, onClick = { open = false; onPick(null) })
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
            OutlinedTextField(q, { q = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(L.t("搜索社区插件", "Search community plugins")) }, leadingIcon = { Icon(Icons.Default.Search, null) })
            IconButton(onClick = { submitted = q }) { Icon(Icons.Default.ArrowForward, L.t("搜索", "Search")) }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (total > 0) Text(L.t("共 ${formatNumber(total)} 个插件", "${formatNumber(total)} plugins") + if (submitted.isNotBlank()) L.t("（“$submitted”）", " (\"$submitted\")") else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { manual = true }) { Text(L.t("按包名 / git 地址安装…", "Install by package name / git URL…")) }
        }
        if (loading && items.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { (msg, e) -> ErrorCard(msg, e) { load(items.isEmpty()) } }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(items, key = { "c:" + keyOf(it) }) { it2 ->
                CatalogCard(it2, categories[it2.str("category")]) { installFor = keyOf(it2) }
            }
            if (hasMore) item { TextButton(onClick = { if (!loading) load(false) }, Modifier.fillMaxWidth()) { Text(if (loading) L.t("加载中…", "Loading…") else L.t("加载更多", "Load more")) } }
        }
    }
    if (manual) InputDialog(L.t("安装插件", "Install plugin"), label = L.t("npm 包名 / git 地址（spec）", "npm package name / git URL (spec)"), onDismiss = { manual = false }) { s -> if (s.isNotBlank()) installFor = s.trim() }
    installFor?.let { spec -> InstallConfirmDialog(spec, onDismiss = { installFor = null }) { registry ->
        scope.act(ctx) { val id = DshApi.newRequestId(); api.pluginInstall(spec, id, registry); task = id to L.t("安装 $spec", "Install $spec") }
    } }
    task?.let { (id, t) -> PluginTaskDialog(id, t) { task = null } }
}

@Composable
private fun CatalogCard(it2: JsonObject, categoryTitle: String?, onInstall: () -> Unit) {
    val title = localizedText(it2["title"]).ifBlank { it2.str("name") }
    val repo = it2.str("repo").removePrefix("https://").removePrefix("http://").removePrefix("github.com/")
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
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
                FilledTonalButton(onClick = onInstall, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(L.t("安装", "Install")) }
            }
            val desc = localizedText(it2["description"])
            if (desc.isNotBlank()) Text(desc, Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconStat(Icons.Default.Star, formatCompact(it2.long("stars")))
                it2.longOrNull("downloads")?.let { IconStat(Icons.Default.Download, formatCompact(it)) }
                categoryTitle?.let { Tag(it) } ?: it2.strOrNull("category")?.let { Tag(it) }
            }
            val caps = it2.strs("capabilities")
            if (caps.isNotEmpty()) Text(L.t("权限：", "Permissions: ") + caps.joinToString(" · ") { capLabel(it) }, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall,
                color = if ("shell" in caps || "credentials" in caps) DshColors.warn else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (repo.isNotBlank()) Text(repo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun capLabel(c: String) = when (c) {
    "shell" -> L.t("执行命令", "Run commands"); "fs-write" -> L.t("写文件", "Write files"); "fs-read" -> L.t("读文件", "Read files"); "network" -> L.t("联网", "Network"); "credentials" -> L.t("凭据", "Credential")
    "env" -> L.t("环境变量", "Environment"); "llm" -> L.t("调用模型", "Call models"); "dynamic-code" -> L.t("动态代码", "Dynamic code"); "subagent" -> L.t("子代理", "Subagents"); "host-runtime" -> L.t("宿主运行时", "Host runtime")
    else -> c
}

/** 安装前先 inspect 看包是什么，再选 npm 源确认。 */
@Composable
private fun InstallConfirmDialog(spec: String, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    val api = AppState.api ?: return
    val inspect = rememberLoader(spec) { api.pluginInspect(spec) }
    val regs = rememberLoader { try { api.pluginRegistries() } catch (_: Exception) { null } }
    var registry by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("安装插件", "Install plugin")) },
        text = {
            Column {
                Text(spec, style = MaterialTheme.typography.bodySmall)
                val d = inspect.state.data
                when {
                    d == null -> Text(inspect.state.error ?: L.t("检查中…", "Checking…"))
                    !d.bool("accepted") -> Text(L.t("宿主拒绝：", "Host refused: ") + d.str("reason").ifBlank { d.str("problem") }, color = MaterialTheme.colorScheme.error)
                    else -> {
                        Text("${d.str("name")} ${d.strOrNull("version")?.let { "v$it" } ?: ""}", style = MaterialTheme.typography.titleSmall)
                        d.strOrNull("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                RegistryChooser(regs.state.data, registry) { registry = it }
                Text(L.t("插件会在电脑上运行代码，请只安装可信来源的插件。", "Plugins run code on your computer; only install plugins from trusted sources."), style = MaterialTheme.typography.labelSmall, color = DshColors.warn)
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm(registry) }, enabled = inspect.state.data?.bool("accepted") != false) { Text(L.t("安装", "Install")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

/** 模块名 → 中文说明：这几个被停用时，宿主设置 / 渠道 / 插件管理就不可用。 */
private val KEY_MODULES get() = mapOf(
    "@deepseek-ai/dsh-settings" to L.t("设置服务", "Settings service"),
    "@deepseek-ai/dsh-config-editor" to L.t("配置写入", "Config writer"),
    "@deepseek-ai/dsh-plugin-manager" to L.t("插件管理器", "Plugin manager"),
    "@deepseek-ai/dsh-hmr" to L.t("热重载", "Hot reload"),
)

private fun phaseLabel(p: String?) = when (p) { null, "" -> null; "active" -> L.t("运行中", "Running"); "pending" -> L.t("等待依赖", "Waiting for dependencies"); "failed" -> L.t("加载失败", "Load failed"); "disposed" -> L.t("已卸下", "Unloaded"); else -> p }

private fun availabilityLabel(a: String) = when (a) { "installation" -> L.t("随宿主安装", "Bundled with host"); "profile" -> L.t("profile 插件", "Profile plugin"); "builtin" -> L.t("内置", "Built-in"); else -> a }

private fun applyStateLabel(s: String?) = when (s) {
    null, "" -> null; "applied" -> L.t("已生效", "Applied"); "installed" -> L.t("已安装", "Installed"); "failed" -> L.t("失败", "Failed"); "rolled-back" -> L.t("已回滚", "Rolled back"); "skipped" -> L.t("已跳过", "Skipped"); "pending" -> L.t("等待中", "Waiting"); else -> s
}

/** dsh-mobile-plugin 自身：版本徽章、更新状态（人话）、上次更新、待确认更新、操作按钮。 */
@Composable
private fun MobilePluginSelf() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val self = rememberLoader { api.pluginSelf() }
    val status = rememberLoader { api.pluginUpdateStatus() }
    var checkResult by remember { mutableStateOf<JsonObject?>(null) }
    var checking by remember { mutableStateOf(false) }
    val p = self.state.data?.o("plugin")
    val st = status.state.data?.o("status")
    val supported = (st ?: p)?.bool("supported") == true
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        // 版本卡
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Default.PhoneAndroid, MaterialTheme.colorScheme.primary, 48)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(L.t("移动端插件 dsh-mobile-plugin", "Mobile plugin dsh-mobile-plugin"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    val ver = st?.strOrNull("runningVersion") ?: p?.strOrNull("runningVersion") ?: p?.strOrNull("version")
                    Text(ver?.let { "v$it" } ?: L.t("版本未知", "Version unknown"), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    val inst = st?.strOrNull("installedVersion") ?: p?.strOrNull("installedVersion")
                    if (inst != null && inst != ver) Text(L.t("盘上已装 v$inst（重启 DSH 后生效）", "v$inst installed on disk (applies after restarting DSH)"), style = MaterialTheme.typography.labelMedium, color = com.qdmz.dsh.ui.theme.DshColors.warn)
                }
                IconButton(onClick = { self.reload(); status.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            }
        }
        if (self.state.loading && p == null) SkeletonList(2)
        self.state.error?.let { ErrorCard(it, self.state.cause) { self.reload() } }
        // 更新状态
        if (p != null || st != null) {
            InfoBanner(
                if (supported) L.t("这台宿主支持就地自更新：检查到新版后可直接在手机上更新，DSH 会自动换代。", "This host supports in-place self-update: when a new version is found you can update from the phone and DSH swaps it in automatically.")
                else L.t("当前宿主不支持自更新：插件不是装在 profile 里（例如无头 host.js 直接运行源码），装了新版也没法立即生效。请在电脑上更新插件后重启 DSH。", "This host doesn't support self-update: the plugin isn't installed in a profile (e.g. headless host.js running from source), so a new version can't take effect immediately. Update the plugin on the computer and restart DSH."),
                if (supported) "ok" else "warn")
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(14.dp)) {
                    Text(L.t("更新状态", "Update status"), style = MaterialTheme.typography.titleSmall)
                    LabeledRow(L.t("就地自更新", "In-place self-update"), if (supported) L.t("支持", "Supported") else L.t("不支持", "Not supported"), ok = supported)
                    (st?.strOrNull("source") ?: p?.strOrNull("source"))?.let { LabeledRow(L.t("安装来源", "Install source"), when (it) { "npm" -> L.t("npm 注册表", "npm registry"); "installed" -> L.t("profile 安装", "Profile install"); "market" -> L.t("插件市场", "Plugin market"); else -> it }) }
                    LabeledRow(L.t("上次应用", "Last applied"), (st?.strOrNull("appliedAt") ?: p?.strOrNull("appliedAt"))?.let { humanValue("appliedAt", kotlinx.serialization.json.JsonPrimitive(it)) } ?: L.t("从未在手机上更新过", "Never updated from the phone"))
                    (st?.o("lastApply") ?: p?.o("lastApply"))?.let { la ->
                        val label = listOfNotNull(applyStateLabel(la.strOrNull("state")),
                            la.strOrNull("beforeVersion")?.let { b -> "v$b → v" + (la.strOrNull("installedVersion") ?: "?") },
                            if (la.bool("restartRequired")) L.t("需要重启 DSH", "DSH restart required") else null,
                            if (la.bool("rolledBack")) L.t("已回滚到 v", "Rolled back to v") + la.str("runningAfterRollback") else null).joinToString(" · ")
                        LabeledRow(L.t("上次结果", "Last result"), label.ifBlank { "—" }, ok = if (la.o("failure") != null || la.bool("rolledBack")) false else null)
                        la.o("failure")?.let { f -> LabeledRow(L.t("失败原因", "Failure reason"), f.str("message").ifBlank { f.str("code") }) }
                    }
                    if ((st ?: p)?.bool("shellChanged") == true) LabeledRow(L.t("外壳", "Shell"), L.t("新版本包含外壳改动，下次启动 DSH 才完全生效", "The new version includes shell changes; it fully applies on the next DSH start"))
                    val pending = st?.o("pendingUpdate")
                    LabeledRow(L.t("待确认更新", "Pending update"), pending?.let { pu -> (pu.strOrNull("version")?.let { "v$it" } ?: L.t("有", "Yes")) + (pu.strOrNull("deferredUntil")?.let { L.t(" · 推迟到 ", " · deferred until ") + humanValue("deferredUntil", kotlinx.serialization.json.JsonPrimitive(it)) } ?: "") } ?: L.t("无", "None"))
                }
            }
            // 自动更新
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L.t("自动更新", "Auto update"), style = MaterialTheme.typography.titleSmall)
                        Text(if (supported) L.t("约每 ${((p?.longOrNull("autoIntervalMs") ?: 120000L) / 60000).coerceAtLeast(1)} 分钟检查一次，有新版先问你", "Checks about every ${((p?.longOrNull("autoIntervalMs") ?: 120000L) / 60000).coerceAtLeast(1)} min and asks you before updating") else L.t("需要宿主支持自更新", "Requires host self-update support"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(p?.bool("autoUpdate") == true, { v -> scope.act(ctx, if (v) L.t("已开启自动更新", "Auto update on") else L.t("已关闭自动更新", "Auto update off"), { self.reload(true) }) { api.pluginSelfAuto(v) } }, enabled = supported)
                }
            }
            // 检查结果
            checkResult?.let { cr ->
                val u = cr.o("update")
                DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        when {
                            u == null -> Text(L.t("检查失败：", "Check failed: ") + cr.o("error").str("message"), color = MaterialTheme.colorScheme.error)
                            u.bool("updateAvailable") -> {
                                Text(L.t("有新版本 v${u.str("latestVersion")}", "New version v${u.str("latestVersion")}"), style = MaterialTheme.typography.titleSmall, color = com.qdmz.dsh.ui.theme.DshColors.add)
                                val notes = u.o("releaseNotes")?.o("notes")
                                val text = notes?.strOrNull("zh") ?: notes?.strOrNull("zh-CN") ?: notes?.values?.firstOrNull()?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                                if (text != null) MarkdownText(text) else Text(L.t("这版没有提供更新说明", "No release notes for this version"), style = MaterialTheme.typography.bodySmall)
                            }
                            else -> Text(L.t("已是最新（v${u.str("installedVersion").ifBlank { u.str("latestVersion") }}）", "Up to date (v${u.str("installedVersion").ifBlank { u.str("latestVersion") }})"), color = com.qdmz.dsh.ui.theme.DshColors.add)
                        }
                        u?.strOrNull("checkedAt")?.let { Text(L.t("检查于 ", "Checked ") + humanValue("checkedAt", kotlinx.serialization.json.JsonPrimitive(it)), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { checking = true; scope.launch {
                    try { checkResult = api.pluginUpdateCheck(); status.reload(true) } catch (e: Exception) { toast(ctx, friendlyMessage(e.userText(), e)) }
                    checking = false } }, enabled = !checking) { Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(if (checking) L.t("检查中…", "Checking…") else L.t("检查更新", "Check for updates")) }
                Button(onClick = { scope.act(ctx, L.t("已开始更新，DSH 将就地换代", "Update started; DSH will swap in place"), { status.reload(true) }) { api.pluginUpdateApply() } }, enabled = supported) {
                    Icon(Icons.Default.SystemUpdate, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("立即更新", "Update now")) }
                TextButton(onClick = { scope.act(ctx, L.t("已推迟 24 小时", "Deferred for 24 hours"), { status.reload(true) }) { api.pluginUpdateDefer(24 * 60) } }, enabled = supported) { Text(L.t("推迟 24 小时", "Defer 24 hours")) }
            }
            if (!supported) Text(L.t("「立即更新 / 推迟 / 自动更新」需要宿主支持自更新，当前已停用。", "Update now / defer / auto update require host self-update support and are disabled."), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
