package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 工作区快照（v1.1.13，一期第 1 项）：抽屉「快照」顶层页，进页选工作区；
 * 也可从工作区菜单直达某个工作区。快照存在宿主影子 git 仓库，不碰工作区自己的 .git，
 * 非 git 工作区也能用。旧宿主没有快照接口时 404 降级提示升级，不崩。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnapshotsScreen(r: Route.Snapshots) {
    val api = AppState.api ?: return
    val snap = remember(api) { com.qdmz.dsh.data.SnapshotsClient(api) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspaces = rememberLoader { api.workspaces().objs("items") }
    var ws by remember { mutableStateOf(r.workspaceId) }
    var wsMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var restoreFor by remember { mutableStateOf<JsonObject?>(null) }
    var diffFor by remember { mutableStateOf<JsonObject?>(null) }
    var editingRetention by remember { mutableStateOf(false) }

    val items = remember(workspaces.state.data) { workspaces.state.data ?: emptyList() }
    LaunchedEffect(items) {
        if (ws == null && items.isNotEmpty()) ws = items.first().str("workspaceId")
    }
    val current = items.firstOrNull { it.str("workspaceId") == ws }
    val loader = rememberLoader(ws) {
        val id = ws
        if (id.isNullOrBlank()) jsonOf() else snap.list(id)
    }
    val oldHost = (loader.state.cause as? ApiError)?.isOldHostFeature == true
    // 快照走宿主原生 /snapshots/* 路由：工作区列表能拉到（配对凭据有效）但快照
    // 单独 401 时，多半是宿主每日升级覆盖了 profile 插件副本、快照路由/权限登记
    // 丢失，不是手机配对失效——不要误报「设备凭据失效」让用户重新配对
    // （2026-12-26 真机反馈；2026-12-25 Demo3 已实踩同因 401）
    val snapshot401 = (loader.state.cause as? ApiError)?.httpStatus == 401 && items.isNotEmpty()
    val data = loader.state.data
    val snapshots = data?.objs("snapshots") ?: emptyList()
    val config = data?.o("config")
    val autoSnapshot = config?.boolOrNull("autoSnapshot") ?: true
    val retention = config?.int("retention", 20)?.takeIf { it > 0 } ?: 20

    fun act(okText: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block(); okText?.let { toast(ctx, it) }; loader.reload(true) }
            catch (e: Exception) { toast(ctx, e.userText()) }
            busy = false
        }
    }

    ScreenScaffold(
        title = L.t("快照", "Snapshots"),
        subtitle = current?.let { it.str("title").ifBlank { it.str("path").substringAfterLast('/') } }
            ?: r.title.ifBlank { null },
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { workspaces.reload(); loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
        fab = {
            if (!ws.isNullOrBlank() && !oldHost) ExtendedFloatingActionButton(
                onClick = { if (!busy) creating = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(L.t("打快照", "Snapshot now")) },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (busy || loader.state.loading && data != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            // 工作区选择（抽屉进来时必选；菜单直达时也可切换）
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
                            onClick = { wsMenu = false; ws = w.str("workspaceId") },
                        )
                    }
                }
            }
            workspaces.state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
            when {
                snapshot401 -> EmptyBox(
                    L.t("宿主拒绝了快照请求（401），但工作区列表正常，说明手机配对没失效。多半是宿主升级覆盖了移动插件的快照补丁 / 权限登记：在服务器上更新 dsh-mobile-plugin 并重启 DSH（或重打快照补丁）后点右上角刷新。不要重新扫码配对。",
                        "The host refused the snapshot request (401) while the workspace list works, so phone pairing is still valid. A host upgrade likely overwrote the mobile plugin's snapshot patch / permission registration: update dsh-mobile-plugin on the server and restart DSH (or re-apply the snapshot patch), then tap refresh. Do not re-pair."),
                    Icons.Default.History, L.t("快照接口被宿主拒绝", "Snapshot endpoint refused by host"),
                )
                oldHost -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    EmptyBox(
                        L.t("这台宿主还没有快照接口：官方移动插件 dsh-mobile-plugin 不带快照，需在电脑上装独立扩展 dsh-mobile-devtools（${Onboarding.DEVTOOLS_VERSION}+，装进 DSH 实际运行的 profile 并重启 DSH）。装好后点「重新检测」，快照、回滚与 Git 拉取都会自动改走扩展。",
                            "This host has no snapshot endpoints yet: the official mobile plugin dsh-mobile-plugin doesn't include snapshots. Install the standalone extension dsh-mobile-devtools (${Onboarding.DEVTOOLS_VERSION}+) into the profile DSH actually runs and restart DSH, then tap Check again — snapshots, rollback and Git pull switch to the extension automatically."),
                        Icons.Default.History, L.t("宿主没有快照接口", "No snapshot endpoints on host"),
                        action = {
                            FilledTonalButton(onClick = { workspaces.reload(); loader.reload() }) {
                                Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                                Text(L.t("装好了，重新检测", "Installed — check again"))
                            }
                        },
                    )
                    Box(Modifier.padding(horizontal = 16.dp)) { CompanionCmdBox(ctx, Onboarding.devtoolsInstall()) }
                }
                ws.isNullOrBlank() -> EmptyBox(
                    if (items.isEmpty() && !workspaces.state.loading) L.t("还没有工作区：先到「工作区与文件」添加一个项目目录", "No workspaces yet: add a project folder under Workspaces & files first")
                    else L.t("选一个工作区看它的快照", "Pick a workspace to see its snapshots"),
                    Icons.Default.History,
                )
                data == null && loader.state.loading -> SkeletonList()
                data == null -> ErrorBox(loader.state.error ?: "", loader.state.cause) { loader.reload() }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item {
                        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                ListItem(
                                    colors = cardListItemColors(),
                                    headlineContent = { Text(L.t("自动快照", "Automatic snapshots")) },
                                    supportingContent = { Text(L.t("从手机发送消息前自动打点；内容没变则跳过。桌面端直接发起的轮次不覆盖。", "Taken automatically before a message is sent from the phone; skipped when nothing changed. Turns started on the desktop aren't covered."), style = MaterialTheme.typography.labelSmall) },
                                    trailingContent = {
                                        Switch(autoSnapshot, onCheckedChange = { v ->
                                            act(if (v) L.t("自动快照已开", "Automatic snapshots on") else L.t("自动快照已关", "Automatic snapshots off")) {
                                                snap.config(ws!!, autoSnapshot = v)
                                            }
                                        }, enabled = !busy)
                                    },
                                )
                                RowDivider()
                                ListItem(
                                    modifier = Modifier.clickable(enabled = !busy) { editingRetention = true },
                                    colors = cardListItemColors(),
                                    headlineContent = { Text(L.t("自动快照保留数", "Automatic snapshots to keep")) },
                                    supportingContent = { Text(L.t("超限删最旧的自动快照；手动快照永不自动删。点按修改（1–200）。", "Oldest automatic snapshots beyond this are deleted; manual snapshots are never auto-deleted. Tap to change (1–200)."), style = MaterialTheme.typography.labelSmall) },
                                    trailingContent = { Text("$retention", style = MaterialTheme.typography.titleMedium) },
                                )
                            }
                        }
                    }
                    item { SectionHeader(L.t("快照（${snapshots.size}，新→旧）", "Snapshots (${snapshots.size}, newest first)")) }
                    if (snapshots.isEmpty()) item {
                        EmptyBox(L.t("这个工作区还没有快照：点右下角「打快照」，或开自动快照后从手机发一条消息", "No snapshots for this workspace yet: tap Snapshot now, or send a message from the phone with automatic snapshots on"), Icons.Default.History)
                    }
                    itemsIndexed(snapshots, key = { i, it -> "s-$i-${it.str("id")}" }) { _, s ->
                        ListItem(
                            modifier = Modifier.clickable { diffFor = s },
                            leadingContent = { Icon(Icons.Default.History, null) },
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.str("label").ifBlank { L.t("（无标签）", "(no label)") }, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(6.dp))
                                    Tag(if (s.bool("auto")) L.t("自动", "Auto") else L.t("手动", "Manual"))
                                }
                            },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        formatTime(isoToMs(s.str("createdAt"))).ifBlank { s.str("createdAt") }.ifBlank { null },
                                        L.t("${s.int("fileCount")} 个文件", "${s.int("fileCount")} files"),
                                        s.str("id").ifBlank { null },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { diffFor = s }) { Icon(Icons.Default.Code, L.t("对比当前工作区", "Diff against current workspace")) }
                                    IconButton(onClick = { restoreFor = s }, enabled = !busy) { Icon(Icons.Default.Undo, L.t("回滚到这个快照", "Roll back to this snapshot")) }
                                }
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                }
            }
        }
    }

    if (creating) InputDialog(
        L.t("打快照", "Take a snapshot"), label = L.t("标签（可留空）", "Label (optional)"),
        confirm = L.t("打快照", "Snapshot"), onDismiss = { creating = false },
    ) { label ->
        act(L.t("快照已创建", "Snapshot created")) { snap.create(ws!!, label) }
    }
    if (editingRetention) InputDialog(
        L.t("自动快照保留数", "Automatic snapshots to keep"), initial = "$retention",
        label = L.t("保留数（1–200）", "Keep (1–200)"), number = true, onDismiss = { editingRetention = false },
    ) { text ->
        val n = text.trim().toIntOrNull()
        if (n == null || n !in 1..200) toast(ctx, L.t("保留数要是 1 到 200 的整数", "Keep count must be an integer from 1 to 200"))
        else act(L.t("保留数已改为 $n", "Keep count set to $n")) { snap.config(ws!!, retention = n) }
    }
    restoreFor?.let { s ->
        ConfirmDialog(
            L.t("回滚到这个快照？", "Roll back to this snapshot?"),
            L.t(
                "工作区会恢复成「${s.str("label").ifBlank { s.str("id").take(8) }}」（${formatTime(isoToMs(s.str("createdAt")))}）的样子：快照之后新增的文件会被删掉，改过的文件会还原。回滚前宿主会自动再打一个快照，误滚还能滚回来。被 .gitignore 排除的文件（如 node_modules）不受影响。",
                "The workspace will be restored to \"${s.str("label").ifBlank { s.str("id").take(8) }}\" (${formatTime(isoToMs(s.str("createdAt")))}): files added since will be deleted and changed files reverted. The host takes an automatic snapshot first, so a mistaken rollback can itself be rolled back. Files excluded by .gitignore (e.g. node_modules) are untouched.",
            ),
            L.t("回滚", "Roll back"), danger = true, onDismiss = { restoreFor = null },
        ) {
            act(L.t("已回滚（回滚前快照已自动保存）", "Rolled back (a pre-rollback snapshot was saved automatically)")) {
                snap.restore(ws!!, s.str("id"))
            }
        }
    }
    diffFor?.let { s -> SnapshotDiffSheet(api, ws!!, s) { diffFor = null } }
}

/** 快照 → 当前工作区的文件清单；点文件看行级 diff（宿主回的 unified diff 文本）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnapshotDiffSheet(api: DshApi, ws: String, snapshot: JsonObject, onDismiss: () -> Unit) {
    val id = snapshot.str("id")
    val loader = rememberLoader(ws, id) { com.qdmz.dsh.data.SnapshotsClient(api).diff(ws, id) }
    var fileFor by remember { mutableStateOf<JsonObject?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 680.dp)) {
            Text(snapshot.str("label").ifBlank { id }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
            Text(
                L.t("与当前工作区的差异（快照 → 现在）· ${formatTime(isoToMs(snapshot.str("createdAt")))}", "Differences from the current workspace (snapshot → now) · ${formatTime(isoToMs(snapshot.str("createdAt")))}"),
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val d = loader.state.data
            when {
                d == null && loader.state.loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                d == null -> Text(loader.state.error ?: "", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                d.objs("files").isEmpty() -> EmptyBox(L.t("当前工作区与这个快照完全一致，没有差异", "The current workspace matches this snapshot exactly"))
                else -> LazyColumn {
                    itemsIndexed(d.objs("files"), key = { i, it -> "f-$i-${it.str("path")}" }) { _, f ->
                        val status = f.str("status")
                        ListItem(
                            modifier = Modifier.clickable { fileFor = f },
                            leadingContent = {
                                Text(
                                    when (status) { "added" -> "A"; "deleted" -> "D"; "renamed" -> "R"; else -> "M" },
                                    fontFamily = FontFamily.Monospace,
                                    color = when (status) { "added" -> DshColors.add; "deleted" -> DshColors.del; else -> DshColors.warn },
                                )
                            },
                            headlineContent = { Text(f.str("path").substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    f.str("path") + " · " + when (status) {
                                        "added" -> L.t("快照后新增", "added since snapshot")
                                        "deleted" -> L.t("快照后删除", "deleted since snapshot")
                                        "renamed" -> L.t("重命名", "renamed")
                                        else -> L.t("已修改", "modified")
                                    } + " · +${f.int("additions")} −${f.int("deletions")}",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    fileFor?.let { f -> SnapshotFileDiffSheet(api, ws, id, f.str("path")) { fileFor = null } }
}

/** 单文件行级 diff：宿主回 unified diff 文本，逐行按 +/-/@@ 上色。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnapshotFileDiffSheet(api: DshApi, ws: String, id: String, path: String, onDismiss: () -> Unit) {
    val loader = rememberLoader(ws, id, path) { com.qdmz.dsh.data.SnapshotsClient(api).diff(ws, id, path) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 680.dp).padding(horizontal = 8.dp)) {
            Text(path, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(8.dp))
            val d = loader.state.data
            when {
                d == null && loader.state.loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                d == null -> Text(loader.state.error ?: "", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                d.str("diff").isBlank() -> Text(L.t("没有可显示的行级差异（可能是二进制文件）", "No line diff to show (possibly a binary file)"), Modifier.padding(16.dp))
                else -> {
                    if (d.bool("truncated")) Text(L.t("差异过大，已截断显示", "Diff too large, truncated"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp))
                    val lines = remember(d) {
                        d.str("diff").lines().map { line ->
                            when {
                                line.startsWith("@@") -> DiffLine('@', line)
                                line.startsWith("+") && !line.startsWith("+++") -> DiffLine('+', line.drop(1))
                                line.startsWith("-") && !line.startsWith("---") -> DiffLine('-', line.drop(1))
                                line.startsWith("diff --git") || line.startsWith("index ") ||
                                    line.startsWith("---") || line.startsWith("+++") ||
                                    line.startsWith("new file") || line.startsWith("deleted file") ||
                                    line.startsWith("rename ") || line.startsWith("similarity ") ||
                                    line.startsWith("Binary files") -> DiffLine('@', line)
                                else -> DiffLine(' ', line.removePrefix(" "))
                            }
                        }
                    }
                    Column(Modifier.verticalScroll(rememberScrollState())) { DiffLines(lines) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
