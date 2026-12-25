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
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 依赖页（二期）：按生态分组的依赖清单 + 锁文件状态，验证 / 更新在宿主上跑并回显日志。
 * 数据走宿主独立扩展 dsh-mobile-devtools（经 DevtoolsApi 转发）；宿主没装扩展时降级提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DepsScreen(initialWorkspaceId: String? = null) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }
    val sel = rememberWorkspaceSelection(api, initialWorkspaceId)
    val ws = sel.id

    val loader = rememberLoader(ws) {
        val id = ws
        if (id.isNullOrBlank()) jsonOf() else dev.getWs("deps/list", id)
    }
    val notInstalled = DevtoolsApi.isNotInstalled(loader.state.cause)
    val ecosystems = remember(loader.state.data) { loader.state.data.devtoolsList("ecosystems", "items", "groups") }

    var filter by remember { mutableStateOf("") }
    var runningKey by remember { mutableStateOf<String?>(null) } // 生态 + 动作，防重复点
    var runResult by remember { mutableStateOf<JsonObject?>(null) }
    var runTitle by remember { mutableStateOf("") }
    var runError by remember { mutableStateOf<String?>(null) }
    var confirmUpdate by remember { mutableStateOf<String?>(null) } // 待确认更新的生态

    fun run(kind: String, action: String) {
        val id = ws ?: return
        if (runningKey != null) return
        runningKey = "$kind/$action"
        runTitle = (if (action == "verify") L.t("验证", "Verify") else L.t("更新", "Update")) + " · " + ecosystemLabel(kind)
        runError = null
        scope.launch {
            try {
                runResult = dev.postWs("deps/run", id, "action" to action, "kind" to kind, "ecosystem" to kind)
                loader.reload(true)
            } catch (e: Exception) {
                runResult = null
                runError = e.userText()
            }
            runningKey = null
        }
    }

    ScreenScaffold(
        title = L.t("依赖", "Dependencies"),
        subtitle = sel.currentTitle,
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { sel.reload(); loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (runningKey != null || loader.state.loading && loader.state.data != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            WorkspacePicker(sel)
            if (ws.isNullOrBlank() && !sel.loading) {
                EmptyBox(L.t("选一个工作区看它的依赖", "Pick a workspace to see its dependencies"), Icons.Default.Inventory2)
            } else {
                DevtoolsPageGate(
                    notInstalled = notInstalled,
                    loading = loader.state.loading,
                    hasData = loader.state.data != null,
                    error = loader.state.error,
                    cause = loader.state.cause,
                    onRetry = { loader.reload() },
                ) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        if (ecosystems.isEmpty()) item {
                            EmptyBox(
                                L.t("宿主在这个工作区里没识别到依赖清单（没有 package.json / build.gradle / requirements.txt 等清单文件，或扩展还没支持这种项目）。",
                                    "The host found no dependency manifest in this workspace (no package.json / build.gradle / requirements.txt etc., or this project type isn't supported yet)."),
                                Icons.Default.Inventory2, L.t("没有依赖清单", "No dependency manifest"),
                            )
                        } else {
                            item {
                                OutlinedTextField(
                                    value = filter, onValueChange = { filter = it },
                                    label = { Text(L.t("筛选依赖名", "Filter by name")) },
                                    leadingIcon = { Icon(Icons.Default.Search, null) },
                                    trailingIcon = if (filter.isNotEmpty()) ({
                                        IconButton(onClick = { filter = "" }) { Icon(Icons.Default.Close, L.t("清除", "Clear")) }
                                    }) else null,
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                            ecosystems.forEach { eco ->
                                val kind = eco.str("kind").ifBlank { eco.str("name") }.ifBlank { eco.str("ecosystem") }
                                val lockExists = eco.boolOrNull("lockExists") ?: eco.boolOrNull("lockfile")
                                    ?: eco.str("lock").ifBlank { eco.str("lockFile") }.isNotBlank()
                                val lockName = eco.str("lockFile").ifBlank { eco.str("lock") }
                                val deps = eco.objs("deps").ifEmpty { eco.objs("dependencies") }
                                val shown = deps.filter { filter.isBlank() || it.str("name").contains(filter.trim(), ignoreCase = true) }
                                item(key = "eco-$kind") {
                                    SectionHeader(
                                        "${ecosystemLabel(kind)}（${deps.size}）",
                                        trailing = {
                                            if (lockExists) Tag(L.t("有锁文件", "Lockfile present"))
                                            else Tag(L.t("无锁文件", "No lockfile"), MaterialTheme.colorScheme.errorContainer)
                                        },
                                    )
                                }
                                item(key = "eco-actions-$kind") {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (lockName.isNotBlank()) Text(
                                            lockName, fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        ) else Spacer(Modifier.weight(1f))
                                        OutlinedButton(onClick = { run(kind, "verify") }, enabled = runningKey == null) {
                                            Icon(Icons.Default.FactCheck, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                                            Text(L.t("验证", "Verify"))
                                        }
                                        Button(onClick = { confirmUpdate = kind }, enabled = runningKey == null) {
                                            Icon(Icons.Default.SystemUpdateAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                                            Text(L.t("更新", "Update"))
                                        }
                                    }
                                }
                                if (shown.isEmpty()) item(key = "eco-empty-$kind") {
                                    Text(
                                        if (deps.isEmpty()) L.t("这个生态下没有依赖条目", "No dependencies under this ecosystem")
                                        else L.t("没有匹配「$filter」的依赖", "No dependencies match \"$filter\""),
                                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                itemsIndexed(shown, key = { index, d -> "$kind-$index-${d.str("name")}" }) { _, d ->
                                    val version = d.str("version").ifBlank { d.str("range") }.ifBlank { d.str("required") }
                                    val scopeText = d.str("scope").ifBlank {
                                        when {
                                            d.bool("dev") -> "dev"
                                            d.bool("optional") -> "optional"
                                            else -> ""
                                        }
                                    }
                                    ListItem(
                                        leadingContent = { Icon(Icons.Default.Extension, null, Modifier.size(20.dp)) },
                                        headlineContent = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(d.str("name"), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                                if (scopeText.isNotBlank()) { Spacer(Modifier.width(6.dp)); Tag(scopeText) }
                                            }
                                        },
                                        supportingContent = if (version.isNotBlank()) ({
                                            Text(version, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }) else null,
                                    )
                                    HorizontalDivider(Modifier.padding(start = 56.dp))
                                }
                            }
                        }
                        runError?.let { err -> item(key = "run-error") { InfoBanner(err, "error") } }
                        runResult?.let { r ->
                            item(key = "run-result-head") {
                                val exit = r.int("exitCode", Int.MIN_VALUE)
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(runTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                    if (exit != Int.MIN_VALUE) StatusChip(
                                        L.t("退出码 $exit", "Exit code $exit"), ok = exit == 0,
                                    )
                                }
                            }
                            item(key = "run-result-log") {
                                DevtoolsLogBox(r.str("log").ifBlank { r.str("output") })
                            }
                        }
                        if (runningKey != null) item(key = "run-running") {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                Text(
                                    L.t("正在宿主上执行「$runTitle」，装包可能要一会儿…", "Running \"$runTitle\" on the host; installs can take a while…"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    confirmUpdate?.let { kind ->
        ConfirmDialog(
            L.t("更新 ${ecosystemLabel(kind)} 依赖？", "Update ${ecosystemLabel(kind)} dependencies?"),
            L.t("会在宿主上执行该生态的更新命令，可能改动锁文件与本地依赖目录，耗时也可能较长。建议先到「快照」页打一个快照再更新。",
                "This runs the ecosystem's update command on the host; it may change the lockfile and the local dependency folder, and can take a while. Consider taking a snapshot first."),
            L.t("更新", "Update"), danger = false, onDismiss = { confirmUpdate = null },
        ) { run(kind, "update") }
    }
}

/** 生态标识转显示名，认不出的原样显示。 */
private fun ecosystemLabel(kind: String): String = when (kind.trim().lowercase()) {
    "npm", "node", "nodejs", "pnpm", "yarn" -> "Node.js (npm)"
    "gradle" -> "Gradle"
    "maven" -> "Maven"
    "pip", "python", "pypi" -> "Python (pip)"
    "cargo", "rust" -> "Rust (Cargo)"
    "go", "gomod", "go-module" -> "Go modules"
    "composer", "php" -> "PHP (Composer)"
    "bundler", "gem", "ruby" -> "Ruby (Bundler)"
    "pub", "dart", "flutter" -> "Dart (pub)"
    "nuget", "dotnet" -> ".NET (NuGet)"
    "" -> L.t("未知生态", "Unknown ecosystem")
    else -> kind
}
