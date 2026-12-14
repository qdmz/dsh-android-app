package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.Notifier
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream

@Composable
fun ChatScreen(sessionId: String, initialTitle: String) {
    val api = AppState.api ?: return
    ChatView(api, sessionId, initialTitle, null, null)
}

@Composable
fun SubagentChatScreen(r: Route.SubagentChat) {
    val api = AppState.api ?: return
    ChatView(api, r.childSessionId, r.title, r.parentSessionId, r.mode)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatView(api: DshApi, sessionId: String, initialTitle: String, parentSessionId: String?, subMode: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSub = parentSessionId != null
    val c = remember(sessionId) { ChatController(api, sessionId, scope, parentSessionId, subMode) }
    DisposableEffect(c) {
        c.start()
        if (!isSub) { AppState.openSessionId = sessionId; Notifier.cancel(ctx, sessionId) }
        onDispose { c.stop(); if (AppState.openSessionId == sessionId) AppState.openSessionId = null }
    }
    var title by remember { mutableStateOf(initialTitle) }
    LaunchedEffect(sessionId) {
        if (!isSub && title.isBlank()) try { api.sessions().objs("items").firstOrNull { it.str("sessionId") == sessionId }?.let { title = it.str("title") } } catch (_: Exception) {}
    }
    var input by remember { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<Outgoing>() }
    var uploading by remember { mutableStateOf<String?>(null) }
    var steer by remember { mutableStateOf(false) }
    var stepFor by remember { mutableStateOf<JsonObject?>(null) }
    var showModels by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf<Pair<String, JsonObject>?>(null) }
    val list = rememberLazyListState()
    var followTail by remember { mutableStateOf(true) }

    // 自动跟随到底部
    LaunchedEffect(c.tailVersion, c.messages.size) {
        if (followTail) {
            val n = list.layoutInfo.totalItemsCount
            if (n > 0) list.animateScrollToItem(n - 1)
        }
    }
    LaunchedEffect(list.isScrollInProgress) {
        if (list.isScrollInProgress) {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            followTail = last >= list.layoutInfo.totalItemsCount - 2
        }
    }

    fun addUri(uri: Uri, asImage: Boolean) {
        scope.launch {
            try {
                uploading = "准备附件…"
                attachments += prepareAttachment(ctx, api, uri, asImage, sessionId.takeIf { !isSub }) { uploading = it }
            } catch (e: Exception) { toast(ctx, "附件失败：" + e.userText()) }
            uploading = null
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris -> uris.forEach { addUri(it, true) } }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> uris.forEach { addUri(it, false) } }

    // 外部分享进来的内容
    val share by AppState.pendingShare.collectAsState()
    LaunchedEffect(share) {
        val i = share ?: return@LaunchedEffect
        AppState.pendingShare.value = null
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { input = if (input.isBlank()) it else "$input\n$it" }
        @Suppress("DEPRECATION") (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { addUri(it, (i.type ?: "").startsWith("image/")) }
    }

    val current = c.models?.o("current")
    val modelLabel = (c.pendingSelection ?: current)?.let { it.str("model") + (it.strOrNull("reasoningEffort")?.let { e -> " · $e" } ?: "") } ?: ""

    ScreenScaffold(
        title = title.ifBlank { if (isSub) "子代理" else "会话" },
        subtitle = listOfNotNull(
            if (c.running) (if (c.stopping) "正在停止…" else "运行中") else null,
            if (!c.connLive) "轮询中" else null,
            modelLabel.ifBlank { null },
        ).joinToString(" · "),
        actions = {
            if (!isSub) IconButton(onClick = { scope.launch { c.loadModels() }; showModels = true }) { Icon(Icons.Default.SmartToy, "模型") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "更多") }
            DropdownMenu(menu, { menu = false }) {
                if (!isSub) {
                    DropdownMenuItem(text = { Text("重命名") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(text = { Text("子代理") }, leadingIcon = { Icon(Icons.Default.AccountTree, null) }, onClick = { menu = false; Nav.push(Route.Subagents(sessionId)) })
                    DropdownMenuItem(text = { Text("会话定时任务") }, leadingIcon = { Icon(Icons.Default.Schedule, null) }, onClick = { menu = false; Nav.push(Route.ScheduleEdit(null, sessionId)) })
                    DropdownMenuItem(text = { Text("分叉为新会话") }, leadingIcon = { Icon(Icons.Default.CallSplit, null) }, onClick = {
                        menu = false; scope.act(ctx, "已分叉") { api.fork(sessionId).str("sessionId").takeIf { it.isNotEmpty() }?.let { Nav.push(Route.Chat(it)) } }
                    })
                    DropdownMenuItem(text = { Text("会话统计") }, leadingIcon = { Icon(Icons.Default.BarChart, null) }, onClick = {
                        menu = false; scope.act(ctx) { infoDialog = "会话统计" to api.sessionStats(sessionId) }
                    })
                    DropdownMenuItem(text = { Text("可用命令与技能") }, leadingIcon = { Icon(Icons.Default.Terminal, null) }, onClick = {
                        menu = false; scope.act(ctx) {
                            val cmds = try { api.commands(sessionId) } catch (e: Exception) { jsonOf("error" to e.userText()) }
                            val sk = try { api.skills(sessionId) } catch (e: Exception) { jsonOf("error" to e.userText()) }
                            infoDialog = "命令与技能" to jsonOf("commands" to cmds, "skills" to sk)
                        }
                    })
                    DropdownMenuItem(text = { Text("导出会话日志") }, leadingIcon = { Icon(Icons.Default.Download, null) }, onClick = {
                        menu = false; scope.act(ctx) { exportLog(ctx, api, sessionId) }
                    })
                    DropdownMenuItem(text = { Text("会话目标") }, leadingIcon = { Icon(Icons.Default.Flag, null) }, onClick = {
                        menu = false; scope.act(ctx) { infoDialog = "会话目标" to api.sessionGoal(sessionId) }
                    })
                }
                DropdownMenuItem(text = { Text("刷新") }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { menu = false; scope.launch { c.pullIncremental() } })
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            Box(Modifier.weight(1f)) {
                if (c.loading && c.messages.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center))
                else if (c.loadError != null && c.messages.isEmpty()) ErrorBox(c.loadError!!) { c.start() }
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (c.hasMore) item { TextButton(onClick = { followTail = false; scope.launch { c.loadOlder() } }, Modifier.fillMaxWidth()) { Text("加载更早的消息") } }
                    items(c.messages, key = { it.str("id") + it.str("localState").take(4) }) { m ->
                        MessageItem(m, api, sessionId, onStep = { stepFor = it }, onRetry = { mm ->
                            scope.launch { c.send(mm.str("text"), emptyList(), "queue", retryOf = mm) }
                        })
                    }
                    val live = c.liveSteps
                    if (c.running && (live?.steps?.isNotEmpty() == true || c.streamingText.isNotEmpty() || c.thinking)) item(key = "live") {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("DSH", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp)); AiLabel()
                                if (c.thinking && c.streamingText.isEmpty()) { Spacer(Modifier.width(6.dp)); Text("思考中…", style = MaterialTheme.typography.labelSmall) }
                            }
                            if (live != null && live.steps.isNotEmpty()) StepsView(live.steps, live.steps.size, { stepFor = it }, live = true)
                            if (c.streamingText.isNotEmpty()) MarkdownText(c.streamingText)
                        }
                    } else if (c.running) item(key = "running") {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                            Text("AI 正在处理…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (!followTail) SmallFloatingActionButton(onClick = { followTail = true; scope.launch { val n = list.layoutInfo.totalItemsCount; if (n > 0) list.animateScrollToItem(n - 1) } },
                    Modifier.align(Alignment.BottomEnd).padding(12.dp)) { Icon(Icons.Default.KeyboardArrowDown, "到底部") }
            }
            c.interactionError?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            c.approvals.forEach { card -> ApprovalCardView(card) { allow, reason -> scope.launch { c.answerApproval(card, allow, reason) } } }
            c.questions.forEach { card -> QuestionCardView(card) { answers -> scope.launch { c.answerQuestion(card, answers) } } }
            // 附件条
            if (attachments.isNotEmpty() || uploading != null) LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(attachments, key = { it.id }) { a ->
                    InputChip(selected = false, onClick = { attachments.remove(a) },
                        label = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
                        avatar = {
                            val bmp = remember(a.id) { a.preview?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                            if (bmp != null) Image(bmp, null, Modifier.size(24.dp), contentScale = ContentScale.Crop) else Icon(Icons.Default.AttachFile, null, Modifier.size(18.dp))
                        },
                        trailingIcon = { Icon(Icons.Default.Close, "移除", Modifier.size(16.dp)) })
                }
                uploading?.let { item { AssistChip(onClick = {}, label = { Text(it) }, leadingIcon = { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) }) } }
            }
            // 输入区
            Surface(tonalElevation = 2.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (c.running && !isSub) Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !steer, onClick = { steer = false }, label = { Text("排队") })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(selected = steer, onClick = { steer = true }, label = { Text("插话（打断当前步）") })
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        var attachMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { attachMenu = true }) { Icon(Icons.Default.AddCircleOutline, "附件") }
                            DropdownMenu(attachMenu, { attachMenu = false }) {
                                DropdownMenuItem(text = { Text("图片") }, leadingIcon = { Icon(Icons.Default.Image, null) }, onClick = {
                                    attachMenu = false; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                })
                                if (!isSub) DropdownMenuItem(text = { Text("文件（传到电脑收件箱）") }, leadingIcon = { Icon(Icons.Default.AttachFile, null) }, onClick = {
                                    attachMenu = false; pickFile.launch(arrayOf("*/*"))
                                })
                            }
                        }
                        OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(if (c.running) "补充说明…" else "发消息给 DSH") }, maxLines = 6)
                        if (c.running && input.isBlank() && attachments.isEmpty()) {
                            IconButton(onClick = { scope.act(ctx) { c.stopTurn() } }, enabled = !c.stopping) { Icon(Icons.Default.StopCircle, "停止", tint = MaterialTheme.colorScheme.error) }
                        } else {
                            IconButton(onClick = {
                                val text = input; val att = attachments.toList()
                                input = ""; attachments.clear(); followTail = true
                                scope.launch { c.send(text, att, if (steer) "steer" else "queue") }
                            }, enabled = (input.isNotBlank() || attachments.isNotEmpty()) && uploading == null) { Icon(Icons.AutoMirrored.Filled.Send, "发送") }
                        }
                    }
                }
            }
        }
    }

    stepFor?.let { StepDetailSheet(api, sessionId, it) { stepFor = null } }
    if (showModels) c.models?.let { info ->
        ModelPickerDialog(info, { showModels = false }) { p, m, e ->
            scope.launch {
                try { api.selectModel(sessionId, p, m, e); c.pendingSelection = null; c.loadModels(); toast(ctx, "已切换到 $m") }
                catch (ex: Exception) { c.pendingSelection = jsonOf("provider" to p, "model" to m, "reasoningEffort" to e); toast(ctx, "将随下一条消息切换（${ex.userText()}）") }
            }
        }
    }
    if (renaming) InputDialog("重命名会话", title, onDismiss = { renaming = false }) { t ->
        if (t.isNotBlank()) scope.act(ctx, "已重命名") { api.rename(sessionId, t.trim()); title = t.trim() }
    }
    infoDialog?.let { (t, j) ->
        AlertDialog(onDismissRequest = { infoDialog = null }, confirmButton = { TextButton(onClick = { infoDialog = null }) { Text("关闭") } },
            title = { Text(t) }, text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { JsonTree(j, startExpanded = true) } })
    }
}

