package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LocalFilesScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = AppState.api

    var rootsTick by remember { mutableStateOf(0) }
    val roots = remember(rootsTick) { localRoots(ctx) }
    var stack by remember { mutableStateOf<List<LocalNode>>(emptyList()) }
    var children by remember { mutableStateOf<List<LocalNode>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var busyText by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<LocalNode?>(null) }
    var renameFor by remember { mutableStateOf<LocalNode?>(null) }
    var deleteFor by remember { mutableStateOf<LocalNode?>(null) }
    var removeRootFor by remember { mutableStateOf<LocalRoot?>(null) }
    var newDir by remember { mutableStateOf(false) }
    var newFile by remember { mutableStateOf(false) }
    var uploadFor by remember { mutableStateOf<LocalNode?>(null) }
    var downloadOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<LocalNode, String>?>(null) }
    var searchingRoot by remember { mutableStateOf<LocalNode?>(null) }

    val current = stack.lastOrNull()

    LaunchedEffect(current?.key, refreshTick) {
        val dir = current ?: return@LaunchedEffect
        loading = true; loadError = null
        try { children = listLocalChildren(ctx, dir) }
        catch (e: Exception) { children = emptyList(); loadError = e.userText() }
        loading = false
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                saveAuthorizedTree(ctx, uri)
                rootsTick++
                stack = listOf(localNodeForTree(ctx, uri))
                toast(ctx, LocalTexts.added)
            } catch (e: Exception) {
                toast(ctx, LocalTexts.addFailed + e.userText())
            }
        }
    }

    fun openFile(node: LocalNode) {
        if (node.size > 2 * 1024 * 1024) {
            toast(ctx, LocalTexts.tooLarge(formatBytes(node.size)))
            return
        }
        scope.launch {
            try {
                val bytes = readLocalBytes(ctx, node, 2 * 1024 * 1024)
                val text = decodeText(bytes)
                if (text == null) toast(ctx, L.t("二进制文件，不能当文本编辑", "Binary file — can't edit it as text"))
                else editing = node to text
            } catch (e: Exception) { toast(ctx, e.userText()) }
        }
    }

    searchingRoot?.let { root ->
        LocalCodeScreen(
            initialPath = root.file?.absolutePath,
            initialTreeUri = root.treeUri?.toString(),
            initialDocUri = root.uri?.toString(),
            onBack = { searchingRoot = null },
        )
        return
    }
    editing?.let { (node, text) ->
        LocalTextEditor(
            title = node.name, subtitle = node.displayPath, initialText = text,
            onBack = { editing = null },
            onSave = { newText ->
                writeLocalText(ctx, node, newText)
                refreshTick++
            },
        )
        return
    }

    BackHandlerCompat(enabled = stack.isNotEmpty()) { stack = stack.dropLast(1) }

    ScreenScaffold(
        title = current?.name ?: L.t("本地文件", "Local files"),
        subtitle = current?.displayPath ?: LocalTexts.filesSubtitle,
        navigationIcon = {
            if (stack.isEmpty()) DrawerButton()
            else IconButton(onClick = { stack = stack.dropLast(1) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("上一级", "Up one level"))
            }
        },
        actions = {
            if (current != null) {
                IconButton(onClick = { searchingRoot = current }) { Icon(Icons.Default.Search, L.t("在此目录搜代码", "Search code in this folder")) }
                IconButton(onClick = { refreshTick++ }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            }
            var m by remember { mutableStateOf(false) }
            IconButton(onClick = { m = true }) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(m, { m = false }) {
                DropdownMenuItem(
                    text = { Text(LocalTexts.addFolder) },
                    leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                    onClick = { m = false; treePicker.launch(null) },
                )
                if (current != null) {
                    DropdownMenuItem(
                        text = { Text(L.t("新建文本文件", "New text file")) },
                        leadingIcon = { Icon(Icons.Default.NoteAdd, null) },
                        onClick = { m = false; newFile = true },
                    )
                    DropdownMenuItem(
                        text = { Text(L.t("新建文件夹", "New folder")) },
                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) },
                        onClick = { m = false; newDir = true },
                    )
                    DropdownMenuItem(
                        text = { Text(L.t("从宿主下载到这里…", "Download from host to here…")) },
                        leadingIcon = { Icon(Icons.Default.CloudDownload, null) },
                        onClick = { m = false; downloadOpen = true },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (loading || busyText != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            busyText?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall) }
            if (stack.isNotEmpty()) Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { stack = emptyList() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(L.t("本地文件", "Local files"))
                }
                stack.forEachIndexed { i, node ->
                    Text("›")
                    TextButton(
                        onClick = { stack = stack.take(i + 1) },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            when {
                current == null -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    item { SectionHeader(L.t("位置", "Locations")) }
                    itemsIndexed(roots, key = { i, it -> "root-$i-${it.node.key}" }) { _, root ->
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                onClick = { stack = listOf(root.node) },
                                onLongClick = { if (root.removable) removeRootFor = root },
                            ),
                            leadingContent = {
                                Icon(if (root.removable) Icons.Default.FolderOpen else Icons.Default.Storage, null)
                            },
                            headlineContent = { Text(root.node.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    root.label + " · " + root.node.displayPath,
                                    style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = if (root.removable) ({
                                IconButton(onClick = { removeRootFor = root }) {
                                    Icon(Icons.Default.LinkOff, LocalTexts.removeIcon)
                                }
                            }) else null,
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                    item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            FilledTonalButton(onClick = { treePicker.launch(null) }) {
                                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(LocalTexts.addFolder)
                            }
                            Text(
                                LocalTexts.rootsNote,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
                loadError != null -> ErrorBox(loadError ?: "") { refreshTick++ }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (children.isEmpty() && !loading) item {
                        EmptyBox(L.t("空目录：可新建文本文件，或从宿主下载文件到这里", "Empty folder: create a text file, or download one from the host"))
                    }
                    itemsIndexed(children, key = { i, it -> "c-$i-${it.key}" }) { _, node ->
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                onClick = { if (node.isDir) stack = stack + node else openFile(node) },
                                onLongClick = { menuFor = node },
                            ),
                            leadingContent = {
                                Icon(if (node.isDir) Icons.Default.Folder else fileIcon(node.name), null)
                            },
                            headlineContent = { Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        if (node.isDir) L.t("文件夹", "Folder") else formatBytes(node.size).ifBlank { null },
                                        formatTime(node.modified).ifBlank { null },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            trailingContent = {
                                IconButton(onClick = { menuFor = node }) { Icon(Icons.Default.MoreVert, L.t("更多操作", "More actions")) }
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                }
            }
        }
    }

    menuFor?.let { node ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(node.name, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(node.displayPath, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            if (!node.isDir) ListItem(
                headlineContent = { Text(L.t("打开 / 编辑", "Open / edit")) },
                leadingContent = { Icon(Icons.Default.Edit, null) },
                modifier = Modifier.combinedClickable(onClick = { menuFor = null; openFile(node) }),
            )
            if (node.isDir) ListItem(
                headlineContent = { Text(L.t("在此目录搜代码", "Search code in this folder")) },
                leadingContent = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.combinedClickable(onClick = { menuFor = null; searchingRoot = node }),
            )
            if (!node.isDir) ListItem(
                headlineContent = { Text(L.t("上传到宿主工作区…", "Upload to a host workspace…")) },
                leadingContent = { Icon(Icons.Default.CloudUpload, null) },
                modifier = Modifier.combinedClickable(onClick = {
                    menuFor = null
                    if (api == null) toast(ctx, L.t("还没配对宿主，先配对一台 DSH 再上传", "No host paired yet — pair a DSH host first"))
                    else uploadFor = node
                }),
            )
            ListItem(
                headlineContent = { Text(L.t("重命名", "Rename")) },
                leadingContent = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                modifier = Modifier.combinedClickable(onClick = { menuFor = null; renameFor = node }),
            )
            ListItem(
                headlineContent = { Text(L.t("复制路径", "Copy path")) },
                leadingContent = { Icon(Icons.Default.ContentCopy, null) },
                modifier = Modifier.combinedClickable(onClick = {
                    menuFor = null
                    copyText(ctx, L.t("本地路径", "Local path"), node.displayPath)
                    toast(ctx, L.t("已复制路径", "Path copied"))
                }),
            )
            ListItem(
                headlineContent = { Text(L.t("删除", "Delete")) },
                leadingContent = { Icon(Icons.Default.Delete, null) },
                modifier = Modifier.combinedClickable(onClick = { menuFor = null; deleteFor = node }),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    renameFor?.let { node ->
        InputDialog(L.t("重命名", "Rename"), node.name, onDismiss = { renameFor = null }) { name ->
            if (name.isNotBlank() && name.trim() != node.name) scope.act(ctx, L.t("已重命名", "Renamed"), { refreshTick++ }) {
                renameLocalNode(ctx, node, name.trim())
            }
        }
    }
    deleteFor?.let { node ->
        ConfirmDialog(
            L.t("删除", "Delete"),
            if (node.isDir) L.t("删除文件夹「${node.name}」及里面全部内容？此操作不能撤销。",
                "Delete the folder \"${node.name}\" and everything inside? This can't be undone.")
            else L.t("删除「${node.name}」？此操作不能撤销。", "Delete \"${node.name}\"? This can't be undone."),
            L.t("删除", "Delete"), danger = true, onDismiss = { deleteFor = null },
        ) {
            scope.act(ctx, L.t("已删除", "Deleted"), { refreshTick++ }) { deleteLocalNode(ctx, node) }
        }
    }
    removeRootFor?.let { root ->
        ConfirmDialog(
            LocalTexts.removeTitle,
            LocalTexts.removeBody(root.node.name),
            LocalTexts.removeButton, danger = false, onDismiss = { removeRootFor = null },
        ) {
            root.node.treeUri?.let { removeAuthorizedTree(ctx, it) }
            rootsTick++
            if (stack.firstOrNull()?.key == root.node.key) stack = emptyList()
            toast(ctx, LocalTexts.removed)
        }
    }
    if (newDir && current != null) InputDialog(L.t("新建文件夹", "New folder"), onDismiss = { newDir = false }) { name ->
        if (name.isNotBlank()) scope.act(ctx, L.t("已创建", "Created"), { refreshTick++ }) {
            createLocalDir(ctx, current, name.trim())
        }
    }
    if (newFile && current != null) InputDialog(L.t("新建文本文件", "New text file"), label = L.t("文件名", "File name"), onDismiss = { newFile = false }) { name ->
        if (name.isNotBlank()) scope.act(ctx, L.t("已创建", "Created"), { refreshTick++ }) {
            val node = createLocalFile(ctx, current, name.trim(), "")
            editing = node to ""
        }
    }
    uploadFor?.let { node ->
        if (api != null) UploadToHostDialog(api, node, onDismiss = { uploadFor = null }) { destPath ->
            scope.launch {
                try {
                    val r = uploadLocalNode(ctx, api, node, destPath) { busyText = it }
                    toast(ctx, L.t("已上传到宿主：${r.str("path").ifBlank { destPath + "/" + node.name }}",
                        "Uploaded to host: ${r.str("path").ifBlank { destPath + "/" + node.name }}"))
                } catch (e: Exception) {
                    toast(ctx, L.t("上传失败：", "Upload failed: ") + e.userText())
                }
                busyText = null
            }
        }
    }
    if (downloadOpen && current != null) {
        if (api == null) {
            LaunchedEffect(Unit) {
                toast(ctx, L.t("还没配对宿主，先配对一台 DSH 再下载", "No host paired yet — pair a DSH host first"))
                downloadOpen = false
            }
        } else {
            DownloadFromHostDialog(api, current, onDismiss = { downloadOpen = false }) { hostPath ->
                scope.launch {
                    busyText = L.t("正在从宿主下载…", "Downloading from host…")
                    try {
                        val f = api.readFile(hostPath, null, 256 * 1024 * 1024)
                        val name = hostPath.substringAfterLast('/').ifBlank { "download" }
                        writeLocalFileInDir(ctx, current, name, f.bytes)
                        toast(ctx, L.t(
                            "已下载到本地：$name（${formatBytes(f.bytes.size.toLong())}${if (f.truncated) "，文件过大只下了一部分" else ""}）",
                            "Downloaded locally: $name (${formatBytes(f.bytes.size.toLong())}${if (f.truncated) ", truncated — file too large" else ""})",
                        ))
                        refreshTick++
                    } catch (e: Exception) {
                        toast(ctx, L.t("下载失败：", "Download failed: ") + e.userText())
                    }
                    busyText = null
                }
            }
        }
    }
}

/** 上传目标选择：选宿主工作区，文件落到工作区根目录（同名由宿主处理）。 */
@Composable
internal fun UploadToHostDialog(api: DshApi, node: LocalNode, onDismiss: () -> Unit, onUpload: (destPath: String) -> Unit) {
    val sel = rememberWorkspaceSelection(api)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("上传到宿主工作区", "Upload to a host workspace")) },
        text = {
            Column {
                Text(
                    L.t("「${node.name}」（${formatBytes(node.size)}）会上传到所选工作区的根目录。",
                        "\"${node.name}\" (${formatBytes(node.size)}) will be uploaded to the root of the chosen workspace."),
                    style = MaterialTheme.typography.bodySmall,
                )
                WorkspacePicker(sel)
                if (sel.currentPath.isNotBlank()) Text(
                    sel.currentPath, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onUpload(sel.currentPath) },
                enabled = sel.currentPath.isNotBlank(),
            ) { Text(L.t("上传", "Upload")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

/** 从宿主下载：填宿主文件路径（绝对，或相对所选工作区），写进当前本地目录。 */
@Composable
private fun DownloadFromHostDialog(api: DshApi, dir: LocalNode, onDismiss: () -> Unit, onDownload: (hostPath: String) -> Unit) {
    val sel = rememberWorkspaceSelection(api)
    var path by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("从宿主下载到本地", "Download from host")) },
        text = {
            Column {
                Text(
                    L.t("文件会写进当前目录「${dir.name}」，同名文件会被覆盖。",
                        "The file will be written into the current folder \"${dir.name}\"; a same-named file will be overwritten."),
                    style = MaterialTheme.typography.bodySmall,
                )
                WorkspacePicker(sel)
                OutlinedTextField(
                    value = path, onValueChange = { path = it; error = null },
                    label = { Text(L.t("宿主文件路径", "Host file path")) },
                    placeholder = { Text(L.t("如：dist/app.apk 或 /home/you/dist/app.apk", "e.g. dist/app.apk or /home/you/dist/app.apk"), fontFamily = FontFamily.Monospace) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    L.t("相对路径按所选工作区解析；绝对路径直接用。路径可在宿主「工作区与文件」里看。",
                        "Relative paths resolve against the chosen workspace; absolute paths are used as-is. Find paths under Workspaces & files."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val p = path.trim()
                val abs = when {
                    p.isEmpty() -> null
                    p.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(p) -> p
                    sel.currentPath.isNotBlank() -> sel.currentPath.trimEnd('/', '\\') + "/" + p.trimStart('/', '\\')
                    else -> null
                }
                if (abs == null) error = L.t("先填路径；相对路径还要先选工作区", "Enter a path; relative paths also need a workspace")
                else { onDismiss(); onDownload(abs) }
            }) { Text(L.t("下载", "Download")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

/** 本地文本编辑器：等宽编辑、保存回原文件、未保存离开先确认。本地文件与本地代码共用。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalTextEditor(
    title: String,
    subtitle: String,
    initialText: String,
    onBack: () -> Unit,
    onSave: suspend (String) -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(title, initialText) { mutableStateOf(initialText) }
    var savedText by remember(title, initialText) { mutableStateOf(initialText) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val dirty = text != savedText

    BackHandlerCompat(enabled = true) { if (dirty) confirmDiscard = true else onBack() }

    ScreenScaffold(
        title = title,
        subtitle = subtitle,
        navigationIcon = {
            IconButton(onClick = { if (dirty) confirmDiscard = true else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back"))
            }
        },
        actions = {
            extraActions()
            IconButton(
                onClick = {
                    if (saving) return@IconButton
                    saving = true
                    scope.launch {
                        try {
                            onSave(text)
                            savedText = text
                            toast(ctx, L.t("已保存", "Saved"))
                        } catch (e: Exception) {
                            toast(ctx, L.t("保存失败：", "Save failed: ") + e.userText())
                        }
                        saving = false
                    }
                },
                enabled = dirty && !saving,
            ) { Icon(Icons.Default.Save, L.t("保存", "Save")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    L.t("${text.count { it == '\n' } + 1} 行 · ${formatBytes(text.toByteArray(Charsets.UTF_8).size.toLong())}",
                        "${text.count { it == '\n' } + 1} lines · ${formatBytes(text.toByteArray(Charsets.UTF_8).size.toLong())}"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (dirty) Tag(L.t("未保存", "Unsaved"), MaterialTheme.colorScheme.errorContainer)
                if (saving) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(16.dp)) }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    if (confirmDiscard) ConfirmDialog(
        L.t("放弃未保存的修改？", "Discard unsaved changes?"),
        L.t("这个文件有还没保存的修改，离开后就没了。", "This file has unsaved changes that will be lost if you leave."),
        L.t("放弃", "Discard"), danger = true, onDismiss = { confirmDiscard = false },
    ) { onBack() }
}
