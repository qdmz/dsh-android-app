package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.Favorite
import com.qdmz.dsh.data.FavoritesStore
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 收藏离线内容库：全文搜索、标签筛选、详情编辑、整库导出/导入备份。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FavoritesScreen() {
    val ctx = LocalContext.current
    val store = remember { FavoritesStore.get(ctx) }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Favorite?>(null) }
    val items = remember(query, tag, reloadTick) { store.search(query, tag) }
    val tags = remember(reloadTick) { store.allTags() }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { (ctx.contentResolver.openOutputStream(uri) ?: throw IllegalStateException(L.t("打不开所选文件", "Can't open the selected file"))).use { it.write(store.exportJson().toByteArray()) } }
                toast(ctx, L.t("收藏库已导出（${items.size} 条）", "Favorites exported (${items.size})"))
            } catch (e: Exception) { toast(ctx, L.t("导出失败：", "Export failed: ") + e.message) }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { (ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException(L.t("打不开所选文件", "Can't open the selected file"))).use { it.readBytes().decodeToString() } }
                val added = store.importJson(text)
                reloadTick++
                toast(ctx, L.t("已导入 $added 条新收藏", "Imported $added new favorites"))
            } catch (e: Exception) { toast(ctx, L.t("导入失败，文件不是收藏备份？", "Import failed — not a favorites backup?")) }
        }
    }

    ScreenScaffold(L.t("收藏", "Favorites"), L.t("离线内容库 · ${items.size} 条", "Offline library · ${items.size}"),
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { export.launch("dsh-favorites.json") }) { Icon(Icons.Default.Upload, L.t("导出备份", "Export backup")) }
            IconButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Icon(Icons.Default.Download, L.t("导入备份", "Import backup")) }
        }) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(L.t("全文搜索标题 / 正文 / 标签 / 备注", "Search title / body / tags / notes")) },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
            if (tags.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(tag == null, { tag = null }, label = { Text(L.t("全部", "All")) })
                tags.forEach { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, label = { Text(t) }) }
            }
            if (items.isEmpty()) EmptyBox(
                if (query.isBlank()) L.t("还没有收藏。聊天里点消息旁的星标，或在其它 App 划词「发送到 DSH → 存收藏」。", "No favorites yet. Tap the star on a chat message, or clip text via “Send to DSH”.")
                else L.t("没有匹配「$query」的收藏", "No favorites match \"$query\""),
                Icons.Default.StarBorder, L.t("收藏库", "Favorites"))
            else LazyColumn {
                items(items, key = { it.id }) { f ->
                    ListItem(
                        modifier = Modifier.clickable { detail = f },
                        leadingContent = { Icon(when (f.kind) { "file" -> Icons.Default.InsertDriveFile; "link" -> Icons.Default.Link; else -> Icons.Default.Notes }, null) },
                        headlineContent = { Text(f.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(listOf(formatTime(f.createdAt), f.hostName, f.tags).filter { it.isNotBlank() }.joinToString(" · ") +
                                if (f.body.isNotBlank()) "\n" + f.body.take(90) else "",
                                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        })
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
            }
        }
    }
    detail?.let { f ->
        FavoriteDetail(f, onDismiss = { detail = null }, onChanged = { reloadTick++; detail = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteDetail(f: Favorite, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { FavoritesStore.get(ctx) }
    val clip = LocalClipboardManager.current
    var title by remember { mutableStateOf(f.title) }
    var tags by remember { mutableStateOf(f.tags) }
    var note by remember { mutableStateOf(f.note) }
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text(L.t("标题", "Title")) }, modifier = Modifier.fillMaxWidth())
            if (f.ref.isNotBlank()) Text(f.ref, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            if (f.body.isNotBlank()) Text(f.body.take(4000), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
            OutlinedTextField(tags, { tags = it }, label = { Text(L.t("标签（逗号分隔）", "Tags (comma separated)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text(L.t("备注", "Note")) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { store.update(f.copy(title = title, tags = tags, note = note)); toast(ctx, L.t("已保存", "Saved")); onChanged() }) { Text(L.t("保存", "Save")) }
                if (f.kind == "file" && f.ref.isNotBlank()) OutlinedButton(onClick = {
                    onDismiss(); Nav.push(Route.Artifact(f.ref, f.title, f.sessionId.ifBlank { null }))
                }) { Text(L.t("打开文件", "Open file")) }
                if (f.sessionId.isNotBlank()) OutlinedButton(onClick = { onDismiss(); Nav.push(Route.Chat(f.sessionId)) }) { Text(L.t("回会话", "Session")) }
                IconButton(onClick = { clip.setText(AnnotatedString(f.body.ifBlank { f.ref })); toast(ctx, L.t("已复制", "Copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy")) }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, L.t("删除", "Delete"), tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirmDelete) ConfirmDialog(L.t("删除收藏", "Delete favorite"), L.t("删除「${f.title.take(40)}」？", "Delete \"${f.title.take(40)}\"?"),
        L.t("删除", "Delete"), true, { confirmDelete = false }) { store.delete(f.id); onChanged() }
}

/** 一键收藏一条消息/产物（聊天页星标与产物页共用）。 */
fun favoriteNow(ctx: android.content.Context, title: String, body: String, kind: String = "text", ref: String = "", sessionId: String = "") {
    FavoritesStore.get(ctx).add(Favorite(
        title = title.ifBlank { body.lineSequence().firstOrNull()?.take(60) ?: ref.substringAfterLast('/') },
        body = body, kind = kind, ref = ref, sessionId = sessionId,
        hostName = AppState.host.value?.hostName ?: ""))
    toast(ctx, L.t("已存入收藏", "Saved to favorites"))
}
