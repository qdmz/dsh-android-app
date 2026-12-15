package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacesScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.workspaces(fresh = true).objs("items") }
    var picking by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<JsonObject?>(null) }
    var renameFor by remember { mutableStateOf<JsonObject?>(null) }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    ScreenScaffold(L.t("工作区与文件", "Workspaces & files"), navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { Nav.push(Route.Files(null, null, "浏览电脑")) }) { Icon(Icons.Default.Computer, "浏览电脑") }
            IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
        fab = { ExtendedFloatingActionButton(onClick = { picking = true }, icon = { Icon(Icons.Default.CreateNewFolder, null) }, text = { Text(L.t("添加工作区", "Add workspace")) }) },
    ) { pad ->
        LoadView(loader, Modifier.padding(pad)) { items ->
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                if (items.isEmpty()) item { EmptyBox("还没有工作区：点右下角选一个电脑上的项目目录") }
                items(items, key = { it.str("workspaceId") }) { w ->
                    val git = w.o("git")
                    ListItem(
                        modifier = Modifier.clickable { menuFor = w },
                        leadingContent = { Icon(if (git.bool("isRepo")) Icons.Default.Source else Icons.Default.Folder, null) },
                        headlineContent = { Text(w.str("title").ifBlank { w.str("path").substringAfterLast('/') }) },
                        supportingContent = {
                            Column {
                                Text(w.str("path"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                if (git.bool("isRepo")) Text("⎇ " + git.str("branch").ifBlank { "（游离）" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        },
                    )
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
    menuFor?.let { w ->
        val id = w.str("workspaceId"); val path = w.str("path")
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(w.str("title").ifBlank { path }, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            @Composable fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
                ListItem(headlineContent = { Text(label) }, leadingContent = { Icon(icon, null) }, modifier = Modifier.clickable { menuFor = null; onClick() })
            item("在这里新建会话", Icons.Default.AddComment) {
                scope.act(ctx) { val sid = api.newSession(path).str("sessionId"); AppState.store.defaultCwd = path; if (sid.isNotEmpty()) Nav.push(Route.Chat(sid, "新会话")) }
            }
            item("浏览文件", Icons.Default.FolderOpen) { Nav.push(Route.Files(path, null, w.str("title").ifBlank { "文件" })) }
            if (w.o("git").bool("isRepo")) item("Git 管理", Icons.Default.Source) { Nav.push(Route.Git(id, w.o("git").strOrNull("root"), w.str("title").ifBlank { "Git" })) }
            item("重命名", Icons.Default.Edit) { renameFor = w }
            item("暂停 / 恢复插件写入此项目", Icons.Default.PauseCircle) {
                scope.act(ctx) {
                    val cur = api.projectWrites(path).bool("paused")
                    api.setProjectWrites(path, !cur)
                    toast(ctx, if (!cur) "已暂停插件对该项目的写入" else "已恢复写入")
                }
            }
            item("移除工作区（保留目录与会话）", Icons.Default.Delete) { deleteFor = w }
            Spacer(Modifier.height(24.dp))
        }
    }
    renameFor?.let { w -> InputDialog("重命名工作区", w.str("title"), onDismiss = { renameFor = null }) { t ->
        if (t.isNotBlank()) scope.act(ctx, "已重命名", { loader.reload() }) { api.renameWorkspace(w.str("workspaceId"), t.trim()) }
    } }
    deleteFor?.let { w -> ConfirmDialog("移除工作区", "只删除登记，电脑上的目录与会话日志都保留。", "移除", true, { deleteFor = null }) {
        scope.act(ctx, "已移除", { loader.reload() }) { api.deleteWorkspace(w.str("workspaceId")) }
    } }
    if (picking) DirectoryPicker(title = L.t("选择项目目录", "Choose project folder"), onDismiss = { picking = false }) { path ->
        scope.act(ctx, "已添加工作区", { loader.reload() }) { api.createWorkspace(path) }
    }
}

/** 电脑目录选择器（/directory/list，路径走 X-Dsh-Params 加密）。 */
@Composable
fun DirectoryPicker(title: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf<String?>(null) }
    val loader = rememberLoader(path) { api.listDirs(path).o("listing") ?: throw ApiError(0, "bad-response", "目录响应缺少 listing") }
    var mkdir by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(false) }
    var roots by remember { mutableStateOf<List<JsonObject>?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(min = 300.dp, max = 520.dp)) {
                val l = loader.state.data
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    l?.objs("crumbs")?.forEach { c ->
                        TextButton(onClick = { path = c.str("path") }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(c.str("name").ifBlank { "/" }) }
                        Text("/")
                    }
                }
                Row {
                    TextButton(onClick = { scope.act(ctx) { roots = api.roots().let { r -> r.objs("roots").ifEmpty { r.objs("items") } } } }) { Text("磁盘/根") }
                    TextButton(onClick = { path = l?.str("home") }) { Text("主目录") }
                    TextButton(onClick = { mkdir = true }) { Text(L.t("新建文件夹", "New folder")) }
                    FilterChip(showHidden, { showHidden = !showHidden }, label = { Text("隐藏项") })
                }
                roots?.let { rs ->
                    rs.forEach { r -> TextButton(onClick = { path = r.str("path"); roots = null }) { Text(r.str("name").ifBlank { r.str("path") }) } }
                }
                when {
                    loader.state.loading && l == null -> CircularProgressIndicator()
                    loader.state.error != null -> Text(loader.state.error!!, color = MaterialTheme.colorScheme.error)
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(l?.objs("entries")?.filter { it.str("kind") != "file" && (showHidden || !it.bool("hidden")) } ?: emptyList()) { e ->
                        Row(Modifier.fillMaxWidth().clickable { path = e.str("path") }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(e.str("name"))
                        }
                    }
                }
                if (l?.bool("truncated") == true) Text("目录过大，只显示了前一部分", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = { loader.state.data?.str("path")?.let { onDismiss(); onPick(it) } }, enabled = loader.state.data != null) { Text(L.t("选择此目录", "Choose this folder")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
    if (mkdir) InputDialog("新建文件夹", onDismiss = { mkdir = false }) { name ->
        val base = loader.state.data?.str("path") ?: return@InputDialog
        scope.act(ctx) { val p = api.createDirectory(base, name.trim()).str("path"); path = p.ifEmpty { base } ; loader.reload() }
    }
}
