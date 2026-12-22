package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** 离线提示条：正在显示缓存。 */
@Composable
fun OfflineBanner(savedAt: Long, reason: String?, onRetry: () -> Unit) {
    InfoBanner(L.t("离线 · 显示 ${formatTime(savedAt)} 的本地缓存", "Offline · showing cache from ${formatTime(savedAt)}") +
        (reason?.let { "\n" + it.take(80) } ?: ""), "warn", Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        TextButton(onClick = onRetry) { Text(L.t("重试", "Retry")) }
    }
}

/** 消息行上的本地标记：已插话 / 已排队。 */
@Composable
fun MarkChip(mark: String) {
    val (text, color) = when (mark) {
        "steer" -> L.t("已插话注入当前步", "Steered into current step") to MaterialTheme.colorScheme.tertiaryContainer
        else -> L.t("已排队 · 下一轮处理", "Queued · next turn") to MaterialTheme.colorScheme.secondaryContainer
    }
    Tag(text, color)
}

/**
 * 排队条：运行中追加的「排队」消息，在宿主真正处理前可以编辑、撤回，或改为立即插话。
 * 数据来自会话流的 session/queue 帧，操作走 POST /session/queue/update。
 */
@Composable
fun QueueDock(c: ChatController, running: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var confirmRemove by remember { mutableStateOf<JsonObject?>(null) }
    if (c.queue.isEmpty()) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Schedule, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(L.t("排队中（${c.queue.size}）· 本轮结束后依次发送", "Queued (${c.queue.size}) · sent after this turn"), style = MaterialTheme.typography.labelLarge)
            }
            c.queue.forEach { item ->
                val text = ChatController.queueText(item)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text.ifBlank { L.t("（非文本内容）", "(non-text content)") }, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { editing = item }, Modifier.size(32.dp)) { Icon(Icons.Default.Edit, L.t("编辑", "Edit"), Modifier.size(16.dp)) }
                    if (running) IconButton(onClick = { scope.act(ctx, L.t("已改为插话", "Steered")) { c.queueSteer(item) } }, Modifier.size(32.dp)) {
                        Icon(Icons.Default.Bolt, L.t("立即插话", "Steer now"), Modifier.size(16.dp))
                    }
                    IconButton(onClick = { confirmRemove = item }, Modifier.size(32.dp)) { Icon(Icons.Default.Undo, L.t("撤回", "Withdraw"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    editing?.let { item ->
        InputDialog(L.t("编辑排队消息", "Edit queued message"), ChatController.queueText(item), onDismiss = { editing = null }) { t ->
            if (t.isNotBlank()) scope.act(ctx, L.t("已更新", "Updated")) { c.queueEdit(item, t.trim()) }
        }
    }
    confirmRemove?.let { item ->
        ConfirmDialog(L.t("撤回排队消息", "Withdraw queued message"), L.t("这条消息还没发给 AI，撤回后不会再发送。", "This message has not reached the AI yet; it will not be sent."),
            L.t("撤回", "Withdraw"), danger = true, onDismiss = { confirmRemove = null }) {
            scope.act(ctx, L.t("已撤回", "Withdrawn")) { c.queueRemove(item) }
        }
    }
}

/**
 * 本轮结束摘要卡：这一轮改了哪些文件（可看 diff）、产出文件现在还在不在、
 * 停止交代（做了什么 / 看到了什么 / 没做完的 / 对外发出几次）。
 */
@Composable
fun RunSummaryCard(c: ChatController, sessionId: String) {
    val s = c.summary ?: return
    val scope = rememberCoroutineScope()
    var expanded by remember(s.turn) { mutableStateOf(false) }
    var diffFor by remember { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(s.loaded) { if (s.loaded) expanded = true }
    val stop = s.stop
    val hasStop = stop != null && (stop.strs("did").isNotEmpty() || stop.strs("saw").isNotEmpty() || stop.strs("unfinished").isNotEmpty() || stop.str("closing").isNotEmpty())
    val fileRows = if (s.changes.isNotEmpty()) s.changes else s.fileCounts
    val outcome = s.lifecycle?.str("outcome")?.ifEmpty { null } ?: s.lifecycle?.str("state")?.ifEmpty { null }
    if (s.loaded && !hasStop && fileRows.isEmpty() && s.artifacts.isEmpty()) return
    // 没加载前：只有这一轮改过文件或非正常结束时才摆出折叠卡，免得每条会话都多一行
    if (!s.loaded && !c.summaryLoading && s.fileCounts.isEmpty() && (outcome == null || outcome == "completed" || outcome == "running")) return
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth().clickable {
                expanded = !expanded
                if (expanded && !s.loaded) scope.launch { c.loadSummary() }
            }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Summarize, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(L.t("本轮摘要 · 第 ${s.turn} 轮", "Run summary · turn ${s.turn}"), fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(6.dp)); AiLabel()
                    }
                    val bits = listOfNotNull(
                        if (fileRows.isNotEmpty()) L.t("改动 ${fileRows.size} 个文件", "${fileRows.size} files changed") else null,
                        stop?.int("outboundCount")?.takeIf { it > 0 }?.let { L.t("对外发出 $it 次", "$it outbound actions") },
                        outcome?.let { lifecycleLabel(it) },
                    )
                    Text(bits.joinToString(" · ").ifEmpty { L.t("点开查看这一轮做了什么", "Tap to see what this turn did") },
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (c.summaryLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (expanded && s.loaded) {
                if (stop != null) {
                    SummaryList(L.t("做了什么", "Did"), stop.strs("did"))
                    SummaryList(L.t("看到了什么", "Saw"), stop.strs("saw"))
                    SummaryList(L.t("没做完的", "Unfinished"), stop.strs("unfinished"), error = true)
                    stop.strOrNull("closing")?.takeIf { it.isNotBlank() }?.let {
                        Text(L.t("最后在想：", "Last thought: ") + it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (fileRows.isNotEmpty()) {
                    Text(L.t("改动的文件", "Changed files") + if (s.changesTruncated) L.t("（不完整）", " (partial)") else "",
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    val counts = s.fileCounts.associateBy { it.str("path") }
                    fileRows.forEach { f ->
                        val path = f.str("path")
                        val cnt = counts[path]
                        val art = s.artifacts.firstOrNull { it.str("path") == path }
                        Row(Modifier.fillMaxWidth().clickable(enabled = f.containsKey("oldText") || f.containsKey("newText")) { diffFor = f }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(path, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                            cnt?.longOrNull("added")?.let { Text("+$it", color = DshColors.add, style = MaterialTheme.typography.labelSmall); Spacer(Modifier.width(4.dp)) }
                            cnt?.longOrNull("removed")?.let { Text("-$it", color = DshColors.del, style = MaterialTheme.typography.labelSmall); Spacer(Modifier.width(4.dp)) }
                            art?.let { ArtifactChip(it) }
                        }
                    }
                }
                s.changesError?.let { Text(L.t("改动详情读不到：", "Changes unavailable: ") + it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                val extra = s.artifacts.filter { a -> fileRows.none { it.str("path") == a.str("path") } }
                if (extra.isNotEmpty()) {
                    Text(L.t("产出文件", "Artifacts"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    extra.forEach { a ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = a.str("status") == "ok") { Nav.push(Route.FilePreview(a.str("path"), sessionId)) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(a.str("path"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ArtifactChip(a)
                        }
                    }
                }
                TextButton(onClick = { scope.launch { c.summary = s.copy(loaded = false); c.loadSummary() } }) { Text(L.t("刷新摘要", "Refresh summary")) }
            }
        }
    }
    diffFor?.let { f ->
        AlertDialog(onDismissRequest = { diffFor = null }, confirmButton = {
            Row {
                TextButton(onClick = { diffFor = null; Nav.push(Route.FilePreview(f.str("path"), sessionId)) }) { Text(L.t("打开文件", "Open file")) }
                TextButton(onClick = { diffFor = null }) { Text(L.t("关闭", "Close")) }
            }
        }, title = { Text(f.str("path").substringAfterLast('/')) }, text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { TextDiff(f.strOrNull("oldText"), f.strOrNull("newText")) }
        })
    }
}

@Composable
private fun SummaryList(title: String, items: List<String>, error: Boolean = false) {
    if (items.isEmpty()) return
    Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    items.forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun ArtifactChip(a: JsonObject) = when (a.str("status")) {
    "ok" -> StatusChip(a.longOrNull("size")?.let { formatBytes(it) } ?: L.t("在", "present"), ok = true)
    "missing" -> StatusChip(L.t("已不在", "missing"), ok = false)
    "denied" -> StatusChip(L.t("无权读取", "denied"), ok = null)
    else -> StatusChip(a.str("status"))
}

private fun lifecycleLabel(s: String) = when (s) {
    "completed", "done", "ok" -> L.t("已完成", "completed")
    "aborted", "stopped", "cancelled" -> L.t("已停止", "stopped")
    "error", "failed" -> L.t("出错", "error")
    "max-tokens" -> L.t("输出到上限", "max tokens")
    "running" -> L.t("运行中", "running")
    else -> s
}

/**
 * 旁问：就着这条会话问一句，不写进会话日志。宿主插件目前如实回 side-question-unsupported，
 * 这里把原因翻成人话，不做假实现。
 */
@Composable
fun SideQuestionDialog(api: DshApi, sessionId: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("旁问（不打断主线）", "Side question")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(L.t("就着这条会话问一句，不写进会话记录，也不打断正在跑的这一轮。", "Ask about this session without adding to its log or interrupting the run."),
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 2, placeholder = { Text(L.t("例如：刚才那个报错是什么意思？", "e.g. What did that error mean?")) })
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            answer?.let { a ->
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AiLabel(); Spacer(Modifier.weight(1f))
                    TextButton(onClick = { copyAiText(ctx, "DSH", a); toast(ctx, L.t("已复制", "Copied")) }) { Text(L.t("复制", "Copy")) }
                }
                AiSelection { MarkdownText(a) }
            }
            note?.let { InfoBanner(it, "warn", Modifier.padding(top = 8.dp)) }
        }
    }, confirmButton = {
        TextButton(enabled = q.isNotBlank() && !busy, onClick = {
            busy = true; note = null; answer = null
            scope.launch {
                try {
                    val r = api.askSide(sessionId, q.trim())
                    val err = r.o("error")
                    when {
                        r.boolOrNull("ok") == false && err?.str("code") == "side-question-unsupported" ->
                            note = L.t("电脑上的 DSH 插件目前不支持旁问（宿主还没有「跑一轮但不落日志」的能力）。等插件更新后这里会直接可用；现在可以改用「分叉为新会话」来问。",
                                "The host plugin does not support side questions yet. Use “Fork to new session” instead for now.")
                        r.boolOrNull("ok") == false -> note = err?.str("message")?.ifBlank { null } ?: L.t("宿主拒绝了这次旁问", "Host rejected the request")
                        else -> answer = r.str("text").ifBlank { r.str("answer") }.ifBlank { r.o("answer").str("text") }.ifBlank { L.t("（宿主没有返回文字）", "(no text returned)") }
                    }
                } catch (e: ApiError) {
                    note = if (e.code == "side-question-unsupported") L.t("电脑上的 DSH 插件目前不支持旁问。", "The host plugin does not support side questions yet.") else e.userText()
                } catch (e: Exception) { note = e.userText() }
                busy = false
            }
        }) { Text(L.t("提问", "Ask")) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("关闭", "Close")) } })
}

/** 团队模式开关（POST /session/team-mode { sessionId, enabled }）。宿主不回当前状态，所以两个按钮都给。 */
@Composable
fun TeamModeDialog(api: DshApi, sessionId: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("团队模式", "Team mode")) }, text = {
        Column {
            Text(L.t("开启后，这条会话里的 AI 可以组建多个子代理分工协作（需要电脑上的 DSH 带 agent-teams 能力）。",
                "When on, the AI in this session may spin up a team of sub-agents (requires agent-teams on the host)."), style = MaterialTheme.typography.bodySmall)
            result?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }, confirmButton = {
        Row {
            TextButton(onClick = { scope.act(ctx) { api.setTeamMode(sessionId, false); result = L.t("已关闭团队模式", "Team mode off") } }) { Text(L.t("关闭", "Turn off")) }
            TextButton(onClick = { scope.act(ctx) { api.setTeamMode(sessionId, true); result = L.t("已开启团队模式", "Team mode on") } }) { Text(L.t("开启", "Turn on")) }
        }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("完成", "Done")) } })
}
