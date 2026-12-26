package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.serialization.json.JsonObject

/**
 * 项目记忆页（二期）：项目记忆条目的检索 / 新增 / 编辑 / 删除，另有技能只读列表页签。
 * 数据走宿主独立扩展 dsh-mobile-devtools（经 DevtoolsApi 转发）；宿主没装扩展时降级提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectMemoryScreen(initialWorkspaceId: String? = null) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val dev = remember(api) { DevtoolsApi(api) }
    val sel = rememberWorkspaceSelection(api, initialWorkspaceId)
    val ws = sel.id
    val actions = rememberDevtoolsActions()

    var tab by remember { mutableStateOf(0) } // 0 记忆，1 技能
    var query by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val memoryLoader = rememberLoader(ws, appliedQuery) {
        val id = ws
        if (id.isNullOrBlank()) jsonOf() else dev.getWs("memory/list", id, "q" to appliedQuery.ifBlank { null })
    }
    val skillsVisited = tab == 1
    val skillsLoader = rememberLoader(ws, skillsVisited) {
        val id = ws
        if (id.isNullOrBlank() || !skillsVisited) jsonOf() else dev.getWs("skills/list", id)
    }
    val notInstalled = DevtoolsApi.isNotInstalled(memoryLoader.state.cause) ||
        DevtoolsApi.isNotInstalled(skillsLoader.state.cause)
    val memories = remember(memoryLoader.state.data) { memoryLoader.state.data.devtoolsList("items", "memories", "entries") }
    val skills = remember(skillsLoader.state.data) { skillsLoader.state.data.devtoolsList("skills", "items") }

    ScreenScaffold(
        title = L.t("项目记忆", "Project memory"),
        subtitle = sel.currentTitle,
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { sel.reload(); memoryLoader.reload(); if (skillsVisited) skillsLoader.reload() }) {
                Icon(Icons.Default.Refresh, L.t("刷新", "Refresh"))
            }
        },
        fab = {
            if (tab == 0 && !ws.isNullOrBlank() && !notInstalled) ExtendedFloatingActionButton(
                onClick = { if (!actions.busy) adding = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(L.t("新增记忆", "New memory")) },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            WorkspacePicker(sel)
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text(L.t("记忆", "Memory")) },
                    icon = { Icon(Icons.Default.Psychology, null, Modifier.size(18.dp)) })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text(L.t("技能", "Skills")) },
                    icon = { Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)) })
            }
            if (ws.isNullOrBlank() && !sel.loading) {
                EmptyBox(L.t("选一个工作区看它的项目记忆", "Pick a workspace to see its project memory"), Icons.Default.Psychology)
            } else if (tab == 0) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        label = { Text(L.t("检索记忆", "Search memory")) },
                        placeholder = { Text(L.t("标题 / 正文 / 标签", "Title / body / tags")) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { query = ""; appliedQuery = "" }) { Icon(Icons.Default.Close, L.t("清除", "Clear")) }
                        }) else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { appliedQuery = query.trim() }),
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = { appliedQuery = query.trim() }) { Text(L.t("检索", "Search")) }
                }
                DevtoolsPageGate(
                    notInstalled = notInstalled,
                    loading = memoryLoader.state.loading,
                    hasData = memoryLoader.state.data != null,
                    error = memoryLoader.state.error,
                    cause = memoryLoader.state.cause,
                    onRetry = { memoryLoader.reload() },
                ) {
                    // 宿主若忽略 q，本地再过滤一遍，保证检索结果对得上
                    val shown = memories.filter { m ->
                        appliedQuery.isBlank() ||
                            m.str("title").contains(appliedQuery, ignoreCase = true) ||
                            m.str("body").contains(appliedQuery, ignoreCase = true) ||
                            memoryTags(m).any { it.contains(appliedQuery, ignoreCase = true) }
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        item { SectionHeader(L.t("记忆（${shown.size}）", "Memory (${shown.size})")) }
                        if (shown.isEmpty()) item {
                            EmptyBox(
                                if (appliedQuery.isBlank())
                                    L.t("这个工作区还没有项目记忆：点右下角「新增记忆」，把约定、坑和结论记下来，下次会话还能接着用。",
                                        "No project memory for this workspace yet: tap New memory to record conventions, pitfalls and conclusions for future sessions.")
                                else L.t("没有匹配「$appliedQuery」的记忆，换个词试试", "No memory matches \"$appliedQuery\"; try another word"),
                                Icons.Default.Psychology,
                            )
                        }
                        itemsIndexed(shown, key = { index, m -> "m-$index-${m.str("id")}" }) { _, m ->
                            val id = m.str("id")
                            val expanded = expandedId == id && id.isNotBlank()
                            ListItem(
                                modifier = Modifier.clickable { expandedId = if (expanded) null else id },
                                leadingContent = { Icon(Icons.Default.Notes, null) },
                                headlineContent = {
                                    Text(
                                        m.str("title").ifBlank { L.t("（无标题）", "(untitled)") },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    Column {
                                        if (m.str("body").isNotBlank()) Text(
                                            m.str("body"),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val tags = memoryTags(m)
                                        val updated = devtoolsTimeMs(m, "updatedAt")
                                        if (tags.isNotEmpty() || updated > 0) Row(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(top = 4.dp),
                                        ) {
                                            tags.forEach { Tag(it) }
                                            if (updated > 0) Text(
                                                formatTime(updated),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = { editing = m }, enabled = !actions.busy) {
                                            Icon(Icons.Default.Edit, L.t("编辑", "Edit"))
                                        }
                                        IconButton(onClick = { deleteFor = m }, enabled = !actions.busy) {
                                            Icon(Icons.Default.Delete, L.t("删除", "Delete"))
                                        }
                                    }
                                },
                            )
                            HorizontalDivider(Modifier.padding(start = 56.dp))
                        }
                    }
                }
            } else {
                DevtoolsPageGate(
                    notInstalled = notInstalled,
                    loading = skillsLoader.state.loading,
                    hasData = skillsLoader.state.data != null,
                    error = skillsLoader.state.error,
                    cause = skillsLoader.state.cause,
                    onRetry = { skillsLoader.reload() },
                ) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        item { SectionHeader(L.t("技能（${skills.size}，只读）", "Skills (${skills.size}, read-only)")) }
                        if (skills.isEmpty()) item {
                            EmptyBox(
                                L.t("宿主没有回技能条目：这个工作区可能还没装技能，或扩展还没接上技能清单。",
                                    "The host returned no skills: this workspace may have none installed, or the extension isn't wired to the skill list yet."),
                                Icons.Default.AutoAwesome,
                            )
                        }
                        // key 必须唯一：同名技能可同时出现在宿主 skills 与工作区 .dsh/skills
                        // 两处（扩展两根都扫），只用 name 做 key 会重复 key 直接闪退
                        // （2026-12-26 真机反馈：点「技能」tab 退出 App）
                        itemsIndexed(skills, key = { index, s -> "s-$index-${s.str("source")}-${s.str("path")}-${s.str("name")}" }) { _, s ->
                            ListItem(
                                leadingContent = { Icon(Icons.Default.AutoAwesome, null) },
                                headlineContent = { Text(s.str("name"), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Column {
                                        if (s.str("description").isNotBlank()) Text(
                                            s.str("description"), style = MaterialTheme.typography.bodySmall, maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (s.str("path").isNotBlank()) Text(
                                            listOf(s.str("source"), s.str("path")).filter { it.isNotBlank() }.joinToString(" · "),
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                            )
                            HorizontalDivider(Modifier.padding(start = 56.dp))
                        }
                        item {
                            Text(
                                L.t("技能在这里只看不改；增删改请到宿主的技能管理里做。",
                                    "Skills are view-only here; add or edit them in the host's skill management."),
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (adding) MemoryEditDialog(null, onDismiss = { adding = false }) { title, body, tags ->
        val id = ws ?: return@MemoryEditDialog
        actions.run(ctx, L.t("记忆已保存", "Memory saved")) {
            dev.postWs("memory/save", id, "title" to title, "body" to body, "tags" to tags)
            memoryLoader.reload(true)
        }
    }
    editing?.let { m ->
        MemoryEditDialog(m, onDismiss = { editing = null }) { title, body, tags ->
            val id = ws ?: return@MemoryEditDialog
            actions.run(ctx, L.t("记忆已保存", "Memory saved")) {
                dev.postWs("memory/save", id, "id" to m.str("id").ifBlank { null }, "title" to title, "body" to body, "tags" to tags)
                memoryLoader.reload(true)
            }
        }
    }
    deleteFor?.let { m ->
        ConfirmDialog(
            L.t("删除这条记忆？", "Delete this memory?"),
            L.t("「${m.str("title")}」会从项目记忆里删掉，之后的会话就读不到它了。此操作不能撤销。",
                "\"${m.str("title")}\" will be removed from project memory and future sessions won't see it. This can't be undone."),
            L.t("删除", "Delete"), danger = true, onDismiss = { deleteFor = null },
        ) {
            val id = ws ?: return@ConfirmDialog
            actions.run(ctx, L.t("记忆已删除", "Memory deleted")) {
                dev.postWs("memory/delete", id, "id" to m.str("id"))
                memoryLoader.reload(true)
            }
        }
    }
}

@Composable
private fun MemoryEditDialog(
    existing: JsonObject?,
    onDismiss: () -> Unit,
    onSave: (title: String, body: String, tags: List<String>) -> Unit,
) {
    var title by remember(existing) { mutableStateOf(existing?.str("title").orEmpty()) }
    var body by remember(existing) { mutableStateOf(existing?.str("body").orEmpty()) }
    var tags by remember(existing) { mutableStateOf(existing?.let { memoryTags(it).joinToString(", ") }.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) L.t("新增记忆", "New memory") else L.t("编辑记忆", "Edit memory")) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    title, { title = it; error = null },
                    label = { Text(L.t("标题", "Title")) },
                    placeholder = { Text(L.t("如：发布流程 / 已知坑", "e.g. Release steps / Known pitfalls")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    body, { body = it; error = null },
                    label = { Text(L.t("正文", "Body")) },
                    placeholder = { Text(L.t("把约定、结论、踩过的坑写清楚，下次会话直接能用", "Write conventions, conclusions and pitfalls clearly enough for the next session")) },
                    minLines = 5, maxLines = 14, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    tags, { tags = it },
                    label = { Text(L.t("标签（逗号分隔，可留空）", "Tags (comma-separated, optional)")) },
                    placeholder = { Text(L.t("如：部署, 数据库", "e.g. deploy, database")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    title.isBlank() -> L.t("先填标题", "Enter a title first")
                    body.isBlank() -> L.t("先填正文", "Enter the body first")
                    else -> null
                }
                if (error == null) {
                    onDismiss()
                    onSave(
                        title.trim(), body.trim(),
                        tags.split(',', '，', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    )
                }
            }) { Text(L.t("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

/** tags 宽松解析：字符串数组或逗号分隔字符串都认。 */
private fun memoryTags(m: JsonObject): List<String> {
    val arr = m.strs("tags")
    if (arr.isNotEmpty()) return arr
    return m.str("tags").split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
}
