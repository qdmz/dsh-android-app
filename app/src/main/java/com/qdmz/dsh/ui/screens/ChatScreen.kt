package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.SendResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.qdmz.dsh.notify.Notifier
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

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
    key(api, sessionId, parentSessionId, subMode) {
        ChatContent(api, sessionId, initialTitle, parentSessionId, subMode)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatContent(api: DshApi, sessionId: String, initialTitle: String, parentSessionId: String?, subMode: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSub = parentSessionId != null
    val c = remember { ChatController(api, sessionId, scope, parentSessionId, subMode) }
    val drafts = AppState.offlineDrafts
    fun submit(request: ChatRequest) {
        scope.launch {
            if (c.send(request) == SendResult.OFFLINE && request.canQueue && c.draftTarget.valid) {
                drafts.enqueue(c.draftTarget, request.text, request.mode, request.id, request.selection)
                if (c.pendingSelection === request.selection) c.pendingSelection = null
                toast(ctx, L.t("网络不可用，已存离线草稿", "Offline. Message saved to the queue."))
            }
        }
    }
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
    var sideAsk by remember { mutableStateOf(false) }
    var exportNotice by remember { mutableStateOf(false) }
    var teamMode by remember { mutableStateOf(false) }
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
    // 阅读位置：打开时滚回上次看到的那条（离线缓存里记着），离开时记下屏幕顶部那条
    LaunchedEffect(c.restoreAnchor, c.messages.size) {
        val anchor = c.restoreAnchor
        if (anchor.isNotEmpty() && c.messages.isNotEmpty()) {
            val at = c.messages.indexOfFirst { it.str("id") == anchor }
            if (at >= 0 && at < c.messages.size - 3) {
                followTail = false
                list.scrollToItem(at + if (c.hasMore) 1 else 0)
            }
            c.restoreAnchor = ""
        }
    }
    DisposableEffect(c) {
        onDispose {
            val idx = list.firstVisibleItemIndex - if (c.hasMore) 1 else 0
            val atBottom = (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 2
            c.messages.getOrNull(idx)?.let { c.saveAnchor(if (atBottom) (c.messages.lastOrNull()?.str("id") ?: "") else it.str("id")) }
        }
    }

    // 逐个准备，避免多张大图并行解码；最后一个附件完成前不能发送半组内容。
    val uploadMutex = remember { Mutex() }
    var pendingUploads by remember { mutableIntStateOf(0) }
    fun addUri(uri: Uri, asImage: Boolean) {
        pendingUploads++
        scope.launch {
            try {
                uploadMutex.withLock {
                    uploading = L.t("准备附件…", "Preparing attachment…")
                    attachments += prepareAttachment(ctx, api, uri, asImage, sessionId.takeIf { !isSub }) { uploading = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(ctx, L.t("附件失败：", "Attachment failed: ") + e.userText())
            } finally {
                pendingUploads--
                if (pendingUploads == 0) uploading = null
            }
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris -> uris.forEach { addUri(it, true) } }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> uris.forEach { addUri(it, false) } }

    val voice = rememberVoiceInput { t -> input = if (input.isBlank()) t else "$input$t" }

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
        title = title.ifBlank { if (isSub) L.t("子代理", "Subagents") else L.t("会话", "Sessions") },
        subtitle = listOfNotNull(
            if (c.running) (if (c.stopping) L.t("正在停止…", "Stopping…") else L.t("运行中", "Running")) else null,
            if (c.offlineSince > 0) L.t("离线缓存", "Offline cache") else if (!c.connLive) L.t("轮询中", "Polling") else null,
            modelLabel.ifBlank { null },
        ).joinToString(" · "),
        actions = {
            if (!isSub) IconButton(onClick = { scope.launch { c.loadModels() }; showModels = true }) { Icon(Icons.Default.SmartToy, L.t("模型", "Model")) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, L.t("更多", "More")) }
            DropdownMenu(menu, { menu = false }) {
                if (!isSub) {
                    DropdownMenuItem(text = { Text(L.t("重命名", "Rename")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(text = { Text(L.t("子代理", "Subagents")) }, leadingIcon = { Icon(Icons.Default.AccountTree, null) }, onClick = { menu = false; Nav.push(Route.Subagents(sessionId)) })
                    DropdownMenuItem(text = { Text(L.t("会话定时任务", "Session schedules")) }, leadingIcon = { Icon(Icons.Default.Schedule, null) }, onClick = { menu = false; Nav.push(Route.ScheduleEdit(null, sessionId)) })
                    DropdownMenuItem(text = { Text(L.t("分叉为新会话", "Fork to new session")) }, leadingIcon = { Icon(Icons.Default.CallSplit, null) }, onClick = {
                        menu = false; scope.act(ctx, L.t("已分叉", "Forked")) { api.fork(sessionId).str("sessionId").takeIf { it.isNotEmpty() }?.let { Nav.push(Route.Chat(it)) } }
                    })
                    DropdownMenuItem(text = { Text(L.t("会话统计", "Session stats")) }, leadingIcon = { Icon(Icons.Default.BarChart, null) }, onClick = {
                        menu = false; scope.act(ctx) { infoDialog = L.t("会话统计", "Session stats") to api.sessionStats(sessionId) }
                    })
                    DropdownMenuItem(text = { Text(L.t("可用命令与技能", "Commands & skills")) }, leadingIcon = { Icon(Icons.Default.Terminal, null) }, onClick = {
                        menu = false; scope.act(ctx) {
                            val cmds = try { api.commands(sessionId) } catch (e: Exception) { jsonOf("error" to e.userText()) }
                            val sk = try { api.skills(sessionId) } catch (e: Exception) { jsonOf("error" to e.userText()) }
                            infoDialog = L.t("命令与技能", "Commands & skills") to jsonOf("commands" to cmds, "skills" to sk)
                        }
                    })
                    DropdownMenuItem(text = { Text(L.t("会话产物文件", "Session artifacts")) }, leadingIcon = { Icon(Icons.Default.FolderOpen, null) }, onClick = {
                        menu = false; SessionArtifactCache.put(sessionId, c.messages); Nav.push(Route.SessionArtifacts(sessionId))
                    })
                    DropdownMenuItem(text = { Text(L.t("导出会话日志", "Export session log")) }, leadingIcon = { Icon(Icons.Default.Download, null) }, onClick = {
                        menu = false; exportNotice = true
                    })
                    DropdownMenuItem(text = { Text(L.t("过程时间线（本轮）", "Run timeline (this turn)")) }, leadingIcon = { Icon(Icons.Default.Timeline, null) }, onClick = {
                        menu = false; scope.act(ctx) { infoDialog = L.t("过程时间线", "Run timeline") to (api.runTimeline(sessionId).o("run") ?: jsonOf()) }
                    })
                    DropdownMenuItem(text = { Text(L.t("旁问（不打断主线）", "Side question")) }, leadingIcon = { Icon(Icons.Default.QuestionAnswer, null) }, onClick = { menu = false; sideAsk = true })
                    DropdownMenuItem(text = { Text(L.t("团队模式", "Team mode")) }, leadingIcon = { Icon(Icons.Default.Groups, null) }, onClick = { menu = false; teamMode = true })
                    DropdownMenuItem(text = { Text(L.t("本轮摘要", "Run summary")) }, leadingIcon = { Icon(Icons.Default.Summarize, null) }, onClick = {
                        menu = false; c.refreshSummaryTurn(autoLoad = true); if (c.summary == null) toast(ctx, L.t("还没有已完成的一轮", "No finished turn yet"))
                    })
                    DropdownMenuItem(text = { Text(L.t("会话目标", "Session goal")) }, leadingIcon = { Icon(Icons.Default.Flag, null) }, onClick = {
                        menu = false; scope.act(ctx) { infoDialog = L.t("会话目标", "Session goal") to api.sessionGoal(sessionId) }
                    })
                }
                DropdownMenuItem(text = { Text(L.t("刷新", "Refresh")) }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { menu = false; scope.launch { c.pullIncremental() } })
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            if (c.offlineSince > 0) OfflineBanner(c.offlineSince, c.offlineError) { scope.launch { c.pullIncremental() } }
            Box(Modifier.weight(1f)) {
                if (c.loading && c.messages.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center))
                else if (c.loadError != null && c.messages.isEmpty()) ErrorBox(c.loadError!!) { c.start() }
                LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (c.hasMore) item { TextButton(onClick = { followTail = false; scope.launch { c.loadOlder() } }, Modifier.fillMaxWidth()) { Text(L.t("加载更早的消息", "Load earlier messages")) } }
                    items(c.messages, key = { it.str("id") + it.str("localState").take(4) }) { m ->
                        MessageItem(m, api, sessionId, onStep = { stepFor = it }, onRetry = { mm ->
                            submit(ChatRequest.retry(mm))
                        }, mark = c.marks[m.str("clientMessageId")])
                    }
                    if (!c.running && !isSub && c.summary != null) item(key = "summary-" + c.summary!!.turn) { RunSummaryCard(c, sessionId) }
                    val live = c.liveSteps
                    if (c.running && (live?.steps?.isNotEmpty() == true || c.streamingText.isNotEmpty() || c.thinking)) item(key = "live") {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("DSH", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp)); AiLabel()
                                if (c.thinking && c.streamingText.isEmpty()) { Spacer(Modifier.width(6.dp)); Text(L.t("思考中…", "Thinking…"), style = MaterialTheme.typography.labelSmall) }
                            }
                            if (live != null && live.steps.isNotEmpty()) StepsView(live.steps, live.steps.size, { stepFor = it }, live = true)
                            if (c.streamingText.isNotEmpty()) AiSelection { MarkdownText(c.streamingText) }
                        }
                    } else if (c.running) item(key = "running") {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                            Text(L.t("AI 正在处理…", "AI is working…"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (!followTail) SmallFloatingActionButton(onClick = { followTail = true; scope.launch { val n = list.layoutInfo.totalItemsCount; if (n > 0) list.animateScrollToItem(n - 1) } },
                    Modifier.align(Alignment.BottomEnd).padding(12.dp)) { Icon(Icons.Default.KeyboardArrowDown, L.t("到底部", "To bottom")) }
            }
            c.interactionError?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            // 后台任务条（session/jobs）：运行中的可取消
            if (c.jobs.isNotEmpty()) Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(L.t("后台任务（${c.jobs.size}）", "Background jobs (${c.jobs.size})"), style = MaterialTheme.typography.labelLarge)
                    c.jobs.take(6).forEach { j ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (j.str("status") == "running") CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp) else Icon(Icons.Default.TaskAlt, null, Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(j.str("label"), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                j.strOrNull("detail")?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            StatusChip(jobStatusLabel(j.str("status")), ok = when (j.str("status")) { "completed" -> true; "failed", "killed" -> false; else -> null })
                            if (j.str("status") == "running") TextButton(onClick = { scope.act(ctx, L.t("已请求取消", "Cancel requested")) { api.jobsCancel(sessionId.takeIf { !isSub }, j.str("id")) } }) { Text(L.t("取消", "Cancel")) }
                        }
                    }
                }
            }
            c.workflowRuns.filter { it.str("status") == "running" }.take(3).forEach { w ->
                InfoBanner(L.t("工作流运行中：", "Workflow running: ") + w.str("title").ifBlank { w.str("name").ifBlank { w.str("id") } })
            }
            if (!isSub) QueueDock(c, c.running)
            c.approvals.forEach { card -> ApprovalCardView(card) { allow, reason -> scope.launch { c.answerApproval(card, allow, reason) } } }
            c.questions.forEach { card -> QuestionCardView(card) { answers -> scope.launch { c.answerQuestion(card, answers) } } }
            // 附件条
            if (attachments.isNotEmpty() || uploading != null) LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(attachments, key = { it.id }) { a ->
                    InputChip(selected = false, onClick = { attachments.remove(a) },
                        label = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
                        avatar = {
                            if (a.preview != null) coil.compose.AsyncImage(model = a.preview, contentDescription = null,
                                modifier = Modifier.size(24.dp), contentScale = ContentScale.Crop)
                            else Icon(Icons.Default.AttachFile, null, Modifier.size(18.dp))
                        },
                        trailingIcon = { Icon(Icons.Default.Close, L.t("移除", "Remove"), Modifier.size(16.dp)) })
                }
                uploading?.let { item { AssistChip(onClick = {}, label = { Text(it) }, leadingIcon = { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) }) } }
            }
            // 离线草稿（三期）：断网排队、恢复自动发送
            OfflineDraftsBanner(drafts, c.draftTarget,
                onSend = { d -> c.send(ChatRequest.replay(d), fromQueue = true) },
                onRestore = { text -> input = if (input.isBlank()) text else "$input\n$text" },
            )
            // 输入区
            ChatInputBar(
                input = input, onInput = { input = it }, running = c.running, isSub = isSub, steer = steer, onSteer = { steer = it },
                listening = voice.listening, partial = voice.partial, onVoice = { if (voice.listening) voice.stop() else voice.start() },
                showStop = c.running && input.isBlank() && attachments.isEmpty(), stopping = c.stopping,
                canSend = (input.isNotBlank() || attachments.isNotEmpty()) && pendingUploads == 0,
                onPickImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onPickFile = { pickFile.launch(arrayOf("*/*")) },
                onStop = { scope.act(ctx) { c.stopTurn() } },
                onSend = {
                    if (pendingUploads == 0 && (input.isNotBlank() || attachments.isNotEmpty())) {
                        val request = ChatRequest.create(input, attachments.toList(), if (steer) "steer" else "queue", c.pendingSelection)
                        input = ""; attachments.clear(); followTail = true
                        steer = false
                        submit(request)
                    }
                },
            )
        }
    }

    stepFor?.let { StepDetailSheet(api, sessionId, it) { stepFor = null } }
    if (showModels) c.models?.let { info ->
        ModelPickerDialog(info, { showModels = false }) { p, m, e ->
            scope.launch {
                try { api.selectModel(sessionId, p, m, e); c.pendingSelection = null; c.loadModels(); toast(ctx, L.t("已切换到 $m", "Switched to $m")) }
                catch (ex: Exception) { c.pendingSelection = jsonOf("provider" to p, "model" to m, "reasoningEffort" to e); toast(ctx, L.t("将随下一条消息切换（${ex.userText()}）", "Will switch with the next message (${ex.userText()})")) }
            }
        }
    }
    if (sideAsk) SideQuestionDialog(api, sessionId) { sideAsk = false }
    // v1.1.7 合规：会话日志（ZIP）含 AI 生成内容且无法写入声明，导出前提示
    if (exportNotice) ConfirmDialog(L.t("导出会话日志", "Export session log"),
        L.t("日志中含 AI 生成的内容，压缩包无法写入 AI 生成声明。导出后请勿删除或隐匿其 AI 生成属性；对外提供或传播时请注明「AI 生成」。",
            "The log contains AI-generated content and the archive can't carry an AI-generated notice. Don't remove or hide that it is AI-generated, and label it \"AI-generated\" when sharing it."),
        L.t("我知道了，导出", "Got it, export"), onDismiss = { exportNotice = false }) { exportNotice = false; scope.act(ctx) { exportLog(ctx, api, sessionId) } }
    if (teamMode) TeamModeDialog(api, sessionId) { teamMode = false }
    if (renaming) InputDialog(L.t("重命名会话", "Rename session"), title, onDismiss = { renaming = false }) { t ->
        if (t.isNotBlank()) scope.act(ctx, L.t("已重命名", "Renamed")) { api.rename(sessionId, t.trim()); title = t.trim() }
    }
    infoDialog?.let { (t, j) ->
        AlertDialog(onDismissRequest = { infoDialog = null }, confirmButton = { TextButton(onClick = { infoDialog = null }) { Text(L.t("关闭", "Close")) } },
            title = { Text(t) }, text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { ReadableData(j) } })
    }
}

private fun jobStatusLabel(s: String) = when (s) {
    "running" -> L.t("运行中", "Running"); "stopping" -> L.t("停止中", "Stopping"); "completed" -> L.t("已完成", "Completed"); "killed" -> L.t("已取消", "Cancelled"); "failed" -> L.t("失败", "Failed"); else -> s
}

/** 聊天输入栏（无状态，便于截图测试）：圆角胶囊输入框，附件 / 语音在框内，右侧圆形发送 / 停止按钮。 */
@Composable
fun ChatInputBar(
    input: String, onInput: (String) -> Unit, running: Boolean, isSub: Boolean, steer: Boolean, onSteer: (Boolean) -> Unit,
    listening: Boolean, partial: String, onVoice: () -> Unit, showStop: Boolean, stopping: Boolean, canSend: Boolean,
    onPickImage: () -> Unit, onPickFile: () -> Unit, onStop: () -> Unit, onSend: () -> Unit,
) {
    Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
        Column(Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)) {
            if (running && !isSub) Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !steer, onClick = { onSteer(false) }, label = { Text(L.t("排队", "Queue")) },
                    leadingIcon = if (!steer) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null)
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = steer, onClick = { onSteer(true) }, label = { Text(L.t("插话（打断当前步）", "Steer (interrupt current step)"), maxLines = 1) },
                    leadingIcon = if (steer) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.heightIn(min = 52.dp)) {
                        var attachMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { attachMenu = true }) { Icon(Icons.Default.Add, L.t("附件", "Attach"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            DropdownMenu(attachMenu, { attachMenu = false }) {
                                DropdownMenuItem(text = { Text(L.t("图片", "Image")) }, leadingIcon = { Icon(Icons.Default.Image, null) }, onClick = {
                                    attachMenu = false; onPickImage()
                                })
                                if (!isSub) DropdownMenuItem(text = { Text(L.t("文件（传到电脑收件箱）", "File (to host inbox)")) }, leadingIcon = { Icon(Icons.Default.AttachFile, null) }, onClick = {
                                    attachMenu = false; onPickFile()
                                })
                            }
                        }
                        TextField(input, onInput, Modifier.weight(1f),
                            placeholder = { Text(if (listening) (partial.ifBlank { L.t("正在听…", "Listening…") }) else if (running) L.t("补充说明…", "Add more…") else L.t("发消息给 DSH", "Message DSH"), maxLines = 1) },
                            maxLines = 6, textStyle = MaterialTheme.typography.bodyLarge,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            ))
                        IconButton(onClick = onVoice) {
                            Icon(if (listening) Icons.Default.GraphicEq else Icons.Default.Mic, L.t("语音输入", "Voice input"), tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (showStop) {
                    FilledIconButton(onClick = onStop, enabled = !stopping, modifier = Modifier.size(52.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                        Icon(Icons.Default.Stop, L.t("停止", "Stop"))
                    }
                } else {
                    FilledIconButton(onClick = onSend, enabled = canSend, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.Send, L.t("发送", "Send")) }
                }
            }
        }
    }
}
