package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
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
import java.io.RandomAccessFile

/**
 * 本地文件页（三期）：浏览 App 沙盒目录（filesDir / externalFilesDir）与系统文件选择器
 * 授权的目录（OpenDocumentTree，持久化权限），文本文件可直接编辑保存；
 * 与宿主互传复用现有口径：上传走 DshApi.upload 分片上传到宿主工作区目录，
 * 下载走 DshApi.readFile 读宿主文件写进当前本地目录。
 * SAF 目录用框架 DocumentsContract 直接读，不新增依赖。
 */

/** 本地节点：沙盒文件（file 非空）或授权目录里的文档（uri + treeUri 非空）。 */
internal class LocalNode(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val file: File?,
    val uri: Uri?,
    val treeUri: Uri?,
) {
    val key: String get() = file?.absolutePath ?: uri?.toString() ?: name
    val displayPath: String get() = file?.absolutePath ?: uri?.toString() ?: name
}

internal class LocalRoot(val label: String, val node: LocalNode, val removable: Boolean)

internal fun localNodeForFile(f: File): LocalNode =
    LocalNode(f.name.ifBlank { f.absolutePath }, f.isDirectory, if (f.isFile) f.length() else -1, f.lastModified(), f, null, null)

internal fun localNodeForTree(ctx: Context, treeUri: Uri): LocalNode {
    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
    var name = treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null } ?: L.t("授权目录", "Authorized folder")
    try {
        ctx.contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
        }
    } catch (_: Exception) {}
    return LocalNode(name, true, -1, 0, null, docUri, treeUri)
}

private const val LOCAL_TREES_KEY = "localTreeUris"

/** 已授权并持久化的目录 Uri 清单（只保留系统仍持有权限的）。 */
internal fun authorizedTreeUris(ctx: Context): List<Uri> {
    val saved = ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)
        .getString(LOCAL_TREES_KEY, "").orEmpty()
        .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    val held = ctx.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
    return saved.filter { it in held }.map { Uri.parse(it) }
}

internal fun saveAuthorizedTree(ctx: Context, uri: Uri) {
    val prefs = ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)
    val cur = prefs.getString(LOCAL_TREES_KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }
    if (uri.toString() !in cur) prefs.edit().putString(LOCAL_TREES_KEY, (cur + uri.toString()).joinToString("\n")).apply()
}

internal fun removeAuthorizedTree(ctx: Context, uri: Uri) {
    val prefs = ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)
    val cur = prefs.getString(LOCAL_TREES_KEY, "").orEmpty().split('\n').filter { it.isNotBlank() && it != uri.toString() }
    prefs.edit().putString(LOCAL_TREES_KEY, cur.joinToString("\n")).apply()
    try {
        ctx.contentResolver.releasePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    } catch (_: Exception) {}
}

/** 本地根目录清单：沙盒两处 + 授权目录。 */
internal fun localRoots(ctx: Context): List<LocalRoot> {
    val out = mutableListOf<LocalRoot>()
    out += LocalRoot(L.t("应用文件（沙盒）", "App files (sandbox)"), localNodeForFile(ctx.filesDir), removable = false)
    ctx.getExternalFilesDir(null)?.let {
        out += LocalRoot(L.t("应用外部文件", "App external files"), localNodeForFile(it), removable = false)
    }
    authorizedTreeUris(ctx).forEach { uri ->
        val node = localNodeForTree(ctx, uri)
        out += LocalRoot(L.t("授权目录", "Authorized folder"), node, removable = true)
    }
    return out
}

/** 列子项（IO 线程）：沙盒走 File，授权目录走 DocumentsContract 查询。 */
internal suspend fun listLocalChildren(ctx: Context, node: LocalNode): List<LocalNode> = withContext(Dispatchers.IO) {
    val f = node.file
    if (f != null) {
        val kids = f.listFiles()?.toList().orEmpty()
        return@withContext kids.map { localNodeForFile(it) }
            .sortedWith(compareBy<LocalNode> { !it.isDir }.thenBy { it.name.lowercase() })
    }
    val treeUri = node.treeUri ?: return@withContext emptyList()
    val docUri = node.uri ?: return@withContext emptyList()
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getDocumentId(docUri))
    val cols = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )
    val out = mutableListOf<LocalNode>()
    ctx.contentResolver.query(childrenUri, cols, null, null, null)?.use { c ->
        while (c.moveToNext()) {
            val docId = c.getString(0) ?: continue
            val name = c.getString(1).orEmpty().ifBlank { docId.substringAfterLast('/') }
            val mime = c.getString(2).orEmpty()
            val size = if (c.isNull(3)) -1 else c.getLong(3)
            val modified = if (c.isNull(4)) 0 else c.getLong(4)
            out += LocalNode(
                name, mime == DocumentsContract.Document.MIME_TYPE_DIR, size, modified,
                null, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId), treeUri,
            )
        }
    }
    out.sortedWith(compareBy<LocalNode> { !it.isDir }.thenBy { it.name.lowercase() })
}

internal suspend fun readLocalBytes(ctx: Context, node: LocalNode, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
    val f = node.file
    if (f != null) {
        if (f.length() > maxBytes) throw IllegalStateException(
            L.t("文件 ${formatBytes(f.length())}，超过上限 ${formatBytes(maxBytes.toLong())}",
                "File is ${formatBytes(f.length())}, over the ${formatBytes(maxBytes.toLong())} limit"),
        )
        return@withContext f.readBytes()
    }
    val uri = node.uri ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
    ctx.contentResolver.openInputStream(uri)?.use { input ->
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(65536)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            if (buf.size() > maxBytes) throw IllegalStateException(
                L.t("文件超过上限 ${formatBytes(maxBytes.toLong())}", "File exceeds the ${formatBytes(maxBytes.toLong())} limit"),
            )
        }
        buf.toByteArray()
    } ?: throw IllegalStateException(L.t("打不开这个文件（授权可能已失效）", "Can't open this file (permission may have lapsed)"))
}

internal suspend fun writeLocalBytes(ctx: Context, node: LocalNode, bytes: ByteArray) {
    withContext(Dispatchers.IO) {
        val f = node.file
        if (f != null) {
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
            return@withContext
        }
        val uri = node.uri ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: throw IllegalStateException(L.t("写不进这个文件（授权可能只读或已失效）", "Can't write this file (permission may be read-only or lapsed)"))
    }
}

internal suspend fun writeLocalText(ctx: Context, node: LocalNode, text: String) =
    writeLocalBytes(ctx, node, text.toByteArray(Charsets.UTF_8))

/** 在目录里写一个文件（同名已存在则覆盖其内容），回新节点。 */
internal suspend fun writeLocalFileInDir(ctx: Context, dir: LocalNode, name: String, bytes: ByteArray): LocalNode {
    val existing = listLocalChildren(ctx, dir).firstOrNull { !it.isDir && it.name == name }
    if (existing != null) {
        writeLocalBytes(ctx, existing, bytes)
        return existing
    }
    val created = createLocalFile(ctx, dir, name, "")
    writeLocalBytes(ctx, created, bytes)
    return created
}

internal suspend fun createLocalDir(ctx: Context, parent: LocalNode, name: String): LocalNode = withContext(Dispatchers.IO) {
    val f = parent.file
    if (f != null) {
        val dir = File(f, name)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException(L.t("创建文件夹失败", "Couldn't create the folder"))
        return@withContext localNodeForFile(dir)
    }
    val parentUri = parent.uri ?: throw IllegalStateException(L.t("目录地址无效", "Invalid folder location"))
    val uri = DocumentsContract.createDocument(ctx.contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
        ?: throw IllegalStateException(L.t("创建文件夹失败（授权可能只读）", "Couldn't create the folder (permission may be read-only)"))
    LocalNode(name, true, -1, System.currentTimeMillis(), null, uri, parent.treeUri)
}

internal suspend fun createLocalFile(ctx: Context, parent: LocalNode, name: String, text: String): LocalNode = withContext(Dispatchers.IO) {
    val f = parent.file
    if (f != null) {
        val file = File(f, name)
        if (file.exists()) throw IllegalStateException(L.t("已有同名文件", "A file with that name already exists"))
        file.writeText(text)
        return@withContext localNodeForFile(file)
    }
    val parentUri = parent.uri ?: throw IllegalStateException(L.t("目录地址无效", "Invalid folder location"))
    val ext = name.substringAfterLast('.', "").lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "text/plain"
    val uri = DocumentsContract.createDocument(ctx.contentResolver, parentUri, mime, name)
        ?: throw IllegalStateException(L.t("创建文件失败（授权可能只读）", "Couldn't create the file (permission may be read-only)"))
    val node = LocalNode(name, false, text.length.toLong(), System.currentTimeMillis(), null, uri, parent.treeUri)
    if (text.isNotEmpty()) writeLocalText(ctx, node, text)
    node
}

internal suspend fun deleteLocalNode(ctx: Context, node: LocalNode) {
    withContext(Dispatchers.IO) {
        val f = node.file
        if (f != null) {
            val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
            if (!ok) throw IllegalStateException(L.t("删除失败", "Delete failed"))
            return@withContext
        }
        val uri = node.uri ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        if (!DocumentsContract.deleteDocument(ctx.contentResolver, uri)) {
            throw IllegalStateException(L.t("删除失败（授权可能只读）", "Delete failed (permission may be read-only)"))
        }
    }
}

internal suspend fun renameLocalNode(ctx: Context, node: LocalNode, newName: String) {
    withContext(Dispatchers.IO) {
        val f = node.file
        if (f != null) {
            val dest = File(f.parentFile, newName)
            if (dest.exists()) throw IllegalStateException(L.t("已有同名文件", "A file with that name already exists"))
            if (!f.renameTo(dest)) throw IllegalStateException(L.t("重命名失败", "Rename failed"))
            return@withContext
        }
        val uri = node.uri ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        DocumentsContract.renameDocument(ctx.contentResolver, uri, newName)
            ?: throw IllegalStateException(L.t("重命名失败（该目录可能不支持）", "Rename failed (this folder may not support it)"))
    }
}

/**
 * 上传本地文件到宿主目录（复用 DshApi.upload 分片上传，destPath 为宿主目录绝对路径）。
 * 沙盒文件直接随机读；授权目录文件先拷到缓存临时文件再传，传完删临时文件。
 */
internal suspend fun uploadLocalNode(
    ctx: Context, api: DshApi, node: LocalNode, destPath: String,
    onProgress: (String) -> Unit = {},
): JsonObject {
    var temp: File? = null
    try {
        val source: File = node.file ?: withContext(Dispatchers.IO) {
            val uri = node.uri ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
            val t = File(ctx.cacheDir, "upload-" + System.nanoTime() + "-" + node.name)
            ctx.contentResolver.openInputStream(uri)?.use { input -> t.outputStream().use { input.copyTo(it) } }
                ?: throw IllegalStateException(L.t("打不开这个文件（授权可能已失效）", "Can't open this file (permission may have lapsed)"))
            temp = t
            t
        }
        val size = source.length()
        val raf = RandomAccessFile(source, "r")
        try {
            return api.upload(node.name, size, { off, len ->
                synchronized(raf) {
                    raf.seek(off)
                    val buf = ByteArray(len)
                    var got = 0
                    while (got < len) {
                        val n = raf.read(buf, got, len - got)
                        if (n < 0) break
                        got += n
                    }
                    if (got == len) buf else buf.copyOf(got)
                }
            }, destPath, null) { done ->
                onProgress(L.t("上传 ${node.name} ${formatBytes(done)}/${formatBytes(size)}",
                    "Uploading ${node.name} ${formatBytes(done)}/${formatBytes(size)}"))
            }
        } finally {
            raf.close()
        }
    } finally {
        temp?.delete()
    }
}

internal fun isProbablyTextName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in setOf(
        "txt", "md", "markdown", "json", "json5", "xml", "html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx",
        "kt", "kts", "java", "py", "sh", "bash", "zsh", "yml", "yaml", "toml", "ini", "conf", "cfg", "properties",
        "gradle", "gitignore", "log", "csv", "sql", "go", "rs", "c", "h", "cpp", "hpp", "rb", "php", "swift",
    ) || name in setOf("Dockerfile", "Makefile", "README", "LICENSE")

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
                toast(ctx, L.t("目录已授权，下次进来还在", "Folder authorized; it'll still be here next time"))
            } catch (e: Exception) {
                toast(ctx, L.t("授权失败：", "Authorization failed: ") + e.userText())
            }
        }
    }

    fun openFile(node: LocalNode) {
        if (node.size > 2 * 1024 * 1024) {
            toast(ctx, L.t("文件 ${formatBytes(node.size)} 太大，不在手机上直接编辑；可上传到宿主处理。",
                "This file is ${formatBytes(node.size)} — too large to edit on the phone; upload it to the host instead."))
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
        subtitle = current?.displayPath ?: L.t("手机上的文件（沙盒 + 授权目录）", "Files on this phone (sandbox + authorized folders)"),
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
                    text = { Text(L.t("授权一个目录…", "Authorize a folder…")) },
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
                                    Icon(Icons.Default.LinkOff, L.t("取消授权", "Revoke authorization"))
                                }
                            }) else null,
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                    item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            FilledTonalButton(onClick = { treePicker.launch(null) }) {
                                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(L.t("授权一个目录…", "Authorize a folder…"))
                            }
                            Text(
                                L.t("授权走系统文件选择器，权限会持久保存，下次进来还在；长按授权目录可取消。沙盒目录是 App 自己的空间，卸载 App 会一起删。",
                                    "Authorization uses the system file picker and persists across visits; long-press an authorized folder to revoke. Sandbox folders belong to the app and are deleted on uninstall."),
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
            L.t("取消目录授权？", "Revoke folder authorization?"),
            L.t("只取消 App 对「${root.node.name}」的访问权限，不删里面的文件。之后可重新授权。",
                "This only revokes the app's access to \"${root.node.name}\"; files inside stay untouched. You can authorize it again later."),
            L.t("取消授权", "Revoke"), danger = false, onDismiss = { removeRootFor = null },
        ) {
            root.node.treeUri?.let { removeAuthorizedTree(ctx, it) }
            rootsTick++
            if (stack.firstOrNull()?.key == root.node.key) stack = emptyList()
            toast(ctx, L.t("已取消授权", "Authorization revoked"))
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
