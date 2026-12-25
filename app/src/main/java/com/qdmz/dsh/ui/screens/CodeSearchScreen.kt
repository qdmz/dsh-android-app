package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 代码搜索页（一期第二版）：选工作区 + 关键字 + 类型/目录过滤，结果 path:line + 文本。
 * 搜索在宿主独立扩展 dsh-mobile-devtools 里跑（经 extension/data 转发）；
 * 宿主没装扩展时 service-unknown 降级提示。点结果回调 [onOpenFile]，
 * 由协调者接文件预览定位（本页不直接导航，抽屉挂载时传入）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeSearchScreen(
    initialWorkspaceId: String? = null,
    onOpenFile: (path: String, line: Int) -> Unit = { _, _ -> },
) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }

    val workspaces = rememberLoader { api.workspaces().objs("items") }
    val items = workspaces.state.data ?: emptyList()
    var ws by remember { mutableStateOf(initialWorkspaceId) }
    var wsMenu by remember { mutableStateOf(false) }
    LaunchedEffect(items) {
        if (ws == null && items.isNotEmpty()) ws = items.first().str("workspaceId")
    }
    val current = items.firstOrNull { it.str("workspaceId") == ws }

    var q by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf("") }
    var limitText by remember { mutableStateOf("200") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notInstalled by remember { mutableStateOf(false) }

    fun search() {
        val id = ws
        if (id.isNullOrBlank()) { toast(ctx, L.t("先选一个工作区", "Pick a workspace first")); return }
        if (q.isBlank()) { toast(ctx, L.t("先输入要搜索的关键字", "Enter a keyword to search for")); return }
        if (searching) return
        searching = true; error = null; notInstalled = false
        scope.launch {
            try {
                result = dev.search(id, q.trim(), type, dir, limitText.trim().toIntOrNull()?.coerceIn(1, 1000) ?: 200)
                searched = true
            } catch (e: Exception) {
                result = null; searched = true
                if (DevtoolsApi.isNotInstalled(e)) notInstalled = true else error = e.userText()
            }
            searching = false
        }
    }

    val results = result.objs("results")
    ScreenScaffold(
        title = L.t("代码搜索", "Code search"),
        subtitle = current?.let { it.str("title").ifBlank { it.str("path").substringAfterLast('/') } },
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { workspaces.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新工作区", "Refresh workspaces")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            // 工作区选择（与快照页同款）
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedButton(onClick = { wsMenu = true }, Modifier.fillMaxWidth(), enabled = items.isNotEmpty()) {
                    Icon(Icons.Default.Folder, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(
                        current?.let { it.str("title").ifBlank { it.str("path") } }
                            ?: if (workspaces.state.loading) L.t("加载工作区…", "Loading workspaces…") else L.t("选择工作区", "Choose a workspace"),
                        Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(wsMenu, { wsMenu = false }) {
                    items.forEach { w ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(w.str("title").ifBlank { w.str("path").substringAfterLast('/') }, maxLines = 1)
                                    Text(w.str("path"), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            leadingIcon = { if (w.str("workspaceId") == ws) Icon(Icons.Default.Check, null) },
                            onClick = { wsMenu = false; ws = w.str("workspaceId"); result = null; searched = false; error = null },
                        )
                    }
                }
            }
            workspaces.state.error?.let {
                Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    label = { Text(L.t("关键字", "Keyword")) },
                    placeholder = { Text(L.t("函数名、报错文案、配置键…", "Function name, error text, config key…")) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = type, onValueChange = { type = it },
                        label = { Text(L.t("文件类型", "File type")) },
                        placeholder = { Text("kt / ts / py…", fontFamily = FontFamily.Monospace) },
                        singleLine = true, modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = dir, onValueChange = { dir = it },
                        label = { Text(L.t("子目录", "Subfolder")) },
                        placeholder = { Text(L.t("如 src（可留空）", "e.g. src (optional)"), fontFamily = FontFamily.Monospace) },
                        singleLine = true, modifier = Modifier.weight(1.2f),
                    )
                    OutlinedTextField(
                        value = limitText, onValueChange = { limitText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(L.t("上限", "Limit")) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(84.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { search() }, enabled = !searching && !ws.isNullOrBlank(), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (searching) L.t("搜索中…", "Searching…") else L.t("搜索", "Search"))
                }
                Text(
                    L.t("在宿主上搜这个工作区的文件内容（.gitignore 排除的目录通常不搜）。点一条结果打开文件并定位到那一行。",
                        "Searches file contents in this workspace on the host (folders excluded by .gitignore are usually skipped). Tap a result to open the file at that line."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            when {
                notInstalled -> DevtoolsMissingBox { search() }
                error != null -> InfoBanner(error ?: "", "error") {
                    TextButton(onClick = { search() }) { Text(L.t("重试", "Retry")) }
                }
                items.isEmpty() && !workspaces.state.loading -> EmptyBox(
                    L.t("还没有工作区：先到「工作区与文件」添加一个项目目录，再回来搜代码", "No workspaces yet: add a project folder under Workspaces & files first, then come back to search code"),
                    Icons.Default.Search,
                )
                !searched -> EmptyBox(
                    L.t("选工作区、输入关键字，点「搜索」。结果按文件逐行列出，点开直达那一行。", "Pick a workspace, enter a keyword, and tap Search. Results are listed line by line; tap one to jump to that line."),
                    Icons.Default.Search, L.t("搜工作区里的代码", "Search code in the workspace"),
                )
                results.isEmpty() -> EmptyBox(
                    L.t("没有匹配「${q.trim()}」的结果：换个关键字，或放宽文件类型 / 子目录过滤再试。", "No matches for \"${q.trim()}\": try another keyword, or loosen the file type / subfolder filters."),
                    Icons.Default.SearchOff, L.t("没有结果", "No results"),
                )
                else -> {
                    if (result.bool("truncated")) InfoBanner(
                        L.t("结果太多，只显示前 ${results.size} 条：加文件类型 / 子目录过滤，或把关键字写得更具体。", "Too many matches — showing the first ${results.size}. Add a file type / subfolder filter, or make the keyword more specific."),
                        "warn",
                    )
                    SectionHeader(L.t("结果（${results.size} 条）", "Results (${results.size})"))
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(results, key = { index, _ -> index }) { _, hit ->
                            val path = hit.str("path"); val line = hit.int("line")
                            ListItem(
                                modifier = Modifier.clickable { onOpenFile(path, line) },
                                leadingContent = { Icon(fileIcon(path.substringAfterLast('/')), null) },
                                headlineContent = {
                                    Text("$path:$line", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Text(hit.str("text").trim(), fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                },
                            )
                            HorizontalDivider(Modifier.padding(start = 56.dp))
                        }
                    }
                }
            }
        }
    }
}
