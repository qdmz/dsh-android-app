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

/**
 * 本地文件 / 本地代码页里随平台变化的文案（安卓：沙盒 + 系统授权目录；桌面版另有实现）。
 */
internal object LocalTexts {
    val filesSubtitle get() = L.t("手机上的文件（沙盒 + 授权目录）", "Files on this phone (sandbox + authorized folders)")
    val addFolder get() = L.t("授权一个目录…", "Authorize a folder…")
    val added get() = L.t("目录已授权，下次进来还在", "Folder authorized; it'll still be here next time")
    val addFailed get() = L.t("授权失败：", "Authorization failed: ")
    val rootsNote get() = L.t("授权走系统文件选择器，权限会持久保存，下次进来还在；长按授权目录可取消。沙盒目录是 App 自己的空间，卸载 App 会一起删。",
        "Authorization uses the system file picker and persists across visits; long-press an authorized folder to revoke. Sandbox folders belong to the app and are deleted on uninstall.")
    val removeIcon get() = L.t("取消授权", "Revoke authorization")
    val removeTitle get() = L.t("取消目录授权？", "Revoke folder authorization?")
    fun removeBody(name: String) = L.t("只取消 App 对「$name」的访问权限，不删里面的文件。之后可重新授权。",
        "This only revokes the app's access to \"$name\"; files inside stay untouched. You can authorize it again later.")
    val removeButton get() = L.t("取消授权", "Revoke")
    val removed get() = L.t("已取消授权", "Authorization revoked")
    fun tooLarge(size: String) = L.t("文件 $size 太大，不在手机上直接编辑；可上传到宿主处理。",
        "This file is $size — too large to edit on the phone; upload it to the host instead.")
    val codeSubtitle get() = L.t("在手机本地目录里搜代码", "Search code in folders on this phone")
    val codeHint get() = L.t("没有想要的目录？先到「本地文件」页授权一个目录，再回来搜。",
        "Folder not listed? Authorize it on the Local files page first, then come back.")
}
