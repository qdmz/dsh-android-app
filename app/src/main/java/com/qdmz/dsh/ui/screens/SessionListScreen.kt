package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.background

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
    val cached = remember(host?.instanceId) { if (archived) null else com.qdmz.dsh.data.OfflineCache.loadSessions(host?.instanceId) }
    var items by remember { mutableStateOf<List<JsonObject>>(if (archived) emptyList() else HostWatcher.sessions.value.ifEmpty { cached?.items ?: emptyList() }) }
    /** 正在显示离线缓存（缓存时间；0 = 在线数据）。 */
    var offlineSince by remember { mutableStateOf(if (!archived && HostWatcher.sessions.value.isEmpty()) (cached?.savedAt ?: 0L) else 0L) }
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
    var moveFor by remember { mutableStateOf<JsonObject?>(null) }
    var showGroup by remember { mutableStateOf(false) }

    fun load(silent: Boolean = false) {
        if (!silent) loading = true
        scope.launch {
            try {
                val r = api.sessions(archived = archived)
                items = r.objs("items")
                if (!archived) { HostWatcher.sessions.value = items; com.qdmz.dsh.data.OfflineCache.saveSessions(host?.instanceId, items) }
                error = null; offlineSince = 0L
            } catch (e: Exception) { error = e.userText() }
            loading = false
        }
    }
    LaunchedEffect(archived) { load() }
    if (!archived) {
        LaunchedEffect(Unit) { HostWatcher.sessions.collect { if (it.isNotEmpty()) { items = it; offlineSince = 0L } } }
        LaunchedEffect(Unit) { HostWatcher.signals.collect { if (it.startsWith("device/list")) load(true) } }
    }
    LaunchedEffect(query) {
        hostHits = emptyList(); hostSearchNote = null
        if (query.trim().length >= 2) {
            kotlinx.coroutines.delay(500)
            try { hostHits = api.search(query.trim()).objs("items") } catch (e: Exception) { hostSearchNote = L.t("正文检索不可用：", "Content search unavailable: ") + e.userText() }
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
            if (!archived) IconButton(onClick = { showGroup = true }) { Icon(Icons.Default.GroupAdd, L.t("拉一个群", "Start a group")) }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Default.Search, L.t("搜索", "Search")) }
            IconButton(onClick = { topMenu = true }) { Icon(Icons.Default.MoreVert, L.t("更多", "More")) }
            DropdownMenu(topMenu, { topMenu = false }) {
                if (!archived) DropdownMenuItem(text = { Text(L.t("已归档会话", "Archived sessions")) }, leadingIcon = { Icon(Icons.Default.Archive, null) }, onClick = { topMenu = false; Nav.push(Route.Archived) })
                else DropdownMenuItem(text = { Text(L.t("清空已归档", "Clear archived")) }, leadingIcon = { Icon(Icons.Default.DeleteSweep, null) }, onClick = { topMenu = false; confirmClear = true })
                DropdownMenuItem(text = { Text(L.t("刷新", "Refresh")) }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { topMenu = false; load() })
            }
        },
        fab = { if (!archived) ExtendedFloatingActionButton(onClick = { showNew = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("新会话", "New session")) }) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    placeholder = { Text(L.t("搜标题 / 目录；≥2 字同时检索正文", "Search title / folder; 2+ chars also search content")) }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
                hostSearchNote?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (offlineSince > 0 && error != null) OfflineBanner(offlineSince, error) { load() }
            PullToRefreshBox(isRefreshing = loading, onRefresh = { load() }, modifier = Modifier.fillMaxSize()) {
                if (error != null && items.isEmpty()) ErrorBox(error!!) { load() }
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    if (shown.isEmpty() && !loading) item { EmptyBox(if (query.isNotEmpty()) L.t("换个关键词试试", "Try a different keyword") else L.t("点右下角「新会话」开始和 DSH 对话", "Tap \"New session\" to start chatting with DSH"), if (query.isNotEmpty()) Icons.Default.SearchOff else Icons.Default.Forum, if (query.isNotEmpty()) L.t("没有匹配的会话", "No matching sessions") else L.t("还没有会话", "No sessions yet")) }
                    items(shown, key = { it.str("sessionId") }) { s ->
                        SessionRow(s, snippets[s.str("sessionId")], onClick = {
                            Nav.push(Route.Chat(s.str("sessionId"), s.str("title")))
                        }, onLong = { menuFor = s })
                        HorizontalDivider(Modifier.padding(start = 74.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }

    menuFor?.let { s ->
        val id = s.str("sessionId")
        val pinned = s.bool("pinned")
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(s.str("title").ifBlank { L.t("未命名会话", "Untitled session") }, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            @Composable fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
                ListItem(headlineContent = { Text(label) }, leadingContent = { Icon(icon, null) },
                    modifier = Modifier.combinedClickable(onClick = { menuFor = null; onClick() }))
            item(L.t("重命名", "Rename"), Icons.Default.Edit) { renameFor = s }
            if (!archived) item(if (pinned) L.t("取消置顶", "Unpin") else L.t("置顶", "Pin"), Icons.Default.PushPin) { scope.act(ctx, onDone = { load(true) }) { api.setPinned(id, !pinned) } }
            item(L.t("分叉为新会话", "Fork to new session"), Icons.Default.CallSplit) {
                scope.act(ctx, L.t("已分叉", "Forked")) { val r = api.fork(id); load(true); r.str("sessionId").takeIf { it.isNotEmpty() }?.let { Nav.push(Route.Chat(it)) } }
            }
            item(L.t("子代理", "Subagents"), Icons.Default.AccountTree) { Nav.push(Route.Subagents(id)) }
            if (!archived) item(L.t("移动到其它工作区", "Move to workspace"), Icons.Default.DriveFileMove) { moveFor = s }
            if (s.str("cwd").isNotEmpty()) item(L.t("浏览项目文件", "Browse project files"), Icons.Default.FolderOpen) { Nav.push(Route.Files(s.str("cwd"), id, L.t("项目文件", "Project files"))) }
            if (archived) item(L.t("恢复", "Restore"), Icons.Default.Unarchive) { scope.act(ctx, L.t("已恢复", "Restored"), { load(true) }) { api.setArchived(id, false) } }
            else item(L.t("归档", "Archive"), Icons.Default.Archive) {
                scope.launch {
                    try { api.setArchived(id, true); load(true) } catch (e: ApiError) {
                        if (e.code == "workspace/session-active" || e.code.contains("active")) archiveRunning = s else toast(ctx, e.userText())
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    moveFor?.let { s ->
        val ws = rememberLoader { api.workspaces().objs("items") }
        val list = ws.state.data
        if (list == null) {
            AlertDialog(onDismissRequest = { moveFor = null }, confirmButton = { TextButton(onClick = { moveFor = null }) { Text(L.t("取消", "Cancel")) } },
                title = { Text(L.t("移动会话", "Move session")) }, text = { Text(ws.state.error ?: L.t("正在读取工作区…", "Loading workspaces…")) })
        } else ChoiceDialog(L.t("移动到工作区", "Move to workspace"), list.map { it.str("workspaceId") to (it.str("title").ifBlank { it.str("path").substringAfterLast('/') } + "  ·  " + it.str("path")) },
            null, { moveFor = null }) { wid ->
            scope.act(ctx, L.t("已移动", "Moved"), { load(true) }) { api.moveSession(wid, s.str("sessionId")) }
        }
    }
    renameFor?.let { s ->
        InputDialog(L.t("重命名会话", "Rename session"), s.str("title"), onDismiss = { renameFor = null }) { t ->
            if (t.isNotBlank()) scope.act(ctx, L.t("已重命名", "Renamed"), { load(true) }) { api.rename(s.str("sessionId"), t.trim()) }
        }
    }
    archiveRunning?.let { s ->
        ConfirmDialog(L.t("会话正在运行", "Session is running"), L.t("归档会先停止它当前的这一轮。继续？", "Archiving stops its current turn first. Continue?"), L.t("停止并归档", "Stop and archive"), danger = true, onDismiss = { archiveRunning = null }) {
            scope.act(ctx, L.t("已归档", "Archived"), { load(true) }) { api.setArchived(s.str("sessionId"), true, stopActivity = true) }
        }
    }
    if (confirmClear) ConfirmDialog(L.t("清空已归档", "Clear archived"), L.t("将永久删除所有已归档会话（宿主侧不可恢复）。", "Permanently deletes all archived sessions on the host (cannot be undone)."), L.t("清空", "Clear"), true, { confirmClear = false }) {
        scope.act(ctx, L.t("已清空", "Cleared"), { load() }) { api.clearArchived() }
    }
    if (showGroup) NewGroupSheet(onDismiss = { showGroup = false })
    if (showNew) NewSessionDialog(onDismiss = { showNew = false }, onGroup = { showNew = false; showGroup = true }) { cwd, preset ->
        scope.act(ctx) {
            val r = api.newSession(cwd, preset)
            val id = r.str("sessionId")
            if (id.isEmpty()) throw ApiError(0, "bad-response", L.t("新建会话没有返回 sessionId", "New session returned no sessionId"))
            if (cwd != null) AppState.store.defaultCwd = cwd
            load(true)
            Nav.push(Route.Chat(id, L.t("新会话", "New session")))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionRow(s: JsonObject, snippet: String?, onClick: () -> Unit, onLong: () -> Unit) {
    val running = s.bool("running")
    val pending = s.str("pendingInteraction")
    val err = s.o("lastTurnError")
    val last = s.o("lastMessage")
    val sem = DshColors.semantic
    // 左侧状态头像：运行中（主色转圈）/ 等你处理（警告）/ 出错（红）/ 普通（对话图标）
    val (avatarBg, avatarFg, avatarIcon) = when {
        pending.isNotEmpty() -> Triple(sem.warnContainer, sem.warn, Icons.Default.NotificationImportant)
        err != null -> Triple(sem.dangerContainer, sem.danger, Icons.Default.ErrorOutline)
        running -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, null)
        else -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Default.ChatBubbleOutline)
    }
    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLong),
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        leadingContent = {
            Surface(color = avatarBg, shape = androidx.compose.foundation.shape.CircleShape, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    if (avatarIcon == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = avatarFg)
                    else Icon(avatarIcon, null, Modifier.size(20.dp), tint = avatarFg)
                }
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.bool("pinned")) { Icon(Icons.Default.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(4.dp)) }
                Text(s.str("title").ifBlank { L.t("未命名会话", "Untitled session") }, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false),
                    style = MaterialTheme.typography.titleSmall)
                if (s.bool("scheduled")) { Spacer(Modifier.width(4.dp)); Icon(Icons.Default.Schedule, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        supportingContent = {
            Column {
                val preview = snippet ?: last?.let { m -> (if (m.str("role") == "user") L.t("我：", "Me: ") else "") + m.str("text").ifBlank { m.str("message") } } ?: ""
                if (preview.isNotBlank()) Text(preview.replace("\n", " "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.str("cwd").isNotEmpty()) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.width(4.dp))
                    Text(s.str("cwd"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatTime(s.long("updatedAt")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                when {
                    pending.isNotEmpty() -> Tag(when (pending) { "approval" -> L.t("待审批", "Needs approval"); "plan-review" -> L.t("待评审", "Needs review"); else -> L.t("待回答", "Needs answer") }, sem.warnContainer)
                    running -> Tag(L.t("运行中", "Running"), MaterialTheme.colorScheme.primaryContainer)
                    err != null -> Tag(L.t("出错", "Error"), sem.dangerContainer)
                    s.bool("completed") -> Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape))
                }
            }
        },
    )
}

/** 新建会话：选工作区（或手填目录）+ 可选 Agent 预设。 */
@Composable
fun NewSessionDialog(onDismiss: () -> Unit, onGroup: (() -> Unit)? = null, onCreate: (cwd: String?, preset: String?) -> Unit) {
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
                Text(L.t("工作目录（留空 = 宿主默认）", "Working directory (blank = host default)"), style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(cwd, { cwd = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("/path/to/project") })
                val list = ws.state.data ?: emptyList()
                if (list.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(L.t("工作区", "Workspaces"), style = MaterialTheme.typography.labelMedium)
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
                if (onGroup != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onGroup, shape = androidx.compose.foundation.shape.RoundedCornerShape(50)) {
                        Icon(Icons.Default.GroupAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("改为拉一个群（多个 Agent）…", "Start a group instead (several agents)…"))
                    }
                }
                val pl = presets.state.data ?: emptyList()
                if (pl.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Box {
                        OutlinedButton(onClick = { presetMenu = true }) { Text(L.t("Agent 预设：", "Agent preset: ") + (preset ?: L.t("默认", "Default"))) }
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

