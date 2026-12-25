package com.qdmz.dsh.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/**
 * 子代理任务页（二期）：宿主侧子代理任务树（状态 / 耗时 / 产出链接）。
 * 与会话内的「子代理」（SubagentsScreen，看当前会话派出的子代理、能续话打断）不是一回事：
 * 这里看的是宿主扩展汇总的任务清单，只读。数据走 dsh-mobile-devtools 扩展；
 * 宿主没装扩展或任务源为空时明确提示，不装作有数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubagentTasksScreen(initialWorkspaceId: String? = null) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val dev = remember(api) { DevtoolsApi(api) }
    val sel = rememberWorkspaceSelection(api, initialWorkspaceId)
    val ws = sel.id

    val loader = rememberLoader(ws) {
        val id = ws
        if (id.isNullOrBlank()) jsonOf() else dev.getWs("subagents", id)
    }
    val notInstalled = DevtoolsApi.isNotInstalled(loader.state.cause)
    val data = loader.state.data
    val tasks = remember(data) { data.devtoolsList("tasks", "items") }
    val note = data.str("note")
    val flat = remember(tasks) { flattenTasks(tasks) }
    val anyRunning = flat.any { !devtoolsIsTerminal(it.task.str("status")) && it.task.str("status").isNotBlank() }
    var collapsed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    // 有任务在跑时每 10 秒静默刷新，并走秒表更新耗时
    LaunchedEffect(anyRunning, ws) {
        while (anyRunning) {
            delay(10_000)
            now = System.currentTimeMillis()
            loader.reload(true)
        }
    }
    LaunchedEffect(anyRunning) {
        while (anyRunning) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    ScreenScaffold(
        title = L.t("子代理任务", "Subagent tasks"),
        subtitle = sel.currentTitle?.let { "$it · " + L.t("宿主任务树", "Host task tree") }
            ?: L.t("宿主任务树（与会话子代理不同）", "Host task tree (not session subagents)"),
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { sel.reload(); loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (loader.state.loading && data != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            WorkspacePicker(sel)
            if (ws.isNullOrBlank() && !sel.loading) {
                EmptyBox(L.t("选一个工作区看它的子代理任务", "Pick a workspace to see its subagent tasks"), Icons.Default.AccountTree)
            } else {
                DevtoolsPageGate(
                    notInstalled = notInstalled,
                    loading = loader.state.loading,
                    hasData = data != null,
                    error = loader.state.error,
                    cause = loader.state.cause,
                    onRetry = { loader.reload() },
                ) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        item {
                            Text(
                                L.t("这里是宿主汇总的子代理任务（只读）；要续话或打断某个会话派出的子代理，去那个会话里的「子代理」页。",
                                    "This is the host's aggregated subagent task list (read-only). To continue or interrupt a subagent spawned by a session, use the Subagents page inside that session."),
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (note.isNotBlank()) item { InfoBanner(note, "info") }
                        if (flat.isEmpty()) item {
                            EmptyBox(
                                if (note.isNotBlank())
                                    L.t("宿主当前没有回任务数据（原因见上方说明）。派过子代理任务后回来刷新看看。",
                                        "The host returned no task data right now (see the note above). Refresh after subagent tasks have run.")
                                else L.t("宿主没有回任务数据：这个工作区可能还没跑过子代理任务，或扩展的任务源还没接上（空源）。这不是加载失败，刷新也不会变出任务来。",
                                    "The host returned no task data: this workspace may not have run subagent tasks yet, or the extension's task source isn't connected (empty source). This isn't a load failure — refreshing won't invent tasks."),
                                Icons.Default.AccountTree, L.t("暂无子代理任务", "No subagent tasks"),
                            )
                        } else {
                            item {
                                SectionHeader(
                                    L.t("任务（${flat.size}${if (anyRunning) "，运行中自动刷新" else ""}）",
                                        "Tasks (${flat.size}${if (anyRunning) ", auto-refreshing while running" else ""})"),
                                )
                            }
                            itemsIndexed(flat, key = { index, f -> f.task.str("id").ifBlank { "t-$index" } + "-$index" }) { _, f ->
                                val t = f.task
                                val id = t.str("id")
                                val hasChildren = t.objs("children").isNotEmpty()
                                val isCollapsed = id in collapsed
                                if (!isHiddenByCollapse(f, collapsed)) {
                                    TaskRow(
                                        task = t, depth = f.depth, now = now,
                                        hasChildren = hasChildren, collapsed = isCollapsed,
                                        onToggle = {
                                            collapsed = if (isCollapsed) collapsed - id else collapsed + id
                                        },
                                        onOpenOutput = { url ->
                                            try {
                                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            } catch (e: Exception) { toast(ctx, e.userText()) }
                                        },
                                    )
                                    HorizontalDivider(Modifier.padding(start = (56 + f.depth * 20).dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private class FlatTask(val task: JsonObject, val depth: Int, val ancestorIds: List<String>)

/** 任务树拍平（带深度与祖先链，折叠时隐藏后代）。 */
private fun flattenTasks(tasks: List<JsonObject>): List<FlatTask> {
    val out = mutableListOf<FlatTask>()
    fun walk(list: List<JsonObject>, depth: Int, ancestors: List<String>) {
        for (t in list) {
            out += FlatTask(t, depth, ancestors)
            val children = t.objs("children")
            if (children.isNotEmpty()) walk(children, depth + 1, ancestors + t.str("id"))
        }
    }
    walk(tasks, 0, emptyList())
    return out
}

private fun isHiddenByCollapse(f: FlatTask, collapsed: Set<String>): Boolean =
    f.ancestorIds.any { it.isNotBlank() && it in collapsed }

@Composable
private fun TaskRow(
    task: JsonObject,
    depth: Int,
    now: Long,
    hasChildren: Boolean,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onOpenOutput: (String) -> Unit,
) {
    val title = task.str("title").ifBlank { task.str("name") }.ifBlank { task.str("id").take(16) }
        .ifBlank { L.t("（无标题任务）", "(untitled task)") }
    val status = task.str("status")
    val started = devtoolsTimeMs(task, "startedAt").takeIf { it > 0 } ?: devtoolsTimeMs(task, "createdAt")
    val finished = devtoolsTimeMs(task, "finishedAt").takeIf { it > 0 } ?: devtoolsTimeMs(task, "endedAt")
    val duration = when {
        started <= 0 -> ""
        finished > started -> formatDurationMs(finished - started)
        !devtoolsIsTerminal(status) -> formatDurationMs(now - started)
        else -> ""
    }
    val outputUrl = task.str("outputUrl").ifBlank { task.str("url") }
    val outputPath = task.str("outputPath").ifBlank { task.str("output") }.ifBlank { task.str("resultPath") }
    ListItem(
        modifier = Modifier.padding(start = (depth * 20).dp),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasChildren) IconButton(onClick = onToggle, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (collapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                        if (collapsed) L.t("展开子任务", "Expand subtasks") else L.t("折叠子任务", "Collapse subtasks"),
                        Modifier.size(18.dp),
                    )
                } else Spacer(Modifier.width(28.dp))
                Icon(
                    when (status.trim().lowercase()) {
                        "running", "in-progress", "in_progress", "working" -> Icons.Default.Sync
                        "success", "succeeded", "done", "completed", "finished", "passed" -> Icons.Default.CheckCircle
                        "failed", "failure", "error", "errored" -> Icons.Default.Error
                        else -> Icons.Default.SmartToy
                    },
                    null, Modifier.size(20.dp),
                )
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                DevtoolsStatusTag(status)
            }
        },
        supportingContent = {
            Column {
                val meta = listOfNotNull(
                    started.takeIf { it > 0 }?.let { formatTime(it) },
                    duration.takeIf { it.isNotBlank() }?.let { L.t("耗时 $it", "took $it") },
                    task.str("id").takeIf { it.isNotBlank() }?.take(12),
                ).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (outputUrl.isNotBlank()) Text(
                    outputUrl,
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenOutput(outputUrl) }.padding(top = 2.dp),
                )
                if (outputPath.isNotBlank() && outputPath != outputUrl) Text(
                    outputPath,
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        trailingContent = if (outputUrl.isNotBlank()) ({
            IconButton(onClick = { onOpenOutput(outputUrl) }) {
                Icon(Icons.Default.OpenInNew, L.t("打开产出", "Open output"))
            }
        }) else null,
    )
}
