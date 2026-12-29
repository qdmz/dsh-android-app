package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 本地代码页（三期）：在手机本地目录（沙盒 / 授权目录）里全文搜索，只读预览带行号，
 * 可编辑本地副本保存回原文件，或上传到宿主工作区。
 * 搜索有限额：最多扫 2000 个文件、单文件 1MB、最多 200 条结果，跳过 .git / node_modules 等目录。
 * 可独立挂抽屉（不带参数时先选根目录），也可从本地文件页带目录进来（onBack 返回）。
 */
private const val LOCAL_SEARCH_MAX_FILES = 2000
private const val LOCAL_SEARCH_MAX_FILE_BYTES = 1024 * 1024
private const val LOCAL_SEARCH_MAX_RESULTS = 200
private const val LOCAL_PREVIEW_MAX_LINES = 5000
private val LOCAL_SKIP_DIRS = setOf(".git", "node_modules", "build", ".gradle", ".idea", "dist", "target", "__pycache__")

private class LocalHit(val node: LocalNode, val relPath: String, val line: Int, val text: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalCodeScreen(
    initialPath: String? = null,
    initialTreeUri: String? = null,
    initialDocUri: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = AppState.api

    var root by remember {
        mutableStateOf<LocalNode?>(
            when {
                !initialPath.isNullOrBlank() -> localNodeForFile(File(initialPath))
                !initialTreeUri.isNullOrBlank() -> {
                    val tree = Uri.parse(initialTreeUri)
                    if (!initialDocUri.isNullOrBlank()) {
                        val base = localNodeForTree(ctx, tree)
                        LocalNode(base.name, true, -1, 0, null, Uri.parse(initialDocUri), tree)
                    } else localNodeForTree(ctx, tree)
                }
                else -> null
            },
        )
    }
    var rootsTick by remember { mutableStateOf(0) }
    val roots = remember(rootsTick) { localRoots(ctx) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(0) }
    var hits by remember { mutableStateOf<List<LocalHit>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var truncated by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Pair<LocalNode, Int>?>(null) } // 节点 to 定位行
    var editing by remember { mutableStateOf<Pair<LocalNode, String>?>(null) }
    var uploadFor by remember { mutableStateOf<LocalNode?>(null) }
    var busyText by remember { mutableStateOf<String?>(null) }

    fun search() {
        val r = root ?: return
        val q = query.trim()
        if (q.isEmpty()) { toast(ctx, L.t("先输入要搜索的关键字", "Enter a keyword to search for")); return }
        if (searching) return
        searching = true; searched = false; searchError = null; scanned = 0; hits = emptyList(); truncated = false
        scope.launch {
            try {
                val (found, count, cut) = searchLocalTree(ctx, r, q) { n -> scanned = n }
                hits = found; scanned = count; truncated = cut; searched = true
            } catch (e: Exception) {
                searchError = e.userText(); searched = true
            }
            searching = false
        }
    }

    editing?.let { (node, text) ->
        LocalTextEditor(
            title = node.name, subtitle = node.displayPath, initialText = text,
            onBack = { editing = null },
            onSave = { newText -> writeLocalText(ctx, node, newText) },
            extraActions = {
                IconButton(onClick = {
                    if (api == null) toast(ctx, L.t("还没配对宿主，先配对一台 DSH 再上传", "No host paired yet — pair a DSH host first"))
                    else uploadFor = node
                }) { Icon(Icons.Default.CloudUpload, L.t("上传到宿主工作区", "Upload to a host workspace")) }
            },
        )
        uploadFor?.let { node2 ->
            if (api != null) UploadToHostDialog(api, node2, onDismiss = { uploadFor = null }) { destPath ->
                scope.launch {
                    try {
                        val r = uploadLocalNode(ctx, api, node2, destPath) { busyText = it }
                        toast(ctx, L.t("已上传到宿主：${r.str("path").ifBlank { destPath + "/" + node2.name }}",
                            "Uploaded to host: ${r.str("path").ifBlank { destPath + "/" + node2.name }}"))
                    } catch (e: Exception) {
                        toast(ctx, L.t("上传失败：", "Upload failed: ") + e.userText())
                    }
                    busyText = null
                }
            }
        }
        return
    }

    preview?.let { (node, line) ->
        LocalCodePreview(
            node = node, highlightLine = line,
            onBack = { preview = null },
            onEdit = { text -> editing = node to text },
            onUpload = {
                if (api == null) toast(ctx, L.t("还没配对宿主，先配对一台 DSH 再上传", "No host paired yet — pair a DSH host first"))
                else uploadFor = node
            },
        )
        uploadFor?.let { node2 ->
            if (api != null) UploadToHostDialog(api, node2, onDismiss = { uploadFor = null }) { destPath ->
                scope.launch {
                    try {
                        val r = uploadLocalNode(ctx, api, node2, destPath) { busyText = it }
                        toast(ctx, L.t("已上传到宿主：${r.str("path").ifBlank { destPath + "/" + node2.name }}",
                            "Uploaded to host: ${r.str("path").ifBlank { destPath + "/" + node2.name }}"))
                    } catch (e: Exception) {
                        toast(ctx, L.t("上传失败：", "Upload failed: ") + e.userText())
                    }
                    busyText = null
                }
            }
        }
        return
    }

    if (onBack != null) BackHandlerCompat(enabled = true) { onBack() }

    ScreenScaffold(
        title = L.t("本地代码", "Local code"),
        subtitle = root?.displayPath ?: L.t("在手机本地目录里搜代码", "Search code in folders on this phone"),
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back"))
            } else DrawerButton()
        },
        actions = {
            IconButton(onClick = { rootsTick++ }) { Icon(Icons.Default.Refresh, L.t("刷新目录", "Refresh folders")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching || busyText != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            busyText?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall) }
            if (root == null) {
                LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    item { SectionHeader(L.t("选择要搜索的目录", "Choose a folder to search")) }
                    itemsIndexed(roots, key = { i, r -> "root-$i-${r.node.key}" }) { _, r ->
                        ListItem(
                            modifier = Modifier.clickable { root = r.node },
                            leadingContent = { Icon(if (r.removable) Icons.Default.FolderOpen else Icons.Default.Storage, null) },
                            headlineContent = { Text(r.node.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(r.label + " · " + r.node.displayPath, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                    item {
                        Text(
                            L.t("没有想要的目录？先到「本地文件」页授权一个目录，再回来搜。",
                                "Folder not listed? Authorize it on the Local files page first, then come back."),
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        label = { Text(L.t("全文搜索", "Full-text search")) },
                        placeholder = { Text(L.t("关键字（不区分大小写）", "Keyword (case-insensitive)")) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, L.t("清除", "Clear")) }
                        }) else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { search() }, enabled = !searching) {
                        Text(if (searching) L.t("搜索中…", "Searching…") else L.t("搜索", "Search"))
                    }
                }
                if (initialPath.isNullOrBlank() && initialTreeUri.isNullOrBlank()) {
                    TextButton(onClick = { root = null; hits = emptyList(); searched = false }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Icon(Icons.Default.SwapHoriz, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text(L.t("换一个目录", "Choose another folder"))
                    }
                }
                searchError?.let { InfoBanner(it, "error") }
                if (searching) Text(
                    L.t("已扫描 $scanned 个文件…", "Scanned $scanned files…"),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (searched && !searching) item {
                        SectionHeader(
                            L.t("结果（${hits.size} 条，扫描 $scanned 个文件${if (truncated) "，已达上限截断" else ""}）",
                                "Results (${hits.size} hits, $scanned files scanned${if (truncated) ", truncated at limit" else ""})"),
                        )
                    }
                    if (searched && hits.isEmpty() && !searching) item {
                        EmptyBox(
                            L.t("在这个目录里没找到「${query.trim()}」。只搜文本文件（单文件 1MB 内），跳过 .git / node_modules 等目录。",
                                "No matches for \"${query.trim()}\" in this folder. Only text files up to 1MB are searched; .git / node_modules etc. are skipped."),
                            Icons.Default.Search,
                        )
                    }
                    itemsIndexed(hits, key = { index, h -> "${h.node.key}-${h.line}-$index" }) { _, h ->
                        ListItem(
                            modifier = Modifier.clickable { preview = h.node to h.line },
                            leadingContent = { Icon(fileIcon(h.node.name), null, Modifier.size(20.dp)) },
                            headlineContent = {
                                Text(
                                    "${h.relPath}:${h.line}",
                                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text(
                                    h.text.trim(), fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                    if (!searched && !searching) item {
                        Text(
                            L.t("在「${root?.name}」里全文搜索：最多扫 $LOCAL_SEARCH_MAX_FILES 个文件、单文件 1MB、最多 $LOCAL_SEARCH_MAX_RESULTS 条结果。点结果看带行号的只读预览，可编辑保存回原文件或上传宿主。",
                                "Full-text search in \"${root?.name}\": up to $LOCAL_SEARCH_MAX_FILES files, 1MB per file, $LOCAL_SEARCH_MAX_RESULTS hits max. Tap a hit for a read-only preview with line numbers; edit and save back, or upload to the host."),
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 递归搜索本地目录树（IO 线程），回（命中， 扫描文件数， 是否截断）。 */
private suspend fun searchLocalTree(
    ctx: android.content.Context,
    root: LocalNode,
    query: String,
    onProgress: suspend (Int) -> Unit,
): Triple<List<LocalHit>, Int, Boolean> = withContext(Dispatchers.IO) {
    val hits = mutableListOf<LocalHit>()
    var scanned = 0
    var truncated = false
    val stack = ArrayDeque<Pair<LocalNode, String>>()
    stack.addLast(root to "")
    while (stack.isNotEmpty()) {
        if (hits.size >= LOCAL_SEARCH_MAX_RESULTS || scanned >= LOCAL_SEARCH_MAX_FILES) { truncated = true; break }
        val (dir, rel) = stack.removeLast()
        val children = try { listLocalChildren(ctx, dir) } catch (_: Exception) { emptyList() }
        for (child in children) {
            if (hits.size >= LOCAL_SEARCH_MAX_RESULTS || scanned >= LOCAL_SEARCH_MAX_FILES) { truncated = true; break }
            val childRel = if (rel.isEmpty()) child.name else "$rel/${child.name}"
            if (child.isDir) {
                if (child.name !in LOCAL_SKIP_DIRS && !child.name.startsWith(".")) stack.addLast(child to childRel)
                continue
            }
            if (!isProbablyTextName(child.name)) continue
            if (child.size > LOCAL_SEARCH_MAX_FILE_BYTES) continue
            scanned++
            if (scanned % 100 == 0) withContext(Dispatchers.Main) { onProgress(scanned) }
            val bytes = try { readLocalBytes(ctx, child, LOCAL_SEARCH_MAX_FILE_BYTES) } catch (_: Exception) { continue }
            val text = decodeText(bytes) ?: continue
            text.lineSequence().forEachIndexed { i, line ->
                if (hits.size < LOCAL_SEARCH_MAX_RESULTS && line.contains(query, ignoreCase = true)) {
                    hits += LocalHit(child, childRel, i + 1, line.take(300))
                }
            }
        }
    }
    if (hits.size >= LOCAL_SEARCH_MAX_RESULTS) truncated = true
    Triple(hits, scanned, truncated)
}

/** 只读预览：行号 + 逐行高亮，定位行高亮并自动滚动；可转编辑 / 上传。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalCodePreview(
    node: LocalNode,
    highlightLine: Int,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onUpload: () -> Unit,
) {
    val ctx = LocalContext.current
    val loader = rememberLoader(node.key) {
        val bytes = readLocalBytes(ctx, node, 2 * 1024 * 1024)
        decodeText(bytes) ?: throw IllegalStateException(L.t("二进制文件，无法预览", "Binary file — can't preview"))
    }
    val text = loader.state.data
    val lines = remember(text) { text?.lines().orEmpty() }
    val shownLines = lines.take(LOCAL_PREVIEW_MAX_LINES)
    val listState = rememberLazyListState()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val lang = Highlighter.langOf(node.name)

    LaunchedEffect(text, highlightLine) {
        if (text != null && highlightLine > 1) {
            listState.animateScrollToItem((highlightLine - 3).coerceAtLeast(0))
        }
    }
    BackHandlerCompat(enabled = true) { onBack() }

    ScreenScaffold(
        title = node.name,
        subtitle = node.displayPath,
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back")) }
        },
        actions = {
            IconButton(onClick = { text?.let(onEdit) }, enabled = text != null) {
                Icon(Icons.Default.Edit, L.t("编辑本地副本", "Edit local copy"))
            }
            IconButton(onClick = onUpload) {
                Icon(Icons.Default.CloudUpload, L.t("上传到宿主工作区", "Upload to a host workspace"))
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when {
                text == null && loader.state.loading -> SkeletonList()
                text == null -> ErrorBox(loader.state.error ?: "", loader.state.cause) { loader.reload() }
                else -> {
                    Text(
                        L.t("${lines.size} 行${if (lines.size > LOCAL_PREVIEW_MAX_LINES) "，只预览前 $LOCAL_PREVIEW_MAX_LINES 行" else ""}${if (highlightLine > 0) " · 定位第 $highlightLine 行" else ""} · 只读，点右上角铅笔编辑",
                            "${lines.size} lines${if (lines.size > LOCAL_PREVIEW_MAX_LINES) ", previewing first $LOCAL_PREVIEW_MAX_LINES" else ""}${if (highlightLine > 0) " · line $highlightLine" else ""} · read-only, tap the pencil to edit"),
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val hScroll = rememberScrollState()
                    SelectionContainer {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                            itemsIndexed(shownLines) { index, line ->
                                val lineNo = index + 1
                                val highlighted = remember(line, lang, dark) { Highlighter.highlight(line, lang, dark) }
                                Row(
                                    Modifier
                                        .background(
                                            if (lineNo == highlightLine) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                            else androidx.compose.ui.graphics.Color.Transparent,
                                        )
                                        .padding(horizontal = 8.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        lineNo.toString().padStart(5),
                                        fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.outline,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        if (highlighted.text.isEmpty()) androidx.compose.ui.text.AnnotatedString(" ") else highlighted,
                                        fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
