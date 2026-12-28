package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.data.*
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.formatTime
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.launch

/** 旧版草稿没有目标宿主信息，只能由用户恢复到输入框，不能直接发送。 */
@Composable
fun OfflineDraftsBanner(
    queue: OfflineDraftQueue,
    target: DraftTarget,
    onSend: suspend (OfflineDraft) -> SendResult,
    onRestore: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by queue.drafts.collectAsState()
    val mine = remember(all, target) { all.filter { it.target == target && target.valid } }
    val legacy = remember(all, target) { all.filter { it.isLegacyFor(target) } }
    var expanded by remember(target) { mutableStateOf(false) }
    var retrying by remember(target) { mutableStateOf(false) }
    val send by rememberUpdatedState(onSend)
    DisposableEffect(queue, target) {
        val unregister = queue.observeConnectivity(ctx, scope, target) { send(it) }
        onDispose { unregister() }
    }
    if (mine.isEmpty() && legacy.isEmpty()) return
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
                    when {
                        mine.isEmpty() -> L.t("旧草稿未关联电脑，不会自动发送", "Unassigned drafts won't be sent automatically")
                        mine.first().manualOnly -> L.t("${mine.size} 条待发送，请手动重试", "${mine.size} pending. Retry manually.")
                        else -> L.t("${mine.size} 条待发送，联网后重试", "${mine.size} queued. Retrying when online.")
                    },
                    style = MaterialTheme.typography.bodySmall, color = sem.onWarnContainer,
                    modifier = Modifier.weight(1f),
                )
                if (mine.isNotEmpty()) TextButton(
                    onClick = {
                        if (retrying) return@TextButton
                        retrying = true
                        scope.launch {
                            try {
                                val sent = queue.flush(target, manual = true, send = onSend)
                                if (sent > 0) toast(ctx, L.t("已发送 $sent 条排队消息", "Sent $sent queued message(s)"))
                                else if (queue.drafts.value.any { it.target == target }) {
                                    toast(ctx, L.t("发送失败，已保留草稿", "Couldn't send. Draft kept."))
                                }
                            } finally { retrying = false }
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
            if (expanded) Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                (mine + legacy).forEach { draft ->
                    val unassigned = draft.isLegacyFor(target)
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(draft.text, style = MaterialTheme.typography.bodySmall, color = sem.onWarnContainer,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    if (unassigned) L.t("旧草稿 · 请核对电脑", "Old draft · Check host") else null,
                                    formatTime(draft.createdAt).ifBlank { null },
                                    if (draft.attempts > 0) L.t("已试 ${draft.attempts} 次", "${draft.attempts} attempt(s)") else null,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = sem.onWarnContainer,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (unassigned) TextButton(onClick = { onRestore(draft.text) }) {
                            Text(L.t("复制到输入框", "Copy to input"))
                        }
                        IconButton(onClick = { queue.remove(draft.id) }, enabled = !retrying, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Delete, L.t("删除这条草稿", "Delete this draft"), Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
