package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(r: Route.Files) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf(r.path) }
    var foldersOnly by remember { mutableStateOf(false) }
    val loader = rememberLoader(path) {
        try { foldersOnly = false; api.listing(path).o("listing")!! }
        catch (e: ApiError) {
            // /directory/listing 只放行工作区与会话项目目录；其它位置退回只看文件夹的 /directory/list
            foldersOnly = true
            api.listDirs(path).o("listing") ?: throw e
        }
    }
    var showHidden by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<JsonObject?>(null) }
    var renameFor by remember { mutableStateOf<JsonObject?>(null) }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    var newFile by remember { mutableStateOf(false) }
    var newDir by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf<String?>(null) }
    val cur = loader.state.data?.str("path") ?: path ?: ""
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        scope.launch {
            for (u in uris) try {
                val (name, size) = queryName(ctx, u)
                val bytes = ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }
                api.upload(name, bytes.size.toLong(), { off, len -> bytes.copyOfRange(off.toInt(), off.toInt() + len) }, cur, r.sessionId) {
                    uploading = L.t("上传 $name ${formatBytes(it)}/${formatBytes(if (size > 0) size else bytes.size.toLong())}", "Uploading $name ${formatBytes(it)}/${formatBytes(if (size > 0) size else bytes.size.toLong())}")
                }
                toast(ctx, L.t("已上传 $name", "Uploaded $name"))
            } catch (e: Exception) { toast(ctx, L.t("上传失败：", "Upload failed: ") + e.userText()) }
            uploading = null
            loader.reload(true)
        }
    }
    BackHandlerCompat(enabled = path != r.path && (loader.state.data?.objs("crumbs")?.size ?: 0) > 1) {
        val crumbs = loader.state.data?.objs("crumbs") ?: emptyList()
        path = crumbs.getOrNull(crumbs.size - 2)?.str("path")
    }
    ScreenScaffold(r.title, cur,
        actions = {
            IconButton(onClick = { showHidden = !showHidden }) { Icon(if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff, L.t("隐藏文件", "Hidden files")) }
            var m by remember { mutableStateOf(false) }
            IconButton(onClick = { m = true }) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(m, { m = false }) {
                DropdownMenuItem(text = { Text(L.t("上传文件到这里", "Upload a file here")) }, leadingIcon = { Icon(Icons.Default.Upload, null) }, onClick = { m = false; pick.launch(arrayOf("*/*")) })
                DropdownMenuItem(text = { Text(L.t("新建文本文件", "New text file")) }, leadingIcon = { Icon(Icons.Default.NoteAdd, null) }, onClick = { m = false; newFile = true })
                DropdownMenuItem(text = { Text(L.t("新建文件夹", "New folder")) }, leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) }, onClick = { m = false; newDir = true })
                DropdownMenuItem(text = { Text(L.t("添加为工作区", "Add as workspace")) }, leadingIcon = { Icon(Icons.Default.Bookmark, null) }, onClick = { m = false; scope.act(ctx, L.t("已添加工作区", "Workspace added")) { api.createWorkspace(cur) } })
                DropdownMenuItem(text = { Text(L.t("在这里新建会话", "New session here")) }, leadingIcon = { Icon(Icons.Default.AddComment, null) }, onClick = {
                    m = false; scope.act(ctx) { val sid = api.newSession(cur).str("sessionId"); if (sid.isNotEmpty()) Nav.push(Route.Chat(sid, L.t("新会话", "New session"))) }
                })
                DropdownMenuItem(text = { Text(L.t("收件箱（手机上传的文件）", "Inbox (files uploaded from phone)")) }, leadingIcon = { Icon(Icons.Default.Inbox, null) }, onClick = {
                    m = false; scope.act(ctx) { val root = api.inboxStatus().str("root"); if (root.isNotEmpty()) path = root }
                })
            }
        }) { pad ->
        Column(Modifier.padding(pad)) {
            uploading?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall) }
            val l = loader.state.data
            if (l != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                l.objs("crumbs").forEach { c ->
                    TextButton(onClick = { path = c.str("path") }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(c.str("name").ifBlank { "/" }) }
                    Text("›")
                }
            }
            if (foldersOnly) Text(L.t("此位置不在工作区 / 会话目录内，宿主只允许浏览文件夹。把它添加为工作区后即可查看文件。", "This location isn't inside a workspace / session folder; the host only allows browsing folders. Add it as a workspace to view files."), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LoadView(loader) { listing ->
                val entries = listing.objs("entries").filter { showHidden || !it.bool("hidden") }
                    .sortedWith(compareBy<JsonObject> { it.str("kind") == "file" }.thenBy { it.str("name").lowercase() })
                LazyColumn {
                    if (entries.isEmpty()) item { EmptyBox(L.t("空目录", "Empty folder")) }
                    items(entries, key = { it.str("path") }) { e ->
                        val isFile = e.str("kind") == "file"
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                onClick = { if (isFile) Nav.push(Route.FilePreview(e.str("path"), r.sessionId)) else path = e.str("path") },
                                onLongClick = { menuFor = e }),
                            leadingContent = { Icon(if (isFile) fileIcon(e.str("name")) else Icons.Default.Folder, null) },
                            headlineContent = { Text(e.str("name")) },
                            supportingContent = if (isFile) ({ Text(listOf(formatBytes(e.long("size", -1)), formatTime(e.long("modified"))).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall) }) else null,
                        )
                    }
                    if (listing.bool("truncated")) item { Text(L.t("目录过大，只显示了一部分", "Folder too large, showing part of it"), Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
    menuFor?.let { e ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Text(e.str("name"), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            ListItem(headlineContent = { Text(L.t("重命名", "Rename")) }, leadingContent = { Icon(Icons.Default.Edit, null) }, modifier = Modifier.combinedClickable(onClick = { menuFor = null; renameFor = e }))
            ListItem(headlineContent = { Text(L.t("删除", "Delete")) }, leadingContent = { Icon(Icons.Default.Delete, null) }, modifier = Modifier.combinedClickable(onClick = { menuFor = null; deleteFor = e }))
            if (e.str("kind") != "file") ListItem(headlineContent = { Text(L.t("添加为工作区", "Add as workspace")) }, leadingContent = { Icon(Icons.Default.Bookmark, null) },
                modifier = Modifier.combinedClickable(onClick = { menuFor = null; scope.act(ctx, L.t("已添加工作区", "Workspace added")) { api.createWorkspace(e.str("path")) } }))
            Spacer(Modifier.height(24.dp))
        }
    }
    renameFor?.let { e -> InputDialog(L.t("重命名", "Rename"), e.str("name"), onDismiss = { renameFor = null }) { n ->
        if (n.isNotBlank()) scope.act(ctx, L.t("已重命名", "Renamed"), { loader.reload(true) }) { api.fileRename(e.str("path"), n.trim(), r.sessionId) }
    } }
    deleteFor?.let { e -> ConfirmDialog(L.t("删除", "Delete"), L.t("删除「${e.str("name")}」？宿主会按自身策略处理（可能移入回收站）。", "Delete \"${e.str("name")}\"? The host handles it per its own policy (may move it to trash)."), L.t("删除", "Delete"), true, { deleteFor = null }) {
        scope.act(ctx, L.t("已删除", "Deleted"), { loader.reload(true) }) { api.fileDelete(e.str("path"), r.sessionId) }
    } }
    if (newDir) InputDialog(L.t("新建文件夹", "New folder"), onDismiss = { newDir = false }) { n -> scope.act(ctx, L.t("已创建", "Created"), { loader.reload(true) }) { api.createDirectory(cur, n.trim()) } }
    if (newFile) NewFileDialog(onDismiss = { newFile = false }) { name, content ->
        scope.act(ctx, L.t("已创建", "Created"), { loader.reload(true) }) { api.fileCreate(cur.trimEnd('/') + "/" + name.trim(), content, r.sessionId) }
    }
}

@Composable
private fun NewFileDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("新建文本文件", "New text file")) },
        text = { Column {
            OutlinedTextField(name, { name = it }, label = { Text(L.t("文件名", "File name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(content, { content = it }, label = { Text(L.t("内容", "Content")) }, minLines = 5, maxLines = 12, modifier = Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(onClick = { onDismiss(); onCreate(name, content) }, enabled = name.isNotBlank()) { Text(L.t("创建", "Create")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

fun fileIcon(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg" -> Icons.Default.Image
    "md", "txt", "log" -> Icons.Default.Description
    "zip", "gz", "tar", "7z", "rar" -> Icons.Default.FolderZip
    "pdf" -> Icons.Default.PictureAsPdf
    else -> Icons.Default.InsertDriveFile
}

@Composable
fun BackHandlerCompat(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

/** 只读预览：文本（代码高亮 / Markdown 渲染）、图片；其它类型可保存到手机。 */
@Composable
fun FilePreviewScreen(r: Route.FilePreview) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader(r.path) { api.readFile(r.path, r.sessionId, 4 * 1024 * 1024) }
    var rendered by remember { mutableStateOf(true) }
    val name = r.path.substringAfterLast('/')
    ScreenScaffold(name, r.path, actions = {
        if (name.endsWith(".md", true)) IconButton(onClick = { rendered = !rendered }) { Icon(if (rendered) Icons.Default.Code else Icons.Default.Article, L.t("切换渲染", "Toggle rendering")) }
        IconButton(onClick = {
            val d = loader.state.data ?: return@IconButton
            scope.act(ctx) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saveToDownloads(ctx, name, d.bytes, d.mediaType.ifBlank { "application/octet-stream" }) }; toast(ctx, L.t("已保存到 下载/DSH/$name", "Saved to Download/DSH/$name")) }
        }) { Icon(Icons.Default.Download, L.t("保存到手机", "Save to phone")) }
    }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { f ->
            val mt = f.mediaType.lowercase()
            val isImage = mt.startsWith("image/") || name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
                if (r.line > 0) Text(L.t("搜索定位：第 ${r.line} 行", "Search hit: line ${r.line}"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(listOf(f.mediaType, if (f.fileSize >= 0) formatBytes(f.fileSize) else "", if (f.truncated) L.t("仅预览前 ${formatBytes(f.bytes.size.toLong())}", "Previewing only the first ${formatBytes(f.bytes.size.toLong())}") else "")
                    .filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                if (isImage) {
                    coil.compose.AsyncImage(model = f.bytes, contentDescription = name, modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                } else {
                    val text = remember(f) { decodeText(f.bytes) }
                    if (text == null) Text(L.t("二进制文件，无法预览。可点右上角保存到手机。", "Binary file, can't preview. Tap the top-right button to save it to the phone."), Modifier.padding(16.dp))
                    else if (name.endsWith(".md", true) && rendered) MarkdownText(text)
                    else CodeBlock(text.take(400_000), Highlighter.langOf(name))
                }
            }
        }
    }
}

fun decodeText(b: ByteArray): String? {
    val sample = b.take(4096)
    if (sample.count { it == 0.toByte() } > 0) return null
    return String(b, Charsets.UTF_8)
}
