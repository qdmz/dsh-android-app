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
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private val TERMINAL = setOf("done", "failed", "cancelled")

fun groupStatusLabel(s: String) = when (s) {
    "queued" -> L.t("排队中", "Queued"); "running" -> L.t("进行中", "Running"); "waiting-approval" -> L.t("等你审批", "Needs approval")
    "done" -> L.t("完成", "Done"); "failed" -> L.t("失败", "Failed"); "cancelled" -> L.t("已取消", "Cancelled"); else -> s
}
fun groupStatusOk(s: String): Boolean? = when (s) { "done" -> true; "failed" -> false; else -> null }
fun groupModeLabel(m: String) = if (m == "split") L.t("分工做", "Split the work") else L.t("各想各的", "Each answers")
fun groupPhaseLabel(p: String) = when (p) { "planning" -> L.t("拆分任务", "Planning"); "working" -> L.t("成员工作中", "Members working"); "synthesizing" -> L.t("合成结论", "Synthesizing"); else -> "" }

/** 拉一个群的说明文字（随模式变）。 */
fun groupFooter(mode: String, lead: String?, n: Int): String {
    val who = lead ?: L.t("第一个成员", "the first member")
    return if (mode == "split") L.t("由 $who 把目标拆成 ${maxOf(n, 1)} 份，各成员各做一份，最后由 $who 汇总。可按成员单独设置权限。",
        "$who splits the goal into ${maxOf(n, 1)} parts, each member does one, then $who sums up. Permissions can be set per member.")
    else L.t("互相看不到，都答完了由 $who 合成一个结论。可按成员单独设置权限。", "They can't see each other; when all have answered, $who merges one conclusion. Permissions can be set per member.")
}

/** 「拉一个群」表单状态。 */
class NewGroupState(initialCwd: String) {
    var goal by mutableStateOf("")
    var mode by mutableStateOf("parallel")
    val selected = mutableStateListOf<String>()
    val perms = mutableStateMapOf<String, String>()
    var cwd by mutableStateOf(initialCwd)
}

/**
 * 「拉一个群」表单（无状态，截图测试也用）。
 * agents = 可选成员（已启用、可用）；fallbackOnly = 扩展包缺失/过旧时只能选 DSH（新建 DSH 会话）。
 */
@Composable
fun NewGroupContent(st: NewGroupState, agents: List<JsonObject>, loadingAgents: Boolean, notice: (@Composable () -> Unit)?, busy: Boolean,
                    onPickFolder: () -> Unit, onStart: () -> Unit) {
    val byId = agents.associateBy { it.str("id") }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(L.t("拉一个群", "Start a group"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
        InputCard(st.goal, { st.goal = it }, L.t("想做成什么？", "What should get done?"), minHeight = 130)
        Text(L.t("怎么做", "How"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoiceCard(L.t("分工做", "Split the work"), L.t("拆成几件，各做一份", "Break it up, one part each"), st.mode == "split", { st.mode = "split" }, Modifier.weight(1f)) { SplitArt(st.mode == "split") }
            ChoiceCard(L.t("各想各的", "Each answers"), L.t("都答一遍，再合成结论", "All answer, then merge"), st.mode == "parallel", { st.mode = "parallel" }, Modifier.weight(1f)) { ParallelArt(st.mode == "parallel") }
        }
        Text(L.t("叫上谁", "Who joins"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp))
        notice?.invoke()
        if (loadingAgents) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            agents.forEach { a ->
                val id = a.str("id")
                PillChip(a.str("name"), id in st.selected, {
                    if (id in st.selected) st.selected.remove(id) else { if (st.selected.size < 8) st.selected.add(id); st.perms.putIfAbsent(id, a.str("defaultPermission").ifBlank { "ask" }) }
                }, leading = { AgentIcon(id, a.str("type"), 22) })
            }
        }
        if (st.selected.isNotEmpty()) {
            Text(L.t("各成员权限", "Member permissions"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp))
            DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 4.dp)) {
                st.selected.forEachIndexed { i, id ->
                    val a = byId[id] ?: return@forEachIndexed
                    if (i > 0) RowDivider(start = 64.dp)
                    GroupRow(a.str("name"), if (i == 0) L.t("汇总者", "Lead") else null, leading = { AgentIcon(id, a.str("type"), 30) }) {
                        if (a.strs("permissions").size > 1) PillDropdown(st.perms[id] ?: "ask", permOptions(), { st.perms[id] = it })
                        else Text(L.t("只读", "Read-only"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(L.t("在哪个文件夹", "Which folder"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp))
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(50), onClick = onPickFolder) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(st.cwd.trimEnd('/').substringAfterLast('/').ifBlank { L.t("家目录（默认）", "Home (default)") }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp)); Icon(Icons.Default.UnfoldMore, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
            }
        }
        if (st.cwd.isNotBlank()) Text(st.cwd, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(start = 12.dp, top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(24.dp))
        PrimaryButton(L.t("开始", "Start"), onStart, enabled = st.goal.isNotBlank() && st.selected.isNotEmpty(), busy = busy)
        FooterNote(groupFooter(st.mode, st.selected.firstOrNull()?.let { byId[it]?.str("name") }, st.selected.size))
    }
}

/** 纯 DSH（扩展包缺失 / 过旧）时可选的唯一成员。 */
private val dshOnly = listOf(jsonOf("id" to "dsh", "name" to "DSH", "type" to "cli", "defaultPermission" to "auto", "permissions" to listOf("auto")))

/** 底部弹层：拉一个群。从会话列表 / 新建入口 / Agent 管理 / 协作群列表打开。 */
@Composable
fun NewGroupSheet(onDismiss: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val h = rememberCompanion()
    val retry = rememberCompanionRetry(h)
    val st = remember { NewGroupState(AppState.store.defaultCwd) }
    var agents by remember { mutableStateOf<List<JsonObject>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    val workspaces = rememberLoader { api.workspaces().objs("items") }
    val ready = h.phase == CompPhase.Ready && h.status?.hasAgents == true
    val fallback = h.phase == CompPhase.NotInstalled || h.phase == CompPhase.Failed || h.phase == CompPhase.NeedsPairing || (h.phase == CompPhase.Ready && h.status?.hasAgents != true)
    LaunchedEffect(ready) {
        if (ready) agents = try { withContext(Dispatchers.IO) { h.client!!.agents().objs("items") }.filter { it.bool("enabled") && it.bool("available") } } catch (e: Exception) { toast(ctx, e.message ?: ""); emptyList() }
    }
    val shown = if (fallback) dshOnly else agents ?: emptyList()

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            NewGroupContent(st, shown, loadingAgents = h.phase == CompPhase.Connecting || (ready && agents == null), busy = busy,
                notice = if (!fallback) (if (ready && agents?.isEmpty() == true) ({ InfoBanner(L.t("没有已启用且可用的 Agent。去「Agent 管理」扫描或启用。", "No enabled, available agents. Scan or enable some in Agents."), "warn") }) else null)
                else ({ FallbackNotice(h, retry) }),
                onPickFolder = { folderMenu = true }, onStart = {
                    busy = true
                    scope.launch {
                        try {
                            if (fallback) {
                                // 纯 DSH：新建一个 DSH 会话，把目标作为第一条消息
                                val sid = api.newSession(st.cwd.ifBlank { null }).str("sessionId")
                                if (sid.isEmpty()) throw IllegalStateException(L.t("新建会话没有返回 sessionId", "No sessionId returned"))
                                api.send(sid, listOf(DshApi.textBlock(st.goal.trim())), DshApi.newClientMessageId())
                                onDismiss(); Nav.push(Route.Chat(sid, st.goal.trim().take(30)))
                            } else {
                                val g = withContext(Dispatchers.IO) { h.client!!.createGroup(st.goal.trim(), st.mode, st.selected.map { it to (st.perms[it] ?: "ask") }, st.cwd.ifBlank { null }, st.selected.firstOrNull()) }
                                if (st.cwd.isNotBlank()) AppState.store.defaultCwd = st.cwd
                                onDismiss(); Nav.push(Route.Group(g.str("id"), st.goal.trim().take(30)))
                            }
                        } catch (e: Exception) { toast(ctx, (e as? DshCompanion.HttpError)?.message ?: e.userText()) }
                        busy = false
                    }
                })
            Box(Modifier.padding(horizontal = 20.dp)) {
                DropdownMenu(folderMenu, { folderMenu = false }) {
                    (workspaces.state.data ?: emptyList()).forEach { w ->
                        val p = w.str("path")
                        DropdownMenuItem(text = { Column { Text(w.str("title").ifBlank { p.substringAfterLast('/') }); Text(p, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                            leadingIcon = { Icon(Icons.Default.Folder, null) }, onClick = { st.cwd = p; folderMenu = false })
                    }
                    if (workspaces.state.loading) DropdownMenuItem(text = { Text(L.t("正在读取工作区…", "Loading workspaces…")) }, onClick = {}, enabled = false)
                    DropdownMenuItem(text = { Text(L.t("家目录（默认）", "Home (default)")) }, leadingIcon = { Icon(Icons.Default.Home, null) }, onClick = { st.cwd = ""; folderMenu = false })
                    DropdownMenuItem(text = { Text(L.t("手动输入路径…", "Type a path…")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { folderMenu = false; manual = true })
                }
            }
        }
    }
    if (manual) InputDialog(L.t("工作目录", "Working directory"), st.cwd, "/home/me/project", onDismiss = { manual = false }) { st.cwd = it.trim() }
}

@Composable
private fun FallbackNotice(h: CompanionHandle, retry: () -> Unit) {
    val ctx = LocalContext.current
    val st = h.status
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(when {
                h.phase == CompPhase.NeedsPairing -> L.t("扩展包已和另一台手机配对（服务器上 sudo dsh-companion reset-pairing 后重试）。现在只能叫上 DSH：会新建一个 DSH 会话来做这件事。", "The companion is paired with another phone (run sudo dsh-companion reset-pairing). For now only DSH can join: a new DSH session will take the goal.")
                h.phase == CompPhase.Failed -> L.t("暂时连不上服务器扩展包（${if (h.kind == "pipe") "加密预览管道没建立，多半是中转不放行 WebSocket" else h.error.take(80)}）。现在只能叫上 DSH：会新建一个 DSH 会话来做这件事。",
                    "Can't reach the server companion right now (${if (h.kind == "pipe") "the encrypted preview pipe didn't open, usually a relay blocking WebSocket" else h.error.take(80)}). For now only DSH can join: a new DSH session will take the goal.")
                st?.installed == true -> L.t("服务器扩展包 ${st.version} 还没有 Agent / 协作群模块。升级后可以叫上 Claude Code、Codex 等；现在只能叫上 DSH（新建一个 DSH 会话）。", "The companion ${st.version} has no agents/groups module yet. Upgrade to add Claude Code, Codex and more; for now only DSH can join (a new DSH session).")
                else -> L.t("没检测到服务器扩展包，只能叫上 DSH（新建一个 DSH 会话）。装上扩展包可以叫上 Claude Code、Codex、Gemini CLI 等一起做：", "No server companion detected, so only DSH can join (a new DSH session). Install it to bring in Claude Code, Codex, Gemini CLI and more:")
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (h.phase == CompPhase.NotInstalled || (h.phase == CompPhase.Ready && st?.installed == true)) CollapsibleSection(L.t("安装 / 升级命令", "Install / upgrade command")) { CompanionCmdBox(ctx, DshCompanion.agentsCommand()) }
    TextButton(onClick = retry) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("装好了，重新检测", "Installed — check again")) }
}

// ------------------------------ 协作群列表 ------------------------------

@Composable
fun GroupsScreen() {
    val h = rememberCompanion()
    val retry = rememberCompanionRetry(h)
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JsonObject>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var newGroup by remember { mutableStateOf(false) }
    val ready = h.phase == CompPhase.Ready && h.status?.hasAgents == true
    fun load() { val c = h.client ?: return; scope.launch { try { items = withContext(Dispatchers.IO) { c.groups() }; error = null } catch (e: Exception) { error = e.message } } }
    LaunchedEffect(ready, h.version) { if (ready) while (true) { load(); delay(5000) } }
    ScreenScaffold(L.t("协作群", "Groups"), navigationIcon = { if (Nav.canPop) IconButton(onClick = { Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back")) } else DrawerButton() },
        actions = { if (ready) IconButton(onClick = { Nav.push(Route.Agents) }) { Icon(Icons.Default.SmartToy, L.t("Agent 管理", "Agents")) } },
        fab = { ExtendedFloatingActionButton(onClick = { newGroup = true }, icon = { Icon(Icons.Default.GroupAdd, null) }, text = { Text(L.t("拉一个群", "Start a group")) }) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (CompanionGate(h, L.t("协作群", "Groups"), listOf("agents"), onRetry = retry)) return@Box
            if (AgentsUpgradeGate(h, retry)) return@Box
            val list = items
            if (list == null) { if (error != null) ErrorBox(error!!) { load() } else SkeletonList(); return@Box }
            GroupsContent(list) { Nav.push(Route.Group(it.str("id"), it.str("goal").take(30))) }
        }
    }
    if (newGroup) NewGroupSheet(onDismiss = { newGroup = false })
}

@Composable
fun GroupsContent(list: List<JsonObject>, onOpen: (JsonObject) -> Unit) {
    if (list.isEmpty()) { EmptyBox(L.t("点右下角「拉一个群」，让几个 Agent 一起做一件事。", "Tap \"Start a group\" to get several agents on one goal."), Icons.Default.Groups, L.t("还没有协作群", "No groups yet")); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        list.forEach { g ->
            DshCard(Modifier.fillMaxWidth(), onClick = { onOpen(g) }, padding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.str("goal"), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatusChip(groupStatusLabel(g.str("status")) + (if (g.int("pendingApprovals") > 0) " · ${g.int("pendingApprovals")}" else ""), groupStatusOk(g.str("status")))
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    g.objs("members").forEach { m -> AgentIcon(m.str("agentId"), "cli", 24); Spacer(Modifier.width(4.dp)) }
                    Spacer(Modifier.width(6.dp))
                    Text(groupModeLabel(g.str("mode")) + " · " + formatTime(g.long("createdAt")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ------------------------------ 群进度 ------------------------------

@Composable
fun GroupScreen(id: String, title: String) {
    val h = rememberCompanion()
    val retry = rememberCompanionRetry(h)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var group by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val live = remember { mutableStateMapOf<String, String>() } // memberId / "__conclusion" -> 实时输出
    var dismissedApproval by remember { mutableStateOf<String?>(null) }
    var confirmCancel by remember { mutableStateOf(false) }
    val ready = h.phase == CompPhase.Ready && h.status?.hasAgents == true

    LaunchedEffect(ready, h.version) {
        if (!ready) return@LaunchedEffect
        val c = h.client!!
        var since = 0L
        suspend fun full() { val g = withContext(Dispatchers.IO) { c.group(id) }; group = g; since = g.long("seq"); live.clear(); error = null }
        try { full() } catch (e: Exception) { error = e.message; return@LaunchedEffect }
        while (true) {
            delay(1500)
            try {
                val r = withContext(Dispatchers.IO) { c.groupEvents(id, since) }
                val evs = r.objs("events")
                var needFull = r.bool("resync")
                for (e in evs) when (e.str("type")) {
                    "member.output" -> live[e.str("memberId")] = (live[e.str("memberId")] ?: "") + e.str("chunk")
                    "conclusion.output" -> live["__conclusion"] = (live["__conclusion"] ?: "") + e.str("chunk")
                    else -> needFull = true
                }
                since = r.long("seq", since)
                if (needFull) full()
                if (r.str("status") in TERMINAL && evs.isEmpty()) { if (group?.str("status") !in TERMINAL) full(); break }
                error = null
            } catch (e: Exception) { error = e.message }
        }
    }
    val g = group
    val running = g != null && g.str("status") !in TERMINAL
    ScreenScaffold(title.ifBlank { L.t("协作群", "Group") }, subtitle = g?.let { groupModeLabel(it.str("mode")) + " · " + groupStatusLabel(it.str("status")) },
        actions = {
            if (g != null) IconButton(onClick = { g.o("conclusion").str("output").let { out -> if (out.isNotBlank()) copyAiText(ctx, "group", out) else copyText(ctx, "group", g.str("goal")) }; toast(ctx, L.t("已复制结论", "Conclusion copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制结论", "Copy conclusion")) }
        },
        bottomBar = {
            if (running) Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
                Box(Modifier.navigationBarsPadding().padding(16.dp)) {
                    OutlinedButton(onClick = { confirmCancel = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Icon(Icons.Default.StopCircle, null); Spacer(Modifier.width(6.dp)); Text(L.t("取消这个群", "Cancel this group")) }
                }
            }
        }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (CompanionGate(h, L.t("协作群", "Groups"), listOf("agents"), onRetry = retry)) return@Box
            if (AgentsUpgradeGate(h, retry)) return@Box
            if (g == null) { if (error != null) ErrorBox(error!!) { retry() } else SkeletonList(); return@Box }
            GroupContent(g, live, error, onApprove = { itemId, allow ->
                scope.act(ctx, if (allow) L.t("已允许", "Allowed") else L.t("已拒绝", "Rejected")) { group = withContext(Dispatchers.IO) { h.client!!.approveGroup(id, itemId, allow) } }
            })
        }
    }
    // 新的待审批项：弹窗（与会话审批同样式）
    val pending = g?.objs("approvals")?.firstOrNull { it.str("status") == "pending" && it.str("id") != dismissedApproval }
    if (pending != null) AlertDialog(onDismissRequest = { dismissedApproval = pending.str("id") },
        icon = { Icon(Icons.Default.Shield, null) },
        title = { Text(L.t("${pending.str("name")} 想要动手", "${pending.str("name")} wants to make changes")) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(L.t("它先以只读方式给出了下面的方案。允许后会以可写权限执行；拒绝则只保留方案。", "It proposed the plan below (read-only). Allow to carry it out with write access; reject to keep just the plan."), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                SelectionContainer { Text(pending.str("summary"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        },
        confirmButton = { Button(onClick = { dismissedApproval = pending.str("id"); scope.act(ctx) { group = withContext(Dispatchers.IO) { h.client!!.approveGroup(id, pending.str("id"), true) } } }) { Text(L.t("允许", "Allow")) } },
        dismissButton = { TextButton(onClick = { dismissedApproval = pending.str("id"); scope.act(ctx) { group = withContext(Dispatchers.IO) { h.client!!.approveGroup(id, pending.str("id"), false) } } }) { Text(L.t("拒绝", "Reject")) } })
    if (confirmCancel) ConfirmDialog(L.t("取消这个群？", "Cancel this group?"), L.t("会停止所有成员正在跑的命令（整个进程组）。", "Stops every member's running command (whole process group)."), L.t("取消群", "Cancel group"), true, { confirmCancel = false }) {
        scope.act(ctx) { group = withContext(Dispatchers.IO) { h.client!!.cancelGroup(id) } }
    }
}

/** 群进度内容（无状态，截图测试也用）。 */
@Composable
fun GroupContent(g: JsonObject, live: Map<String, String>, error: String?, onApprove: (String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (error != null) InfoBanner(L.t("刷新失败：", "Refresh failed: ") + error, "warn")
        DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Text(g.str("goal"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(groupStatusLabel(g.str("status")), groupStatusOk(g.str("status")))
                Tag(groupModeLabel(g.str("mode")))
                groupPhaseLabel(g.str("phase")).takeIf { it.isNotBlank() && g.str("status") !in TERMINAL }?.let { Tag(it, MaterialTheme.colorScheme.primaryContainer) }
            }
            Spacer(Modifier.height(8.dp))
            IconStat(Icons.Default.FolderOpen, g.str("cwd"))
            IconStat(Icons.Default.Star, L.t("汇总：", "Lead: ") + g.str("leadName").ifBlank { g.str("leadAgentId") })
            if (g.str("error").isNotBlank()) Text(g.str("error"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        }
        g.o("plan")?.let { p ->
            DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L.t("拆分", "Plan"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    StatusChip(groupStatusLabel(p.str("status")), groupStatusOk(p.str("status")))
                }
                p.strs("tasks").forEachIndexed { i, t -> Text("${i + 1}. $t", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                if (p.str("error").isNotBlank()) Text(p.str("error"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        }
        val approvals = g.objs("approvals")
        g.objs("members").forEach { m -> MemberCard(m, live[m.str("id")], approvals.filter { it.str("memberId") == m.str("id") }, onApprove) }
        val c = g.o("conclusion")
        if (c != null) DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp), container = if (c.str("status") == "done") MaterialTheme.colorScheme.primaryContainer else null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
                Text(L.t("最终结论", "Conclusion"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusChip(groupStatusLabel(c.str("status")), groupStatusOk(c.str("status")))
            }
            val text = c.str("output").ifBlank { live["__conclusion"] ?: "" }
            Spacer(Modifier.height(8.dp))
            when {
                text.isNotBlank() -> { AiLabel(); Spacer(Modifier.height(6.dp)); AiSelection { SelectionContainer { MarkdownText(text) } }
                    TextButton(onClick = { copyAiText(ctx, "conclusion", text); toast(ctx, L.t("已复制", "Copied")) }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("复制结论", "Copy")) } }
                c.str("error").isNotBlank() -> Text(c.str("error"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                else -> Text(L.t("等成员都做完后由汇总者合成。", "The lead writes this once all members finish."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MemberCard(m: JsonObject, live: String?, approvals: List<JsonObject>, onApprove: (String, Boolean) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val status = m.str("status")
    val out = m.str("output").ifBlank { live ?: "" }
    DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentIcon(m.str("agentId"), m.str("type"), 36); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.str("name"), style = MaterialTheme.typography.titleSmall)
                val extra = buildList {
                    add(permLabel(m.str("permission")))
                    if (m.str("phase") == "plan" && status == "running") add(L.t("出方案中", "Planning"))
                    if (m.str("phase") == "apply" && status == "running") add(L.t("执行中", "Applying"))
                    when (m.str("approval")) { "allowed" -> add(L.t("已允许", "Allowed")); "denied" -> add(L.t("已拒绝 · 只保留方案", "Rejected · plan only")); "expired" -> add(L.t("审批超时 · 只保留方案", "Approval timed out")) }
                    if (m.long("ms") > 0) add("%.0f s".format(m.long("ms") / 1000.0))
                }
                Text(extra.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (status == "running") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else StatusChip(groupStatusLabel(status), groupStatusOk(status))
        }
        if (m.str("task").isNotBlank()) Text(L.t("分到：", "Part: ") + m.str("task"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        approvals.filter { it.str("status") == "pending" }.forEach { a ->
            Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.warnContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(L.t("等你审批：它想按下面的方案改文件 / 执行命令", "Needs your approval to apply this plan"), style = MaterialTheme.typography.labelLarge, color = com.qdmz.dsh.ui.theme.DshColors.semantic.onWarnContainer)
                    Text(a.str("summary").take(600), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 10, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 6.dp))
                    Row {
                        Button(onClick = { onApprove(a.str("id"), true) }, shape = RoundedCornerShape(50)) { Text(L.t("允许", "Allow")) }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { onApprove(a.str("id"), false) }, shape = RoundedCornerShape(50)) { Text(L.t("拒绝", "Reject")) }
                    }
                }
            }
        }
        val awaiting = approvals.any { it.str("status") == "pending" }
        if (!awaiting && (out.isNotBlank() || m.str("error").isNotBlank())) {
            val lines = out.trimEnd().lines()
            val text = if (expanded || lines.size <= 8) out.trimEnd() else lines.takeLast(8).joinToString("\n")
            Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    if (text.isNotBlank()) { AiLabel(); Spacer(Modifier.height(4.dp)); AiSelection { SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) } } }
                    if (m.str("error").isNotBlank()) Text(m.str("error"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (m.bool("truncated")) Text(L.t("（输出已截断）", "(output truncated)"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            if (lines.size > 8) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) L.t("收起", "Collapse") else L.t("展开全部（${lines.size} 行）", "Show all (${lines.size} lines)")) }
        } else if (status == "queued" || status == "running") Text(L.t("等待输出…", "Waiting for output…"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 8.dp))
    }
}
