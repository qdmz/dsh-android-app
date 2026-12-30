package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_ARTIFACT_BYTES = 128 * 1024 * 1024

data class DownloadedArtifact(val file: File, val mediaType: String, val fileSize: Long, val truncated: Boolean)

/**
 * 产物文件页：从宿主（file/read 分段）或链接拉到手机缓存后预览——
 * html 内嵌 WebView、mp4 内置播放器、图片大图、文本/Markdown 渲染，其它类型下载/分享/系统打开。
 * 拉取失败明确报错（不再点了没反应）。
 */
@Composable
fun ArtifactScreen(r: Route.Artifact) {
    val api = AppState.api
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = r.name.ifBlank { r.path.substringBefore('?').substringAfterLast('/') }
    val loader = rememberLoader(r.path) {
        val dir = File(ctx.cacheDir, "artifacts").apply { mkdirs() }
        val safe = name.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_").ifBlank { "artifact.bin" }
        val out = File(dir, safe)
        if (r.path.startsWith("http://") || r.path.startsWith("https://")) {
            withContext(Dispatchers.IO) {
                val conn = java.net.URL(r.path).openConnection().apply { connectTimeout = 20000; readTimeout = 60000 }
                val total = conn.contentLengthLong
                if (total > MAX_ARTIFACT_BYTES) throw IllegalStateException(L.t("文件太大（${formatBytes(total)}），超过手机预览上限", "File too large (${formatBytes(total)}) for phone preview"))
                conn.getInputStream().use { input -> out.outputStream().use { input.copyTo(it) } }
                DownloadedArtifact(out, conn.contentType ?: "", if (total > 0) total else out.length(), false)
            }
        } else {
            val a = api ?: throw IllegalStateException(L.t("未连接宿主，无法拉取文件", "Not connected to a host"))
            val f = if (r.sessionId != null) try { a.readSessionFile(r.sessionId, r.path, MAX_ARTIFACT_BYTES) }
                catch (_: Exception) { a.readFile(r.path, r.sessionId, MAX_ARTIFACT_BYTES) }
                else a.readFile(r.path, null, MAX_ARTIFACT_BYTES)
            withContext(Dispatchers.IO) { out.writeBytes(f.bytes) }
            DownloadedArtifact(out, f.mediaType, f.fileSize, f.truncated)
        }
    }
    // v1.1.7 合规：产物是 AI 生成内容。保存 / 分享时文本文件开头加 AI 声明行（core AiMark.stampBytes），
    // 写不进的（图片、JSON、CSV、压缩包等）先弹提示，用户确认后才保存 / 分享原文件。
    var aiNotice by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun withAiStamp(d: DownloadedArtifact, go: (File) -> Unit) {
        val en = L.isEn
        if (AiMark.headerLine(name, en) == null) { aiNotice = { go(d.file) }; return }
        scope.launch {
            val stamped = try {
                withContext(Dispatchers.IO) {
                    AiMark.stampBytes(name, d.file.readBytes(), en)?.let { st ->
                        File(File(ctx.cacheDir, "artifacts/ai").apply { mkdirs() }, d.file.name).apply { writeBytes(st) }
                    }
                }
            } catch (_: Exception) { null }
            if (stamped != null) go(stamped) else aiNotice = { go(d.file) }
        }
    }
    ScreenScaffold(name, r.path, actions = {
        IconButton(onClick = { favoriteNow(ctx, name, "", "file", r.path, r.sessionId ?: "") }) {
            Icon(Icons.Default.StarBorder, L.t("收藏", "Favorite"))
        }
        val d = loader.state.data
        IconButton(enabled = d != null, onClick = {
            if (d == null) return@IconButton
            withAiStamp(d) { f ->
                scope.act(ctx) {
                    withContext(Dispatchers.IO) { saveToDownloads(ctx, name, f.readBytes(), mimeOf(name, d.mediaType)) }
                    toast(ctx, L.t("已保存到 下载/DSH/$name", "Saved to Download/DSH/$name"))
                }
            }
        }) { Icon(Icons.Default.Download, L.t("保存到下载目录", "Save to Downloads")) }
        IconButton(enabled = d != null, onClick = { if (d != null) withAiStamp(d) { f -> shareArtifact(ctx, f, mimeOf(name, d.mediaType)) } }) {
            Icon(Icons.Default.Share, L.t("分享", "Share"))
        }
    }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { d ->
            val kind = artifactKindOf(name.substringAfterLast('.', "").lowercase(), d.mediaType)
            Column(Modifier.fillMaxSize()) {
                AiLabel(Modifier.padding(start = 16.dp, top = 6.dp))
                Text(listOf(d.mediaType, formatBytes(if (d.fileSize >= 0) d.fileSize else d.file.length()),
                    if (d.truncated) L.t("文件过大，仅拉取前 ${formatBytes(d.file.length())}", "Truncated to ${formatBytes(d.file.length())}") else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (kind) {
                    ArtifactRef.Kind.HTML, ArtifactRef.Kind.VIDEO, ArtifactRef.Kind.AUDIO -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                        Icon(fileIcon(name), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(L.t("网页 / 音视频在桌面版里交给系统默认程序（浏览器、播放器）打开。", "Web pages and audio/video open in your system default browser or player."),
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { openArtifact(ctx, d.file, mimeOf(name, d.mediaType)) }) { Text(L.t("用系统程序打开", "Open with system app")) }
                            OutlinedButton(onClick = { com.qdmz.dsh.desktop.DeskShell.reveal(d.file) }) { Text(L.t("在文件夹中显示", "Show in folder")) }
                        }
                    }
                    ArtifactRef.Kind.IMAGE -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        coil.compose.AsyncImage(model = d.file, contentDescription = name,
                            modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                    ArtifactRef.Kind.TEXT -> {
                        val text = remember(d) { decodeText(d.file.readBytes()) }
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
                            if (text == null) Text(L.t("二进制内容，无法文本预览。", "Binary content."))
                            else if (name.endsWith(".md", true)) AiSelection { MarkdownText(text) }
                            else CodeBlock(text.take(400_000), Highlighter.langOf(name))
                        }
                    }
                    else -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                        Icon(fileIcon(name), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(L.t("这类文件在 App 内不直接预览，可以保存到手机、用系统应用打开，或分享出去。", "This file type isn't previewed in-app. Save it, open with a system app, or share it."),
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { openArtifact(ctx, d.file, mimeOf(name, d.mediaType)) }) { Text(L.t("系统打开", "Open")) }
                            OutlinedButton(onClick = { withAiStamp(d) { f -> shareArtifact(ctx, f, mimeOf(name, d.mediaType)) } }) { Text(L.t("分享", "Share")) }
                        }
                    }
                }
            }
        }
    }
    aiNotice?.let { go ->
        ConfirmDialog(L.t("AI 生成内容", "AI-generated content"),
            L.t("「$name」由 AI 生成。这种文件格式（如图片、JSON、表格、压缩包等）无法在文件里写入 AI 生成声明。保存或分享后请勿删除或隐匿其 AI 生成属性；对外提供或传播时请注明「AI 生成」。",
                "\"$name\" was generated by AI. This file type (image, JSON, spreadsheet, archive, etc.) can't carry an AI-generated notice inside the file. Don't remove or hide that it is AI-generated, and label it \"AI-generated\" when sharing it."),
            L.t("我知道了，继续", "Got it, continue"), onDismiss = { aiNotice = null }) { aiNotice = null; go() }
    }
}

fun mimeOf(name: String, mediaType: String): String {
    if (mediaType.isNotBlank() && mediaType != "application/octet-stream") return mediaType.substringBefore(';')
    return when (name.substringAfterLast('.', "").lowercase()) {
        "mp4" -> "video/mp4"; "webm" -> "video/webm"; "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "m4a" -> "audio/mp4"
        "html", "htm" -> "text/html"; "pdf" -> "application/pdf"
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "svg" -> "image/svg+xml"
        "zip" -> "application/zip"; "json" -> "application/json"; "md", "txt", "log" -> "text/plain"
        "apk" -> "application/vnd.android.package-archive"
        else -> "application/octet-stream"
    }
}

private fun artifactUri(ctx: android.content.Context, file: File): Uri =
    FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)

fun shareArtifact(ctx: android.content.Context, file: File, mime: String) {
    try {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            setType(mime)
            putExtra(Intent.EXTRA_STREAM, artifactUri(ctx, file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, file.name))
    } catch (e: Exception) { toast(ctx, L.t("分享失败：", "Share failed: ") + e.message) }
}

fun openArtifact(ctx: android.content.Context, file: File, mime: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(artifactUri(ctx, file), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (e: Exception) {
        toast(ctx, L.t("没有能打开这类文件的应用，可先保存到手机", "No app can open this file type; save it first"))
    }
}

/** 会话产物列表：本会话所有产物文件，含宿主现状（大小/缺失），点开预览，可跳回来源消息。 */
@Composable
fun SessionArtifactsScreen(r: Route.SessionArtifacts) {
    val api = AppState.api ?: return
    // v1.1.3：聊天页缓存的消息表不在（进程重建、从别处进来）时自己拉一次，而不是显示「没有产物」
    val loader = rememberLoader(r.sessionId) {
        val cached = SessionArtifactCache.messages(r.sessionId)
        val messages = cached.ifEmpty { api.messages(r.sessionId, limit = 200).objs("items") }
        val arts = artifactsOfSession(messages)
        val paths = arts.filter { !it.isUrl }.map { it.path }
        val status = if (paths.isEmpty()) emptyMap() else try {
            api.artifacts(r.sessionId, paths).objs("items").associateBy { it.str("path") }
        } catch (_: Exception) { emptyMap() }
        arts to status
    }
    val count = loader.state.data?.first?.size
    ScreenScaffold(L.t("会话产物", "Session artifacts"), count?.let { L.t("$it 个文件", "$it files") },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { (arts, status) ->
          if (arts.isEmpty()) EmptyBox(L.t("这个会话还没有识别到产物文件。对话里交付的 mp4/html/图片/文档会出现在这里。", "No artifacts yet. Delivered mp4/html/images/docs will show up here."),
                Icons.Default.FolderOpen, L.t("产物", "Artifacts"))
          else androidx.compose.foundation.lazy.LazyColumn {
                items(arts.size) { i ->
                    val a = arts[i]
                    val st = status[a.path]
                    val missing = st != null && st.str("status") != "ok"
                    ListItem(
                        modifier = Modifier.then(if (missing) Modifier else Modifier.clickableArtifact(a, r.sessionId)),
                        leadingContent = { Icon(artifactIcon(a.kind), null, tint = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(a.name, maxLines = 1) },
                        supportingContent = {
                            Text(listOf(
                                if (missing) L.t("宿主上已不存在（${st?.str("status")}）", "Missing on host (${st?.str("status")})")
                                else formatBytes(st?.longOrNull("size") ?: a.size ?: -1),
                                formatTime(a.time), a.path).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, maxLines = 2)
                        },
                        trailingContent = if (!missing) ({ Icon(Icons.Default.ChevronRight, null) }) else null)
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
}

private fun Modifier.clickableArtifact(a: ArtifactRef, sessionId: String): Modifier =
    this.clickable { com.qdmz.dsh.ui.Nav.push(Route.Artifact(a.path, a.name, sessionId)) }

fun artifactIcon(kind: ArtifactRef.Kind) = when (kind) {
    ArtifactRef.Kind.VIDEO -> Icons.Default.Movie
    ArtifactRef.Kind.AUDIO -> Icons.Default.AudioFile
    ArtifactRef.Kind.IMAGE -> Icons.Default.Image
    ArtifactRef.Kind.HTML -> Icons.Default.Language
    ArtifactRef.Kind.PDF -> Icons.Default.PictureAsPdf
    ArtifactRef.Kind.ARCHIVE -> Icons.Default.FolderZip
    ArtifactRef.Kind.TEXT -> Icons.Default.Description
    ArtifactRef.Kind.OTHER -> Icons.Default.InsertDriveFile
}

/** 聊天页把当前消息表放这里，产物列表页据此识别（避免重复拉全量消息）。 */
object SessionArtifactCache {
    @Volatile private var bySession: Pair<String, List<kotlinx.serialization.json.JsonObject>>? = null
    fun put(sessionId: String, messages: List<kotlinx.serialization.json.JsonObject>) { bySession = sessionId to messages }
    fun messages(sessionId: String) = bySession?.takeIf { it.first == sessionId }?.second ?: emptyList()
}

/** 产物文件全局页（抽屉/快捷入口）：聚合最近会话交付的产物，点开预览。 */
@Composable
fun ArtifactsHomeScreen() {
    val api = AppState.api ?: return
    val loader = rememberLoader {
        val sessions = api.sessions().objs("items")
            .sortedByDescending { it.long("updatedAt") }.take(12)
        val out = mutableListOf<Pair<ArtifactRef, String>>()
        for (s in sessions) {
            val sid = s.str("sessionId"); if (sid.isBlank()) continue
            try {
                val msgs = api.messages(sid, limit = 60).objs("items")
                artifactsOfSession(msgs).forEach { a -> out += a to sid }
            } catch (_: Exception) { }
        }
        out.distinctBy { it.first.path }
    }
    ScreenScaffold(L.t("产物文件", "Artifacts"), L.t("最近会话交付的文件", "Files delivered in recent chats"),
        navigationIcon = { com.qdmz.dsh.ui.DrawerButton() },
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { arts ->
            if (arts.isEmpty()) EmptyBox(
                L.t("最近会话还没有识别到产物文件。对话里交付的 mp4/html/图片/文档会出现在这里，也可以进会话用菜单「会话产物」看。", "No artifacts in recent chats yet. Delivered mp4/html/images/docs will show up here."),
                Icons.Default.FolderOpen, L.t("产物文件", "Artifacts"))
            else androidx.compose.foundation.lazy.LazyColumn {
                items(arts.size) { i ->
                    val (a, sid) = arts[i]
                    ListItem(
                        modifier = Modifier.clickableArtifact(a, sid),
                        leadingContent = { Icon(artifactIcon(a.kind), null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(a.name, maxLines = 1) },
                        supportingContent = { Text(listOf(formatTime(a.time), a.path).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, maxLines = 2) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) })
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
}

/**
 * 「划词入口」桌面版：电脑上没有安卓的系统选字菜单，改为「复制 → 在这里发送 / 存收藏」，
 * 也可以把选中的文字直接拖进窗口（与分享进来的文字走同一个对话框）。
 */
@Composable
fun ClipHelpScreen() {
    val ctx = LocalContext.current
    var clip by remember { mutableStateOf(readDeskClipboard()) }
    ScreenScaffold(L.t("划词入口", "Clip to DSH"), L.t("复制文字后发到 DSH 或存收藏", "Send copied text to DSH or save it"),
        navigationIcon = { com.qdmz.dsh.ui.DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Icon(Icons.Default.ContentCut, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(L.t("电脑上没有手机那样的系统选字菜单。在浏览器、文档、微信电脑版等任何程序里选中文字后：",
                "Desktop systems have no phone-style text selection menu. Select text in any program (browser, document, chat app), then:"),
                style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            listOf(
                L.t("按 Ctrl+C 复制，回到这里点下面的按钮——发到新对话，或存进收藏（带「划词」标签，可全文搜索）", "Press Ctrl+C, come back here and use the buttons below: start a new chat, or save to Favorites (tagged “clipped”, full-text searchable)"),
                L.t("或者直接把选中的文字拖进 DSH 窗口，选择发到新对话", "Or drag the selected text into the DSH window and choose “Start a new chat”"),
                L.t("文件也能拖进窗口：发到新对话，或上传到某个工作区", "Files can be dragged in too: send them to a new chat, or upload to a workspace"),
            ).forEach { line ->
                Row(Modifier.padding(vertical = 6.dp)) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp)); Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(16.dp))
            DshCard {
                Column(Modifier.padding(16.dp)) {
                    Text(L.t("剪贴板", "Clipboard"), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(if (clip.isBlank()) L.t("（剪贴板里没有文字）", "(no text on the clipboard)") else clip.take(400),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 8)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { clip = readDeskClipboard() }) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text(L.t("重新读取", "Reload")) }
                        Button(enabled = clip.isNotBlank(), onClick = {
                            AppState.pendingShare.value = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, clip)
                        }) { Icon(Icons.Default.AddComment, null); Spacer(Modifier.width(6.dp)); Text(L.t("发到新对话", "New chat")) }
                        FilledTonalButton(enabled = clip.isNotBlank(), onClick = {
                            com.qdmz.dsh.data.FavoritesStore.get(ctx).add(com.qdmz.dsh.data.Favorite(
                                title = clip.lineSequence().firstOrNull()?.take(60) ?: clip.take(60),
                                body = clip, kind = "text", tags = L.t("划词", "clipped")))
                            toast(ctx, L.t("已存入收藏", "Saved to favorites"))
                        }) { Icon(Icons.Default.Star, null); Spacer(Modifier.width(6.dp)); Text(L.t("存收藏", "Favorite")) }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            OutlinedButton(onClick = { com.qdmz.dsh.ui.Nav.root(Route.Favorites) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Star, null); Spacer(Modifier.width(8.dp))
                Text(L.t("去看收藏", "Open Favorites"))
            }
        }
    }
}

/** 读系统剪贴板文字（读不到回空串）。 */
internal fun readDeskClipboard(): String = try {
    val cb = java.awt.Toolkit.getDefaultToolkit().systemClipboard
    if (cb.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.stringFlavor))
        (cb.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String).orEmpty() else ""
} catch (_: Throwable) { "" }
