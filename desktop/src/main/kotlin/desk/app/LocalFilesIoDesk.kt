package com.qdmz.dsh.ui.screens

import android.content.Context
import android.net.Uri
import com.qdmz.dsh.core.*
import com.qdmz.dsh.desktop.DeskPaths
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.RandomAccessFile

/**
 * 桌面版「本地文件 / 本地代码」的文件读写（替换安卓的 LocalFilesIo.kt，同名同签名）：
 * 直接用 java.io.File 浏览本机目录，没有 SAF。根目录 = 主目录、桌面 / 文档 / 下载、
 * 磁盘根（Windows 各盘符，Linux /），再加用户「添加」的常用目录（存 dsh_prefs，可移除）。
 * 所有节点都带 file；uri / treeUri 恒为空（共享界面里 SAF 分支不会走到）。
 */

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

/** 桌面上目录选择器回 file:// Uri；直接换成本机文件节点，key 写成带 file 的节点。 */
internal fun localNodeForTree(ctx: Context, treeUri: Uri): LocalNode {
    val f = treeUri.toFile() ?: File(treeUri.toString())
    return localNodeForFile(f)
}

private const val LOCAL_DIRS_KEY = "localDesktopDirs"

private fun savedDirs(ctx: Context): List<String> =
    ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)
        .getString(LOCAL_DIRS_KEY, "").orEmpty()
        .split('\n').map { it.trim() }.filter { it.isNotEmpty() }

/** 用户添加过、且现在仍存在的目录（以 file:// Uri 表示，与安卓接口一致）。 */
internal fun authorizedTreeUris(ctx: Context): List<Uri> =
    savedDirs(ctx).map { File(it) }.filter { it.isDirectory }.map { Uri.fromFile(it) }

internal fun saveAuthorizedTree(ctx: Context, uri: Uri) {
    val path = (uri.toFile() ?: return).absolutePath
    val cur = savedDirs(ctx)
    if (path !in cur) ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).edit()
        .putString(LOCAL_DIRS_KEY, (cur + path).joinToString("\n")).apply()
}

internal fun removeAuthorizedTree(ctx: Context, uri: Uri) {
    val path = (uri.toFile() ?: return).absolutePath
    val cur = savedDirs(ctx).filter { it != path }
    ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).edit()
        .putString(LOCAL_DIRS_KEY, cur.joinToString("\n")).apply()
}

/** 常用位置 + 磁盘根 + 用户添加的目录（可移除；移除只是不再列出，不动文件）。 */
internal fun localRoots(ctx: Context): List<LocalRoot> {
    val out = mutableListOf<LocalRoot>()
    val seen = mutableSetOf<String>()
    fun add(label: String, f: File, removable: Boolean, node: LocalNode = localNodeForFile(f)) {
        if (!f.isDirectory) return
        val k = f.absolutePath
        if (!seen.add(k)) return
        out += LocalRoot(label, node, removable)
    }
    val home = File(System.getProperty("user.home"))
    add(L.t("主目录", "Home"), home, false)
    listOf(
        Triple("Desktop", "桌面", "Desktop"),
        Triple("Documents", "文档", "Documents"),
        Triple("Downloads", "下载", "Downloads"),
    ).forEach { (dir, zh, en) ->
        add(L.t(zh, en), File(home, dir), false)
    }
    // Linux 中文环境的 XDG 目录名
    if (!DeskPaths.isWindows) listOf("桌面" to "Desktop", "文档" to "Documents", "下载" to "Downloads").forEach { (zh, en) ->
        add(L.t(zh, en), File(home, zh), false)
    }
    authorizedTreeUris(ctx).forEach { uri ->
        val f = uri.toFile() ?: return@forEach
        // 用户添加的目录：节点带 treeUri，界面据此显示「移除」并能回传给 removeAuthorizedTree
        add(L.t("已添加的目录", "Added folder"), f, true,
            LocalNode(f.name.ifBlank { f.absolutePath }, true, -1, f.lastModified(), f, null, uri))
    }
    File.listRoots()?.forEach { r ->
        val label = if (DeskPaths.isWindows) L.t("磁盘 ", "Drive ") + r.path.trimEnd('\\') else L.t("文件系统根目录", "File system root")
        add(label, r, false, LocalNode(r.path, true, -1, 0, r, null, null))
    }
    return out
}

internal suspend fun listLocalChildren(ctx: Context, node: LocalNode): List<LocalNode> = withContext(Dispatchers.IO) {
    val f = node.file ?: return@withContext emptyList()
    val kids = f.listFiles()
        ?: throw IllegalStateException(L.t("读不了这个目录（没有权限或已不存在）", "Can't read this folder (no permission, or it no longer exists)"))
    kids.map { localNodeForFile(it) }
        .sortedWith(compareBy<LocalNode> { !it.isDir }.thenBy { it.name.lowercase() })
}

internal suspend fun readLocalBytes(ctx: Context, node: LocalNode, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
    val f = node.file ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
    if (f.length() > maxBytes) throw IllegalStateException(
        L.t("文件 ${formatBytes(f.length())}，超过上限 ${formatBytes(maxBytes.toLong())}",
            "File is ${formatBytes(f.length())}, over the ${formatBytes(maxBytes.toLong())} limit"),
    )
    f.readBytes()
}

internal suspend fun writeLocalBytes(ctx: Context, node: LocalNode, bytes: ByteArray) {
    withContext(Dispatchers.IO) {
        val f = node.file ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        f.parentFile?.mkdirs()
        try { f.writeBytes(bytes) } catch (e: Exception) {
            throw IllegalStateException(L.t("写不进这个文件（没有权限？）", "Can't write this file (no permission?)") + " " + (e.message ?: ""))
        }
    }
}

internal suspend fun writeLocalText(ctx: Context, node: LocalNode, text: String) =
    writeLocalBytes(ctx, node, text.toByteArray(Charsets.UTF_8))

internal suspend fun writeLocalFileInDir(ctx: Context, dir: LocalNode, name: String, bytes: ByteArray): LocalNode {
    val d = dir.file ?: throw IllegalStateException(L.t("目录地址无效", "Invalid folder location"))
    val f = File(d, name)
    val node = localNodeForFile(f)
    writeLocalBytes(ctx, node, bytes)
    return localNodeForFile(f)
}

internal suspend fun createLocalDir(ctx: Context, parent: LocalNode, name: String): LocalNode = withContext(Dispatchers.IO) {
    val p = parent.file ?: throw IllegalStateException(L.t("目录地址无效", "Invalid folder location"))
    val dir = File(p, name)
    if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException(L.t("创建文件夹失败", "Couldn't create the folder"))
    localNodeForFile(dir)
}

internal suspend fun createLocalFile(ctx: Context, parent: LocalNode, name: String, text: String): LocalNode = withContext(Dispatchers.IO) {
    val p = parent.file ?: throw IllegalStateException(L.t("目录地址无效", "Invalid folder location"))
    val file = File(p, name)
    if (file.exists()) throw IllegalStateException(L.t("已有同名文件", "A file with that name already exists"))
    try { file.writeText(text) } catch (e: Exception) {
        throw IllegalStateException(L.t("创建文件失败：", "Couldn't create the file: ") + (e.message ?: ""))
    }
    localNodeForFile(file)
}

internal suspend fun deleteLocalNode(ctx: Context, node: LocalNode) {
    withContext(Dispatchers.IO) {
        val f = node.file ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
        if (!ok) throw IllegalStateException(L.t("删除失败（没有权限或文件被占用）", "Delete failed (no permission, or the file is in use)"))
    }
}

internal suspend fun renameLocalNode(ctx: Context, node: LocalNode, newName: String) {
    withContext(Dispatchers.IO) {
        val f = node.file ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
        val dest = File(f.parentFile, newName)
        if (dest.exists()) throw IllegalStateException(L.t("已有同名文件", "A file with that name already exists"))
        if (!f.renameTo(dest)) throw IllegalStateException(L.t("重命名失败", "Rename failed"))
    }
}

internal suspend fun uploadLocalNode(
    ctx: Context, api: DshApi, node: LocalNode, destPath: String,
    onProgress: (String) -> Unit = {},
): JsonObject {
    val source = node.file ?: throw IllegalStateException(L.t("文件地址无效", "Invalid file location"))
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
}

internal fun isProbablyTextName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in setOf(
        "txt", "md", "markdown", "json", "json5", "xml", "html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx",
        "kt", "kts", "java", "py", "sh", "bash", "zsh", "yml", "yaml", "toml", "ini", "conf", "cfg", "properties",
        "gradle", "gitignore", "log", "csv", "sql", "go", "rs", "c", "h", "cpp", "hpp", "rb", "php", "swift",
        "ps1", "bat", "cmd",
    ) || name in setOf("Dockerfile", "Makefile", "README", "LICENSE")

/** 桌面版文案：直接浏览本机目录，「添加目录」只是加进常用位置。 */
internal object LocalTexts {
    val filesSubtitle get() = L.t("这台电脑上的文件（常用位置 + 已添加的目录）", "Files on this computer (common places + added folders)")
    val addFolder get() = L.t("添加常用目录…", "Add a folder…")
    val added get() = L.t("已添加到常用位置", "Added to your places")
    val addFailed get() = L.t("添加失败：", "Couldn't add the folder: ")
    val rootsNote get() = L.t("直接浏览本机目录，可编辑文本文件、上传到宿主工作区、从宿主下载到这里。「添加」的目录只是加进列表，长按或点右侧按钮可移除（不删文件）。",
        "Browse this computer's folders directly: edit text files, upload to a host workspace, or download from the host. Added folders are just shortcuts; long-press or use the button on the right to remove one (files are kept).")
    val removeIcon get() = L.t("从列表移除", "Remove from list")
    val removeTitle get() = L.t("从常用位置移除？", "Remove from your places?")
    fun removeBody(name: String) = L.t("只是不再列出「$name」，不删里面的文件。之后可重新添加。",
        "\"$name\" will no longer be listed; files inside stay untouched. You can add it again later.")
    val removeButton get() = L.t("移除", "Remove")
    val removed get() = L.t("已移除", "Removed")
    fun tooLarge(size: String) = L.t("文件 $size 太大，不在这里直接编辑；可用系统程序打开或上传到宿主处理。",
        "This file is $size — too large to edit here; open it with a system app or upload it to the host instead.")
    val codeSubtitle get() = L.t("在这台电脑的目录里搜代码", "Search code in folders on this computer")
    val codeHint get() = L.t("没有想要的目录？到「本地文件」页「添加常用目录」，或直接进入那个目录点搜索。",
        "Folder not listed? Add it on the Local files page, or open it there and tap search.")
}
