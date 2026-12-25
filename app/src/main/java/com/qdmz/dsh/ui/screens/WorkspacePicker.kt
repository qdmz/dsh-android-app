package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 二期页面共用件：工作区选择器（与快照页同款）、devtools 调用小工具、日志框、状态标签。
 * 项目 / 依赖 / 项目记忆 / 子代理任务 / 构建五页共用，协调者挂抽屉时不用关心这里。
 */

/** 工作区选择状态：清单、当前选中、加载与错误；选中为空时自动选第一个。 */
internal class WorkspaceSelection(initial: String?) {
    var id by mutableStateOf(initial)
    var items by mutableStateOf<List<JsonObject>>(emptyList())
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    private var api: DshApi? = null
    private var scope: CoroutineScope? = null

    val current: JsonObject? get() = items.firstOrNull { it.str("workspaceId") == id }
    val currentTitle: String? get() = current?.let { it.str("title").ifBlank { it.str("path").substringAfterLast('/') } }
    val currentPath: String get() = current?.str("path").orEmpty()

    fun bind(api: DshApi, scope: CoroutineScope) {
        if (this.api === api && this.scope === scope) return
        this.api = api; this.scope = scope
        reload()
    }

    fun reload() {
        val a = api ?: return
        val s = scope ?: return
        loading = true
        s.launch {
            try {
                items = a.workspaces().objs("items")
                error = null
                if (id.isNullOrBlank() || items.none { it.str("workspaceId") == id }) {
                    id = items.firstOrNull()?.str("workspaceId")
                }
            } catch (e: Exception) {
                error = e.userText()
            }
            loading = false
        }
    }
}

@Composable
internal fun rememberWorkspaceSelection(api: DshApi, initial: String? = null): WorkspaceSelection {
    val scope = rememberCoroutineScope()
    val sel = remember { WorkspaceSelection(initial) }
    LaunchedEffect(api, scope) { sel.bind(api, scope) }
    return sel
}

/** 工作区下拉（快照页同款）：按钮显当前工作区，展开列标题 + 路径。 */
@Composable
internal fun WorkspacePicker(sel: WorkspaceSelection, onChanged: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    Column {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            OutlinedButton(onClick = { menu = true }, Modifier.fillMaxWidth(), enabled = sel.items.isNotEmpty()) {
                Icon(Icons.Default.Folder, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(
                    sel.current?.let { it.str("title").ifBlank { it.str("path") } }
                        ?: if (sel.loading) L.t("加载工作区…", "Loading workspaces…") else L.t("选择工作区", "Choose a workspace"),
                    Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                sel.items.forEach { w ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(w.str("title").ifBlank { w.str("path").substringAfterLast('/') }, maxLines = 1)
                                Text(w.str("path"), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        leadingIcon = { if (w.str("workspaceId") == sel.id) Icon(Icons.Default.Check, null) },
                        onClick = { menu = false; sel.id = w.str("workspaceId"); onChanged() },
                    )
                }
            }
        }
        sel.error?.let {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { sel.reload() }) { Text(L.t("重试", "Retry")) }
            }
        }
        if (!sel.loading && sel.items.isEmpty() && sel.error == null) {
            Text(
                L.t("还没有工作区：先到「工作区与文件」添加一个项目目录", "No workspaces yet: add a project folder under Workspaces & files first"),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 拼 devtools 的 GET 路径：path?workspaceId=…&k=v（空值跳过，值做 URL 编码）。 */
internal fun devtoolsQuery(path: String, vararg pairs: Pair<String, String?>): String {
    val q = pairs.mapNotNull { (k, v) -> v?.trim()?.ifBlank { null }?.let { "$k=${java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")}" } }
    return if (q.isEmpty()) path else "$path?" + q.joinToString("&")
}

/** 带 workspaceId 的 GET（经 DevtoolsApi 公开转发 call）。 */
internal suspend fun DevtoolsApi.getWs(path: String, workspaceId: String?, vararg extra: Pair<String, String?>): JsonObject =
    call("GET", devtoolsQuery(path, "workspaceId" to workspaceId, *extra))

/** 带 workspaceId 的 POST：body 里自动带 workspaceId，其余字段由调用方给。 */
internal suspend fun DevtoolsApi.postWs(path: String, workspaceId: String?, vararg pairs: Pair<String, Any?>): JsonObject =
    call("POST", path, jsonOf("workspaceId" to workspaceId?.ifBlank { null }, *pairs))

/** 宽松取时间字段：数字毫秒、数字秒或 ISO 字符串都认，认不出回 0。 */
internal fun devtoolsTimeMs(o: JsonObject?, key: String): Long {
    val n = o.longOrNull(key)
    if (n != null && n > 0) return if (n < 100_000_000_000L) n * 1000 else n
    return isoToMs(o.str(key))
}

/** 耗时文案：45秒 / 3分12秒 / 1时5分。 */
internal fun formatDurationMs(ms: Long): String {
    if (ms < 0) return ""
    val s = ms / 1000
    return when {
        s < 60 -> L.t("${s}秒", "${s}s")
        s < 3600 -> L.t("${s / 60}分${s % 60}秒", "${s / 60}m ${s % 60}s")
        else -> L.t("${s / 3600}时${(s % 3600) / 60}分", "${s / 3600}h ${(s % 3600) / 60}m")
    }
}

/** 任务 / 构建状态标签：常见英文状态翻成双语文案并上色，认不出的原样显示。 */
@Composable
internal fun DevtoolsStatusTag(status: String) {
    val s = status.trim().lowercase()
    val (label, ok) = when (s) {
        "running", "in-progress", "in_progress", "building", "working" -> L.t("运行中", "Running") to null
        "queued", "pending", "waiting", "created" -> L.t("排队中", "Queued") to null
        "success", "succeeded", "done", "completed", "complete", "finished", "ok", "passed" -> L.t("已完成", "Done") to true
        "failed", "failure", "error", "errored" -> L.t("失败", "Failed") to false
        "cancelled", "canceled", "stopped", "aborted", "interrupted" -> L.t("已停止", "Stopped") to false
        "" -> L.t("未知", "Unknown") to null
        else -> status to null
    }
    StatusChip(label, ok)
}

/** 是否终态（轮询停止条件）。 */
internal fun devtoolsIsTerminal(status: String): Boolean =
    status.trim().lowercase() in setOf(
        "success", "succeeded", "done", "completed", "complete", "finished", "ok", "passed",
        "failed", "failure", "error", "errored", "cancelled", "canceled", "stopped", "aborted", "interrupted",
    )

/** 日志框：等宽、可选中、横竖滚动，新日志进来自动滚到底。 */
@Composable
internal fun DevtoolsLogBox(log: String, modifier: Modifier = Modifier, maxHeight: androidx.compose.ui.unit.Dp = 340.dp) {
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    LaunchedEffect(log) { vScroll.animateScrollTo(vScroll.maxValue) }
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    Surface(
        color = sem.codeBg, shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        SelectionContainer {
            Text(
                log.ifBlank { L.t("（暂无日志）", "(no log yet)") },
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.heightIn(min = 72.dp, max = maxHeight)
                    .verticalScroll(vScroll).horizontalScroll(hScroll)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

/** 页面级动作小工具：busy 守卫 + 成功提示 + 失败 toast（与数据库页 act 同口径）。 */
internal class DevtoolsActions(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set

    fun run(ctx: android.content.Context, okText: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block(); okText?.let { toast(ctx, it) } }
            catch (e: Exception) { toast(ctx, e.userText()) }
            busy = false
        }
    }
}

@Composable
internal fun rememberDevtoolsActions(): DevtoolsActions {
    val scope = rememberCoroutineScope()
    return remember(scope) { DevtoolsActions(scope) }
}

/** 宿主未装扩展时整页降级（复用数据库页的 DevtoolsMissingBox）。 */
@Composable
internal fun DevtoolsPageGate(
    notInstalled: Boolean,
    loading: Boolean,
    hasData: Boolean,
    error: String?,
    cause: Throwable?,
    onRetry: () -> Unit,
    content: @Composable () -> Unit,
) {
    when {
        notInstalled -> DevtoolsMissingBox(onRetry)
        !hasData && loading -> SkeletonList()
        !hasData && error != null -> ErrorBox(error, cause, onRetry)
        else -> content()
    }
}
