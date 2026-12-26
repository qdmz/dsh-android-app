package com.qdmz.dsh.ui.screens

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
import com.qdmz.dsh.data.devtoolsCellText
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull

/**
 * 构建页（二期）：在宿主上触发构建、轮询状态与日志、看产物与结构检查、下载产物到手机。
 * 数据走宿主独立扩展 dsh-mobile-devtools（经 DevtoolsApi 转发）；宿主没装扩展时降级提示。
 * 产物下载走现有文件口径：DshApi.readFile 读宿主文件 + saveToDownloads 存到「下载/DSH」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildScreen(initialWorkspaceId: String? = null) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }
    val sel = rememberWorkspaceSelection(api, initialWorkspaceId)
    val ws = sel.id

    var target by remember { mutableStateOf("") }
    var jobId by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<JsonObject?>(null) }
    var loadingStatus by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notInstalled by remember { mutableStateOf(false) }
    var startedAtLocal by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var downloading by remember { mutableStateOf<String?>(null) }

    val statusText = status.str("status")
    val running = starting || (jobId != null && !devtoolsIsTerminal(statusText) && status != null) ||
        statusText.trim().lowercase() in setOf("running", "building", "queued", "pending")

    suspend fun fetchStatus(id: String, job: String?): JsonObject =
        dev.getWs("build/status", id, "jobId" to job?.ifBlank { null })

    // 进页 / 切工作区：拉一次最近构建状态（没有构建过时宿主可能回空或 404，404 不当错误刷屏）
    LaunchedEffect(ws) {
        val id = ws ?: return@LaunchedEffect
        jobId = null; status = null; error = null; notInstalled = false; loadingStatus = true
        try {
            val s = fetchStatus(id, null)
            // 扩展无构建记录回 status:idle：当没记录，不显示空日志/产物区
            if (s.str("status") == "idle") { status = null; jobId = null }
            else {
                status = s
                jobId = s.str("jobId").ifBlank { s.str("id") }.ifBlank { null }
            }
        } catch (e: Exception) {
            if (DevtoolsApi.isNotInstalled(e)) notInstalled = true
            // 旧版扩展 build/status 无 jobId 回 400「需要 jobId」：进页拉最近状态
            // 本就可能没有 job，这不是错误，静默当无构建记录（2026-12-26 真机反馈）
            else if ((e as? ApiError)?.httpStatus != 404 && !isNoJobError(e)) error = e.userText()
        }
        loadingStatus = false
    }

    // 轮询：有 job 且未终态时每 2 秒拉状态，日志随回包整段更新（流式回显）
    LaunchedEffect(jobId, ws, running) {
        val id = ws ?: return@LaunchedEffect
        val job = jobId ?: return@LaunchedEffect
        var polls = 0
        while (!devtoolsIsTerminal(status.str("status")) && polls < 900) {
            delay(2_000)
            polls++
            try {
                status = fetchStatus(id, job)
                error = null
            } catch (e: Exception) {
                if (DevtoolsApi.isNotInstalled(e)) { notInstalled = true; break }
                error = e.userText()
            }
        }
    }
    LaunchedEffect(running) {
        while (running) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    fun startBuild() {
        val id = ws ?: return
        if (running) return
        starting = true; error = null; notInstalled = false
        scope.launch {
            try {
                // 扩展只认白名单 kind（auto/android/harmony/maven/node），不收任意命令；
                // 输入框填的是这几个词才当 kind 传，其余留空走 auto 自动识别
                val kind = target.trim().lowercase().takeIf { it in setOf("auto", "android", "harmony", "maven", "node") }
                val r = dev.postWs("build/run", id, "kind" to kind)
                val job = r.str("jobId").ifBlank { r.str("id") }
                if (job.isBlank()) {
                    // 宿主没回 jobId：可能同步跑完直接回了状态，整包当状态显示
                    status = r
                    jobId = null
                } else {
                    jobId = job
                    startedAtLocal = System.currentTimeMillis()
                    status = jsonOf("status" to "running", "jobId" to job, "log" to r.str("log"))
                    toast(ctx, L.t("构建已开始", "Build started"))
                }
            } catch (e: Exception) {
                if (DevtoolsApi.isNotInstalled(e)) notInstalled = true else error = e.userText()
            }
            starting = false
        }
    }

    fun downloadArtifact(path: String) {
        if (downloading != null) return
        val abs = resolveArtifactPath(path, sel.currentPath)
        if (abs == null) {
            toast(ctx, L.t("产物路径是相对路径且拿不到工作区路径，无法定位文件：$path",
                "The artifact path is relative and the workspace path is unknown, so the file can't be located: $path"))
            return
        }
        val name = abs.substringAfterLast('/').ifBlank { "artifact" }
        downloading = path
        scope.launch {
            try {
                val f = api.readFile(abs, null, 256 * 1024 * 1024)
                withContext(Dispatchers.IO) {
                    saveToDownloads(ctx, name, f.bytes, f.mediaType.ifBlank { "application/octet-stream" })
                }
                toast(ctx, L.t(
                    "已保存到 下载/DSH/$name（${formatBytes(f.bytes.size.toLong())}${if (f.truncated) "，文件过大只下了一部分" else ""}）",
                    "Saved to Download/DSH/$name (${formatBytes(f.bytes.size.toLong())}${if (f.truncated) ", truncated — file too large" else ""})",
                ))
            } catch (e: Exception) {
                toast(ctx, L.t("下载失败：", "Download failed: ") + e.userText())
            }
            downloading = null
        }
    }

    ScreenScaffold(
        title = L.t("构建", "Build"),
        subtitle = sel.currentTitle,
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = {
                sel.reload()
                val id = ws
                if (id != null) scope.launch {
                    try {
                        val s = fetchStatus(id, jobId)
                        status = if (s.str("status") == "idle") null else s
                        error = null
                    } catch (e: Exception) {
                        if (DevtoolsApi.isNotInstalled(e)) notInstalled = true
                        else if (!isNoJobError(e)) error = e.userText()
                    }
                }
            }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (running || loadingStatus && status != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            WorkspacePicker(sel)
            if (ws.isNullOrBlank() && !sel.loading) {
                EmptyBox(L.t("选一个工作区构建它", "Pick a workspace to build it"), Icons.Default.Build)
            } else if (notInstalled) {
                DevtoolsMissingBox {
                    notInstalled = false
                    val id = ws
                    if (id != null) scope.launch {
                        try {
                            val s = fetchStatus(id, null)
                            status = if (s.str("status") == "idle") null else s
                        } catch (e: Exception) {
                            if (DevtoolsApi.isNotInstalled(e)) notInstalled = true
                            else if (!isNoJobError(e)) error = e.userText()
                        }
                    }
                }
            } else {
                val artifacts = status.devtoolsList("artifacts", "outputs", "files")
                val exit = status.int("exitCode", Int.MIN_VALUE)
                val log = status.str("log").ifBlank { status.str("output") }
                LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            OutlinedTextField(
                                value = target, onValueChange = { target = it },
                                label = { Text(L.t("构建类型（可留空，宿主自动识别）", "Build kind (optional, host auto-detects)")) },
                                placeholder = { Text("auto / android / harmony / maven / node", fontFamily = FontFamily.Monospace) },
                                singleLine = true, enabled = !running,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { startBuild() }, enabled = !running && !ws.isNullOrBlank()) {
                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                                    Text(if (running) L.t("构建中…", "Building…") else L.t("开始构建", "Start build"))
                                }
                                if (status != null && statusText.isNotBlank()) DevtoolsStatusTag(statusText)
                                if (exit != Int.MIN_VALUE) StatusChip(L.t("退出码 $exit", "Exit code $exit"), ok = exit == 0)
                                if (running && startedAtLocal > 0) Text(
                                    formatDurationMs(now - startedAtLocal),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!jobId.isNullOrBlank()) Text(
                                L.t("任务 $jobId", "Job $jobId"),
                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    error?.let { err -> item { InfoBanner(err, "error") } }
                    if (status == null && !loadingStatus && error == null) item {
                        EmptyBox(
                            L.t("这个工作区还没有构建记录：点「开始构建」，日志会实时回显到这里。",
                                "No build record for this workspace yet: tap Start build and the log will stream here."),
                            Icons.Default.Build,
                        )
                    }
                    if (status != null) {
                        item { SectionHeader(L.t("构建日志", "Build log")) }
                        item { DevtoolsLogBox(log, maxHeight = 420.dp) }

                        val checks = buildChecks(status)
                        if (checks.isNotEmpty()) {
                            item { SectionHeader(L.t("结构检查（${checks.size}）", "Structure checks (${checks.size})")) }
                            itemsIndexed(checks, key = { index, c -> "check-$index-${c.first}" }) { _, (name, ok, detail) ->
                                ListItem(
                                    leadingContent = {
                                        Icon(
                                            when (ok) { true -> Icons.Default.CheckCircle; false -> Icons.Default.Error; null -> Icons.Default.Info },
                                            null,
                                            tint = when (ok) {
                                                true -> MaterialTheme.colorScheme.primary
                                                false -> MaterialTheme.colorScheme.error
                                                null -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    },
                                    headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = if (detail.isNotBlank()) ({
                                        Text(detail, style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }) else null,
                                )
                                HorizontalDivider(Modifier.padding(start = 56.dp))
                            }
                        }

                        item { SectionHeader(L.t("产物（${artifacts.size}）", "Artifacts (${artifacts.size})")) }
                        if (artifacts.isEmpty()) item {
                            Text(
                                if (running) L.t("构建还没产出文件…", "No artifacts yet…")
                                else L.t("这次构建没有回产物清单；产物可能在工作区的输出目录里，可到「工作区与文件」里找。",
                                    "This build returned no artifact list; outputs may be in the workspace's output folder — look under Workspaces & files."),
                                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        itemsIndexed(artifacts, key = { index, a -> "art-$index-${a.str("path")}" }) { _, a ->
                            val path = a.str("path").ifBlank { a.str("name") }
                            val size = a.longOrNull("size") ?: a.str("size").toLongOrNull() ?: -1L
                            ListItem(
                                leadingContent = { Icon(fileIcon(path.substringAfterLast('/')), null) },
                                headlineContent = {
                                    Text(path.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Text(
                                        listOf(path, if (size >= 0) formatBytes(size) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = {
                                            copyText(ctx, L.t("产物路径", "Artifact path"), path)
                                            toast(ctx, L.t("已复制路径", "Path copied"))
                                        }) { Icon(Icons.Default.ContentCopy, L.t("复制路径", "Copy path")) }
                                        if (downloading == path) CircularProgressIndicator(Modifier.size(22.dp).padding(2.dp))
                                        else IconButton(onClick = { downloadArtifact(path) }, enabled = downloading == null) {
                                            Icon(Icons.Default.Download, L.t("下载到手机", "Download to phone"))
                                        }
                                    }
                                },
                            )
                            HorizontalDivider(Modifier.padding(start = 56.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 旧版扩展 build/status 无 jobId 时的 400：等价于「还没有构建记录」，不当错误显示。 */
private fun isNoJobError(e: Exception): Boolean {
    val a = e as? ApiError ?: return false
    return a.httpStatus == 400 && (a.code == "BAD_REQUEST" || a.hostMessage.contains("jobId"))
}

/** 产物路径定位：绝对路径原样用，相对路径拼工作区路径，拼不了回 null。 */
private fun resolveArtifactPath(path: String, workspacePath: String): String? {
    val p = path.trim()
    if (p.isEmpty()) return null
    if (p.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(p)) return p
    if (workspacePath.isBlank()) return null
    return workspacePath.trimEnd('/', '\\') + "/" + p.trimStart('/', '\\')
}

/** checks 宽松解析：对象数组 / 键值表 / 字符串数组都认，回（名称， 是否通过， 说明）。 */
private fun buildChecks(status: JsonObject?): List<Triple<String, Boolean?, String>> {
    if (status == null) return emptyList()
    val objs = status.objs("checks")
    if (objs.isNotEmpty()) return objs.map { c ->
        val ok = c.boolOrNull("ok") ?: c.boolOrNull("passed") ?: c.boolOrNull("pass")
            ?: when (c.str("status").lowercase()) {
                "ok", "pass", "passed", "success" -> true
                "fail", "failed", "error" -> false
                else -> null
            }
        Triple(
            c.str("name").ifBlank { c.str("title") }.ifBlank { c.str("check") }.ifBlank { L.t("检查项", "Check") },
            ok,
            c.str("message").ifBlank { c.str("detail") }.ifBlank { c.str("description") },
        )
    }
    val strs = status.strs("checks")
    if (strs.isNotEmpty()) return strs.map { Triple(it, null, "") }
    val map = status.o("checks")
    if (map != null) return map.entries.map { (k, v) ->
        val o = v.obj()
        if (o != null) Triple(
            k,
            o.boolOrNull("ok") ?: o.boolOrNull("passed"),
            o.str("message").ifBlank { o.str("detail") },
        ) else Triple(k, v.prim()?.booleanOrNull, if (v.prim()?.booleanOrNull == null) devtoolsCellText(v) else "")
    }
    return emptyList()
}
