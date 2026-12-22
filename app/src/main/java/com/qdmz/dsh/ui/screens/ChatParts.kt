@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** 一条消息。普通消息按 role 画气泡；特殊行按 kind 画系统行。 */
@Composable
fun MessageItem(m: JsonObject, api: DshApi, sessionId: String, onStep: (JsonObject) -> Unit, onRetry: (JsonObject) -> Unit, mark: String? = null) {
    val kind = m.str("kind")
    val role = m.str("role")
    when {
        kind == "turn-error" -> SystemCard(Icons.Default.ErrorOutline, L.t("本轮出错", "Turn failed"), m.str("message").ifBlank { m.str("text") }, error = true)
        kind == "command" -> SystemLine(L.t("命令 /${m.str("name")}", "Command /${m.str("name")}") + (m.str("status").takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""))
        kind == "compaction" -> SystemLine(L.t("上下文已压缩", "Context compacted") + m.str("text").takeIf { it.isNotEmpty() }?.let { L.t("：${it.take(80)}", ": ${it.take(80)}") }.orEmpty())
        kind == "retry" -> SystemLine(L.t("模型请求重试中…", "Retrying model request…") + m.str("message").take(80))
        kind == "wake" -> SystemLine(L.t("定时任务唤醒", "Scheduled wake-up") + m.str("text").take(60).let { if (it.isEmpty()) "" else L.t("：$it", ": $it") })
        kind == "question-reply" -> QuestionReplyView(m)
        role == "user" -> UserBubble(m, api, sessionId, onRetry, mark)
        role == "assistant" -> AssistantBlock(m, api, sessionId, onStep)
        kind.isNotEmpty() -> SystemLine("[$kind] " + m.str("text").ifBlank { m.str("message") }.take(160))
        else -> if (m.str("text").isNotBlank()) AssistantBlock(m, api, sessionId, onStep)
    }
}

@Composable
private fun SystemLine(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        Text(text, Modifier.padding(horizontal = 10.dp).widthIn(max = 260.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
}

@Composable
private fun SystemCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, error: Boolean = false) {
    val sem = DshColors.semantic
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = MaterialTheme.shapes.small,
        color = if (error) sem.dangerContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (error) sem.danger else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (error) sem.onDangerContainer else MaterialTheme.colorScheme.onSurface)
                if (text.isNotBlank()) SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, color = if (error) sem.onDangerContainer else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun UserBubble(m: JsonObject, api: DshApi, sessionId: String, onRetry: (JsonObject) -> Unit, mark: String? = null) {
    val local = m.str("localState")
    Column(Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), horizontalAlignment = Alignment.End) {
        val imgs = m.objs("images") + m.objs("localBlocks").filter { it.str("type") == "image" }
        imgs.forEach { MessageImage(it, api, sessionId) }
        if (m.str("text").isNotBlank()) Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(20.dp, 6.dp, 20.dp, 20.dp)) {
            SelectionContainer { Text(m.str("text"), Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.bodyMedium) }
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (mark != null && !local.startsWith("failed")) { MarkChip(mark); Spacer(Modifier.width(6.dp)) }
            when {
                local == "sending" -> Text(L.t("发送中…", "Sending…"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                local.startsWith("failed") -> TextButton(onClick = { onRetry(m) }) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(14.dp), tint = DshColors.del)
                    Text(L.t("发送失败，点按重试（${local.removePrefix("failed:").take(40)}）", "Send failed, tap to retry (${local.removePrefix("failed:").take(40)})"), color = DshColors.del, style = MaterialTheme.typography.labelSmall)
                }
                else -> Text(formatTime(m.long("time")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun AssistantBlock(m: JsonObject, api: DshApi, sessionId: String, onStep: (JsonObject) -> Unit) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DshAvatar()
            Spacer(Modifier.width(8.dp))
            Text("DSH", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            AiLabel()
            Spacer(Modifier.width(6.dp))
            Text(formatTime(m.long("time")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.weight(1f))
            if (m.str("text").isNotBlank()) IconButton(onClick = { favoriteNow(ctx, "", aiMarked(m.str("text")), "text", "", sessionId) }, Modifier.size(28.dp)) {
                Icon(Icons.Default.StarBorder, L.t("收藏", "Favorite"), Modifier.size(14.dp))
            }
            if (m.str("text").isNotBlank()) IconButton(onClick = { copyAiText(ctx, "DSH", m.str("text")); toast(ctx, L.t("已复制", "Copied")) }, Modifier.size(28.dp)) {
                Icon(Icons.Default.ContentCopy, L.t("复制", "Copy"), Modifier.size(14.dp))
            }
        }
        m.o("turnProcess")?.let { tp -> if (tp.objs("steps").isNotEmpty()) StepsView(tp.objs("steps"), tp.int("count"), onStep) }
        val tools = m.objs("blocks").filter { it.str("type") == "tool-call" }
        if (tools.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { tools.forEach { b -> ToolCallChip(b) } }
        m.objs("images").forEach { MessageImage(it, api, sessionId) }
        if (m.str("text").isNotBlank()) {
            // 链接点击不再静默：http 开浏览器，文件路径开产物页，其它 scheme 明确提示
            val uriHandler = remember(ctx, sessionId) { object : androidx.compose.ui.platform.UriHandler {
                override fun openUri(uri: String) {
                    when {
                        uri.startsWith("http://") || uri.startsWith("https://") ->
                            try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri))) }
                            catch (_: Exception) { toast(ctx, L.t("打不开这个链接", "Can't open this link")) }
                        uri.contains('/') && uri.substringAfterLast('.', "").lowercase() in
                            setOf("mp4","webm","mov","mp3","wav","html","htm","pdf","png","jpg","jpeg","gif","webp","zip","md","txt","json","csv","apk") ->
                            Nav.push(Route.Artifact(uri, uri.substringAfterLast('/'), sessionId))
                        else -> toast(ctx, L.t("这个链接 App 打不开：", "Can't open: ") + uri.take(60))
                    }
                }
            } }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides uriHandler) {
                AiSelection { MarkdownText(m.str("text"), Modifier.padding(top = 4.dp)) }
            }
        }
        // 产物文件卡：presentedFiles + 正文识别出的路径/链接，点开预览（html/mp4/图片…），不再无反应
        val arts = remember(m) { artifactsOfMessage(m) }
        if (arts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            arts.forEach { a ->
                Surface(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { Nav.push(Route.Artifact(a.path, a.name, sessionId)) },
                    shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(artifactIcon(a.kind), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(a.size?.let { formatBytes(it) } ?: "", when (a.kind) {
                                ArtifactRef.Kind.VIDEO -> L.t("视频 · 点开播放", "Video · tap to play")
                                ArtifactRef.Kind.HTML -> L.t("网页 · 点开预览", "Web page · tap to preview")
                                ArtifactRef.Kind.IMAGE -> L.t("图片 · 点开查看", "Image · tap to view")
                                else -> L.t("点开预览 / 下载", "Tap to preview / download")
                            }).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        m.objs("unavailableImages").takeIf { it.isNotEmpty() }?.let { Text(L.t("${it.size} 张图片暂时取不回", "${it.size} images can't be fetched right now"), style = MaterialTheme.typography.labelSmall) }
    }
}

/** 助手头像：主色圆底 + 星芒图标。 */
@Composable
fun DshAvatar(size: Int = 24) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = androidx.compose.foundation.shape.CircleShape, modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.AutoAwesome, null, Modifier.size((size * 0.58).dp), tint = MaterialTheme.colorScheme.primary) }
    }
}

/** 工具调用卡片：图标 + 名称 + 状态（运行中 / 出错 / 已停止 / 完成）。 */
@Composable
private fun ToolCallChip(b: JsonObject) {
    val phase = b.o("phase")
    val state = b.str("state")
    val sem = DshColors.semantic
    val (tint, stateText) = when (state) {
        "running" -> MaterialTheme.colorScheme.primary to L.t("运行中", "running")
        "error" -> sem.danger to L.t("出错", "error")
        "stopped" -> MaterialTheme.colorScheme.outline to L.t("已停止", "stopped")
        else -> sem.ok to null
    }
    val label = buildString {
        append(b.str("name").ifBlank { L.t("工具", "Tool") })
        if (phase != null) append(" · ${phase.int("index")}/${phase.int("total")} ${phase.str("label")}")
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state == "running") CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            else Icon(when (state) { "error" -> Icons.Default.ErrorOutline; "stopped" -> Icons.Default.StopCircle; else -> Icons.Default.Build }, null, Modifier.size(14.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stateText != null) { Spacer(Modifier.width(6.dp)); Text(stateText, style = MaterialTheme.typography.labelSmall, color = tint) }
        }
    }
}

/** 过程清单（工具调用 / 思考），点开取详情。 */
@Composable
fun StepsView(steps: List<JsonObject>, count: Int, onStep: (JsonObject) -> Unit, live: Boolean = false) {
    var open by remember { mutableStateOf(live) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                if (live) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp) else Icon(Icons.Default.Checklist, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                val running = steps.lastOrNull()?.str("summary")?.takeIf { live } ?: ""
                Text(if (live) L.t("进行中 · ${steps.size} 步 ${running.take(30)}", "In progress · ${steps.size} steps ${running.take(30)}") else L.t("过程 · ${maxOf(count, steps.size)} 步", "Process · ${maxOf(count, steps.size)} steps"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp))
            }
            if (open) steps.forEach { s ->
                val state = s.str("state")
                Row(Modifier.fillMaxWidth().clickable { onStep(s) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = when { s.str("kind") == "think" -> Icons.Default.Psychology; state == "error" -> Icons.Default.Error; state == "running" -> Icons.Default.HourglassTop; else -> Icons.Default.CheckCircleOutline }
                    Icon(icon, null, Modifier.size(14.dp), tint = when { state == "error" -> DshColors.del; s.str("kind") == "think" -> MaterialTheme.colorScheme.tertiary; state == "running" -> MaterialTheme.colorScheme.primary; else -> DshColors.add })
                    Spacer(Modifier.width(8.dp))
                    Text((if (s.str("kind") == "think") L.t("思考", "Thinking") else s.str("name").ifBlank { L.t("工具", "Tool") }) + "  " + s.str("summary"),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepDetailSheet(api: DshApi, sessionId: String, step: JsonObject, onDismiss: () -> Unit) {
    val loader = rememberLoader(step) { api.step(sessionId, step).o("step") ?: throw ApiError(0, "bad-response", L.t("过程详情缺少 step", "Step details missing")) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 640.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(if (step.str("kind") == "think") L.t("思考过程", "Reasoning") else step.str("name").ifBlank { L.t("工具调用", "Tool call") }, style = MaterialTheme.typography.titleMedium)
            Text(step.str("summary"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val st = loader.state
            when {
                st.loading && st.data == null -> CircularProgressIndicator()
                st.error != null && st.data == null -> Text(st.error, color = MaterialTheme.colorScheme.error)
                st.data != null -> {
                    val d = st.data
                    Row { AiLabel(); Spacer(Modifier.width(6.dp)); Text(L.t("状态：${d.str("state").ifBlank { step.str("state") }}", "State: ${d.str("state").ifBlank { step.str("state") }}") + if (d.bool("live")) L.t("（进行中）", " (in progress)") else "", style = MaterialTheme.typography.labelSmall) }
                    if (d.str("text").isNotBlank()) { Spacer(Modifier.height(8.dp)); AiSelection { MarkdownText(d.str("text")) } }
                    if (d.str("argsRaw").isNotBlank()) { SectionLabel(L.t("参数", "Arguments")); CodeBlock(prettyJson(d.str("argsRaw")), "json", maxLines = 200) }
                    d.objs("diffs").forEach { f ->
                        SectionLabel(L.t("改动：", "Changes: ") + f.str("path"))
                        TextDiff(f.strOrNull("oldText"), f.strOrNull("newText"))
                    }
                    if (d.str("output").isNotBlank()) { SectionLabel(L.t("输出", "Output")); CodeBlock(d.str("output"), "", maxLines = 400) }
                    if (d.bool("truncated")) Text(L.t("（内容过长，已截断）", "(truncated)"), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SectionLabel(t: String) {
    Text(t, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

fun prettyJson(s: String): String = try {
    kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), DshJson.parseToJsonElement(s))
} catch (_: Exception) { s }

/** 消息图片：内联 base64 直接解；引用模式按 attachmentId 去 /session/attachment 取。 */
@Composable
fun MessageImage(img: JsonObject, api: DshApi, sessionId: String) {
    var bytes by remember(img) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(img) { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    LaunchedEffect(img) {
        try {
            val data = img.str("data").ifEmpty {
                val aid = img.str("attachmentId")
                if (aid.isNotEmpty()) api.attachment(sessionId, aid).str("data") else ""
            }
            bytes = if (data.isNotEmpty()) withContext(Dispatchers.Default) { java.util.Base64.getMimeDecoder().decode(data) } else null
            if (bytes == null) failed = true
        } catch (_: Exception) { failed = true }
    }
    val data = bytes
    when {
        data != null -> {
            // Coil 解码（支持 ByteArray 模型，自动下采样）
            coil.compose.AsyncImage(model = data, contentDescription = img.str("name"),
                modifier = Modifier.padding(vertical = 4.dp).sizeIn(maxWidth = 240.dp, maxHeight = 240.dp).clickable { full = true }, contentScale = ContentScale.Fit)
            if (full) androidx.compose.ui.window.Dialog(onDismissRequest = { full = false }) {
                coil.compose.AsyncImage(model = data, contentDescription = null, modifier = Modifier.fillMaxWidth().clickable { full = false }, contentScale = ContentScale.Fit)
            }
        }
        failed -> Text(L.t("🖼 图片不可读（${img.str("name")}）", "🖼 Image unreadable (${img.str("name")})"), style = MaterialTheme.typography.labelSmall)
        else -> Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp)) }
    }
}

@Composable
private fun QuestionReplyView(m: JsonObject) {
    val qr = m.o("questionReply") ?: return
    val answers = qr.objs("answers").associateBy { it.str("id") }
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(L.t("问答记录", "Q&A"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            qr.objs("questions").forEach { q ->
                Text(q.str("question"), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                val a = answers[q.str("id")]
                val txt = (a.strs("selected") + listOfNotNull(a.strOrNull("custom"))).joinToString(L.t("、", ", "))
                Text("→ " + txt.ifBlank { L.t("（未答）", "(no answer)") }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** 审批卡：允许一次 / 拒绝（可附理由）。 */
@Composable
fun ApprovalCardView(card: ApprovalCard, onAnswer: (allow: Boolean, reason: String?) -> Unit) {
    var rejecting by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, null, tint = DshColors.warn); Spacer(Modifier.width(6.dp))
                Text(L.t("需要审批：", "Approval needed: ") + card.toolName.ifBlank { L.t("工具调用", "Tool call") }, fontWeight = FontWeight.SemiBold)
            }
            if (card.reason.isNotBlank()) Text(card.reason, style = MaterialTheme.typography.bodySmall)
            if (card.fact.isNotBlank()) Text(card.fact, style = MaterialTheme.typography.bodySmall, color = if (card.factHighlight) DshColors.del else MaterialTheme.colorScheme.onSecondaryContainer)
            if (card.command.isNotBlank()) { Spacer(Modifier.height(4.dp)); CodeBlock(card.command, "sh", maxLines = 12) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = { rejecting = true }) { Text(L.t("拒绝", "Reject")) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onAnswer(true, null) }) { Text(L.t("允许一次", "Allow once")) }
            }
        }
    }
    if (rejecting) InputDialog(L.t("拒绝理由（可选）", "Reason (optional)"), label = L.t("告诉 AI 为什么拒绝", "Tell the AI why"), onDismiss = { rejecting = false }) { onAnswer(false, it) }
}

/** 提问卡 / 计划评审卡：每题恰好一条 { id, selected[], custom? }。 */
@Composable
fun QuestionCardView(card: QuestionCard, onSubmit: (List<JsonObject>) -> Unit) {
    val selected = remember(card.rpcId) { mutableStateMapOf<String, Set<String>>() }
    val custom = remember(card.rpcId) { mutableStateMapOf<String, String>() }
    var showPlan by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            card.questions.forEach { q ->
                val plan = q.intentKind == "plan-review"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (plan) Icons.Default.Assignment else Icons.Default.HelpOutline, null); Spacer(Modifier.width(6.dp))
                    Text(q.header.ifBlank { if (plan) L.t("计划评审", "Plan review") else L.t("AI 提问", "AI question") }, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp)); AiLabel()
                }
                Text(q.question, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                if (q.detail.isNotBlank()) {
                    if (plan) TextButton(onClick = { showPlan = q.detail }) { Text(L.t("查看计划全文", "View full plan")) }
                    else AiSelection { MarkdownText(q.detail.take(2000)) }
                }
                q.options.forEach { o ->
                    val cur = selected[q.id] ?: emptySet()
                    val on = o.label in cur
                    Row(Modifier.fillMaxWidth().clickable {
                        selected[q.id] = if (q.multiSelect) (if (on) cur - o.label else cur + o.label) else setOf(o.label)
                    }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (q.multiSelect) Checkbox(on, null) else RadioButton(on, null)
                        Column { Text(o.label); if (o.description.isNotBlank()) Text(o.description, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                OutlinedTextField(custom[q.id] ?: "", { custom[q.id] = it }, Modifier.fillMaxWidth(), placeholder = { Text(L.t("自定义回答（可选）", "Custom answer (optional)")) }, maxLines = 4)
                if (plan && q.intentApprove.isNotBlank()) {
                    Button(onClick = { onSubmit(listOf(jsonOf("id" to q.id, "selected" to listOf(q.intentApprove)))) }, Modifier.padding(top = 4.dp)) { Text(L.t("同意计划", "Approve plan")) }
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(onClick = {
                onSubmit(card.questions.map { q ->
                    jsonOf("id" to q.id, "selected" to (selected[q.id] ?: emptySet()).toList(), "custom" to custom[q.id]?.takeIf { it.isNotBlank() })
                })
            }, Modifier.align(Alignment.End)) { Text(L.t("提交回答", "Submit")) }
        }
    }
    showPlan?.let { p ->
        AlertDialog(onDismissRequest = { showPlan = null }, confirmButton = { TextButton(onClick = { showPlan = null }) { Text(L.t("关闭", "Close")) } },
            title = { Row { Text(L.t("计划全文", "Full plan")); Spacer(Modifier.width(6.dp)); AiLabel() } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { AiSelection { MarkdownText(p) } } })
    }
}

/** 模型选择：分组 → 模型 → 推理强度。 */
@Composable
fun ModelPickerDialog(info: JsonObject, onDismiss: () -> Unit, onPick: (provider: String, model: String, effort: String?) -> Unit) {
    val cur = info.o("current")
    var pickedModel by remember { mutableStateOf<Pair<JsonObject, JsonObject>?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (pickedModel == null) L.t("切换模型", "Switch model") else L.t("推理强度", "Reasoning effort")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val pm = pickedModel
                if (pm == null) {
                    if (info.boolOrNull("routable") == false) Text(L.t("宿主报告当前没有可路由的模型渠道", "Host reports no routable model channel"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    info.objs("groups").forEach { g ->
                        Text(g.str("name").ifBlank { g.str("id") }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                        g.objs("models").forEach { mm ->
                            val isCur = cur.str("provider") == g.str("id") && cur.str("model") == mm.str("id")
                            Row(Modifier.fillMaxWidth().clickable {
                                val efforts = mm.o("reasoning").objs("efforts")
                                if (efforts.isEmpty()) { onDismiss(); onPick(g.str("id"), mm.str("id"), null) } else pickedModel = g to mm
                            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(isCur, null)
                                Column { Text(mm.str("name").ifBlank { mm.str("id") }); if (mm.str("description").isNotBlank()) Text(mm.str("description"), style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                } else {
                    val (g, mm) = pm
                    val r = mm.o("reasoning")
                    r.objs("efforts").forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { onDismiss(); onPick(g.str("id"), mm.str("id"), e.str("id")) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(cur.str("reasoningEffort") == e.str("id") || (cur.str("reasoningEffort").isEmpty() && r.str("defaultEffort") == e.str("id")), null)
                            Text(e.str("name").ifBlank { e.str("id") })
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}
