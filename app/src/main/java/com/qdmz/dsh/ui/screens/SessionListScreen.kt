package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SessionListScreen(archived: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = AppState.api ?: return
    val host by AppState.host.collectAsState()
    val connected by HostWatcher.connected.collectAsState()
    var items by remember { mutableStateOf<List<JsonObject>>(if (archived) emptyList() else HostWatcher.sessions.value) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hostHits by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var hostSearchNote by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<JsonObject?>(null) }
    var renameFor by remember { mutableStateOf<JsonObject?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var archiveRunning by remember { mutableStateOf<JsonObject?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun load(silent: Boolean = false) {
        if (!silent) loading = true
        scope.launch {
            try {
                val r = api.sessions(archived = archived)
                items = r.objs("items")
                if (!archived) HostWatcher.sessions.value = items
                error = null
            } catch (e: Exception) { error = e.userText() }
            loading = false
        }
    }
    LaunchedEffect(archived) { load() }
    if (!archived) {
        LaunchedEffect(Unit) { HostWatcher.sessions.collect { if (it.isNotEmpty()) items = it } }
        LaunchedEffect(Unit) { HostWatcher.signals.collect { if (it.startsWith("device/list")) load(true) } }
    }
    LaunchedEffect(query) {
        hostHits = emptyList(); hostSearchNote = null
        if (query.trim().length >= 2) {
            kotlinx.coroutines.delay(500)
            try { hostHits = api.search(query.trim()).objs("items") } catch (e: Exception) { hostSearchNote = "正文检索不可用：" + e.userText() }
        }
    }

    val shown = remember(items, query, hostHits) {
        val q = query.trim()
        if (q.isEmpty()) items.sortedWith(compareByDescending<JsonObject> { it.bool("pinned") }.thenByDescending { it.long("updatedAt") })
        else {
            val byTitle = items.filter { it.str("title").contains(q, true) || it.str("cwd").contains(q, true) }
            val hitIds = hostHits.map { it.str("sessionId") }
            byTitle + items.filter { it.str("sessionId") in hitIds && it !in byTitle }
        }
    }
    val snippets = remember(hostHits) { hostHits.associate { it.str("sessionId") to it.str("snippet") } }

    ScreenScaffold(
        title = if (archived) L.t("已归档会话", "Archived sessions") else (host?.hostName?.ifBlank { null } ?: L.t("会话", "Sessions")),
        subtitle = if (archived) null else if (connected) L.t("● 已连接", "● Connected") else L.t("○ 连接中…（轮询）", "○ Connecting… (polling)"),
        navigationIcon = if (archived) null else ({ DrawerButton() }),
        actions = {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Default.Search, "搜索") }
            IconButton(onClick = { topMenu = true }) { Icon(Icons.Default.MoreVert, "更多") }
            DropdownMenu(topMenu, { topMenu = false }) {
                if (!archived) DropdownMenuItem(text = { Text(L.t("已归档会话", "Archived sessions")) }, leadingIcon = { Icon(Icons.Default.Archive, null) }, onClick = { topMenu = false; Nav.push(Route.Archived) })
                else DropdownMenuItem(text = { Text("清空已归档") }, leadingIcon = { Icon(Icons.Default.DeleteSweep, null) }, onClick = { topMenu = false; confirmClear = true })
                DropdownMenuItem(text = { Text(L.t("刷新", "Refresh")) }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { topMenu = false; load() })
            }
        },
        fab = { if (!archived) ExtendedFloatingActionButton(onClick = { showNew = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("新会话", "New session")) }) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    placeholder = { Text("搜标题 / 目录；≥2 字同时检索正文") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                hostSearchNote?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            PullToRefreshBox(isRefreshing = loading, onRefresh = { load() }, modifier = Modifier.fillMaxSize()) {
                if (error != null && items.isEmpty()) ErrorBox(error!!) { load() }
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    if (shown.isEmpty() && !loading) item { EmptyBox(if (query.isNotEmpty()) "没有匹配的会话" else "还没有会话，点右下角新建") }
                    items(shown, key = { it.str("sessionId") }) { s ->
                        SessionRow(s, snippets[s.str("sessionId")], onClick = {
                            Nav.push(Route.Chat(s.str("sessionId"), s.str("title")))
                        }, onLong = { menuFor = s })
                        HorizontalDivider(Modifier.padding(start = 16.dp))
                    }
                }
            }
        }
    }

    menuFor?.let { s ->
        val id = s.str("sessionId")
        val pinned = s.bool("pinned")
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(s.str("title").ifBlank { "未命名会话" }, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            @Composable fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
                ListItem(headlineContent = { Text(label) }, leadingContent = { Icon(icon, null) },
                    modifier = Modifier.combinedClickable(onClick = { menuFor = null; onClick() }))
            item("重命名", Icons.Default.Edit) { renameFor = s }
            if (!archived) item(if (pinned) "取消置顶" else "置顶", Icons.Default.PushPin) { scope.act(ctx, onDone = { load(true) }) { api.setPinned(id, !pinned) } }
            item("分叉为新会话", Icons.Default.CallSplit) {
                scope.act(ctx, "已分叉") { val r = api.fork(id); load(true); r.str("sessionId").takeIf { it.isNotEmpty() }?.let { Nav.push(Route.Chat(it)) } }
            }
            item("子代理", Icons.Default.AccountTree) { Nav.push(Route.Subagents(id)) }
            if (s.str("cwd").isNotEmpty()) item("浏览项目文件", Icons.Default.FolderOpen) { Nav.push(Route.Files(s.str("cwd"), id, "项目文件")) }
            if (archived) item("恢复", Icons.Default.Unarchive) { scope.act(ctx, "已恢复", { load(true) }) { api.setArchived(id, false) } }
            else item("归档", Icons.Default.Archive) {
                scope.launch {
                    try { api.setArchived(id, true); load(true) } catch (e: ApiError) {
                        if (e.code == "workspace/session-active" || e.code.contains("active")) archiveRunning = s else toast(ctx, e.userText())
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    renameFor?.let { s ->
        InputDialog("重命名会话", s.str("title"), onDismiss = { renameFor = null }) { t ->
            if (t.isNotBlank()) scope.act(ctx, "已重命名", { load(true) }) { api.rename(s.str("sessionId"), t.trim()) }
        }
    }
    archiveRunning?.let { s ->
        ConfirmDialog("会话正在运行", "归档会先停止它当前的这一轮。继续？", "停止并归档", danger = true, onDismiss = { archiveRunning = null }) {
            scope.act(ctx, "已归档", { load(true) }) { api.setArchived(s.str("sessionId"), true, stopActivity = true) }
        }
    }
    if (confirmClear) ConfirmDialog("清空已归档", "将永久删除所有已归档会话（宿主侧不可恢复）。", "清空", true, { confirmClear = false }) {
        scope.act(ctx, "已清空", { load() }) { api.clearArchived() }
    }
    if (showNew) NewSessionDialog(onDismiss = { showNew = false }) { cwd, preset ->
        scope.act(ctx) {
            val r = api.newSession(cwd, preset)
            val id = r.str("sessionId")
            if (id.isEmpty()) throw ApiError(0, "bad-response", "新建会话没有返回 sessionId")
            if (cwd != null) AppState.store.defaultCwd = cwd
            load(true)
            Nav.push(Route.Chat(id, "新会话"))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(s: JsonObject, snippet: String?, onClick: () -> Unit, onLong: () -> Unit) {
    val running = s.bool("running")
    val pending = s.str("pendingInteraction")
    val err = s.o("lastTurnError")
    val last = s.o("lastMessage")
    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLong),
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.bool("pinned")) Icon(Icons.Default.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Text(s.str("title").ifBlank { "未命名会话" }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                if (s.bool("scheduled")) { Spacer(Modifier.width(4.dp)); Icon(Icons.Default.Schedule, null, Modifier.size(14.dp)) }
            }
        },
        supportingContent = {
            Column {
                val preview = snippet ?: last?.let { m -> (if (m.str("role") == "user") "我：" else "") + m.str("text").ifBlank { m.str("message") } } ?: ""
                if (preview.isNotBlank()) Text(preview.replace("\n", " "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                if (s.str("cwd").isNotEmpty()) Text(s.str("cwd"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatTime(s.long("updatedAt")), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(4.dp))
                when {
                    pending.isNotEmpty() -> Tag(when (pending) { "approval" -> "待审批"; "plan-review" -> "待评审"; else -> "待回答" }, MaterialTheme.colorScheme.errorContainer)
                    running -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    err != null -> Icon(Icons.Default.ErrorOutline, "出错", Modifier.size(16.dp), tint = DshColors.del)
                    s.bool("completed") -> Box(Modifier.size(8.dp).padding(0.dp)) { Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxSize()) {} }
                }
            }
        },
    )
}

/** 新建会话：选工作区（或手填目录）+ 可选 Agent 预设。 */
@Composable
fun NewSessionDialog(onDismiss: () -> Unit, onCreate: (cwd: String?, preset: String?) -> Unit) {
    val api = AppState.api ?: return
    val ws = rememberLoader { api.workspaces().objs("items") }
    val presets = rememberLoader { try { api.agentPresets().objs("presets") } catch (_: Exception) { emptyList() } }
    var cwd by remember { mutableStateOf(AppState.store.defaultCwd) }
    var preset by remember { mutableStateOf<String?>(null) }
    var presetMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("新会话", "New session")) },
        text = {
            Column {
                Text("工作目录（留空 = 宿主默认）", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(cwd, { cwd = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("/path/to/project") })
                val list = ws.state.data ?: emptyList()
                if (list.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("工作区", style = MaterialTheme.typography.labelMedium)
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        list.forEach { w ->
                            val p = w.str("path")
                            Row(Modifier.fillMaxWidth().clickable { cwd = p }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(cwd == p, { cwd = p })
                                Column { Text(w.str("title").ifBlank { p.substringAfterLast('/') }); Text(p, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
                val pl = presets.state.data ?: emptyList()
                if (pl.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Box {
                        OutlinedButton(onClick = { presetMenu = true }) { Text("Agent 预设：" + (preset ?: "默认")) }
                        DropdownMenu(presetMenu, { presetMenu = false }) {
                            DropdownMenuItem(text = { Text(L.t("默认", "Default")) }, onClick = { preset = null; presetMenu = false })
                            pl.forEach { p -> DropdownMenuItem(text = { Text(p.str("name").ifBlank { p.str("id") }) }, onClick = { preset = p.str("id"); presetMenu = false }) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onCreate(cwd.trim().ifEmpty { null }, preset) }) { Text(L.t("创建", "Create")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

