package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.data.OfflineDraft
import com.qdmz.dsh.data.OfflineDraftQueue
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.formatTime
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.launch

/**
 * 离线草稿横幅（三期 UI 集成件）：显示排队条数，可展开逐条看 / 删，手动重试，
 * 网络恢复时自动发送。发送动作由调用方注入 [onSend]，本组件不碰 ChatScreen。
 *
 * 协调者接线示例（聊天页输入框上方）：
 * OfflineDraftsBanner(
 *     queue = OfflineDraftQueue.get(ctx),
 *     sessionId = sessionId,
 *     onSend = { draft -> controller.send(draft.text, emptyList(), draft.mode) },
 * )
 * 发送失败入队：发送返回 false 时 queue.enqueue(sessionId, text, mode)。
 */
@Composable
fun OfflineDraftsBanner(
    queue: OfflineDraftQueue,
    sessionId: String? = null,
    onSend: suspend (OfflineDraft) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by queue.drafts.collectAsState()
    val mine = remember(all, sessionId) {
        if (sessionId == null) all else all.filter { it.sessionId == sessionId }
    }
    var expanded by remember { mutableStateOf(false) }
    var retrying by remember { mutableStateOf(false) }

    // 网络恢复自动发送；组件离开时注销监听
    DisposableEffect(queue, sessionId) {
        val unregister = queue.observeConnectivity(scope, sessionId, onSend)
        onDispose { unregister() }
    }
    // 进页面时若有排队，先试发一轮（可能网络早已恢复，只是没人触发）
    LaunchedEffect(queue, sessionId) {
        if (queue.size(sessionId) > 0) queue.flush(sessionId, onSend)
    }

    if (mine.isEmpty()) return

    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    Surface(
        color = sem.warnContainer, shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudOff, null, Modifier.size(18.dp), tint = sem.warn)
                Spacer(Modifier.width(8.dp))
                Text(
                    L.t("${mine.size} 条消息排队待发送（网络恢复后自动发送）",
                        "${mine.size} message(s) queued (sent automatically when back online)"),
                    style = MaterialTheme.typography.bodySmall, color = sem.onWarnContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        if (retrying) return@TextButton
                        retrying = true
                        scope.launch {
                            val sent = queue.flush(sessionId, onSend)
                            retrying = false
                            toast(
                                ctx,
                                if (sent > 0) L.t("已发送 $sent 条排队消息", "Sent $sent queued message(s)")
                                else L.t("还是发不出去，继续排队", "Still can't send; staying queued"),
                            )
                        }
                    },
                    enabled = !retrying,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    if (retrying) CircularProgressIndicator(Modifier.size(14.dp))
                    else Icon(Icons.Default.Sync, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(L.t("重试", "Retry"))
                }
                IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        if (expanded) L.t("收起", "Collapse") else L.t("展开", "Expand"),
                        Modifier.size(18.dp),
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                mine.forEach { draft ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                draft.text, style = MaterialTheme.typography.bodySmall, color = sem.onWarnContainer,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(
                                    formatTime(draft.createdAt).ifBlank { null },
                                    if (draft.attempts > 0) L.t("已试 ${draft.attempts} 次", "${draft.attempts} attempt(s)") else null,
                                    draft.lastError.ifBlank { null },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = sem.onWarnContainer,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { queue.remove(draft.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Delete, L.t("删除这条草稿", "Delete this draft"), Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
