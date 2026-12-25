package com.qdmz.dsh.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.serialization.json.JsonObject

/**
 * 项目页（二期）：项目类型 / 包名 / 版本 / 应用名展示与修改（保存前宿主自动打快照），
 * 加编辑器主题选择。数据走宿主独立扩展 dsh-mobile-devtools（经 DevtoolsApi 转发）；
 * 宿主没装扩展时降级提示。主题先只做选择与本机持久化，文件预览 CodeBlock 的配色接入
 * 由协调者定（见 EditorThemes，色板字段已备好）。
 */

/** 一套编辑器主题色板：文件预览配色口径（背景 / 前景 / 关键字 / 字符串 / 注释 / 数字 / 行号）。 */
data class EditorTheme(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val dark: Boolean,
    val background: Color,
    val foreground: Color,
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val lineNumber: Color,
) {
    val displayName: String get() = L.t(nameZh, nameEn)
}

/** 编辑器主题清单与本机偏好（dsh_prefs 的 editorTheme 键，与 Store 其它偏好同文件）。 */
object EditorThemes {
    val all: List<EditorTheme> = listOf(
        EditorTheme(
            "midnight", "午夜蓝", "Midnight", dark = true,
            background = Color(0xFF161A23), foreground = Color(0xFFD6DEEB),
            keyword = Color(0xFFC792EA), string = Color(0xFFC3E88D),
            comment = Color(0xFF7F8C98), number = Color(0xFFF78C6C), lineNumber = Color(0xFF4B5563),
        ),
        EditorTheme(
            "dracula", "德古拉", "Dracula", dark = true,
            background = Color(0xFF282A36), foreground = Color(0xFFF8F8F2),
            keyword = Color(0xFFFF79C6), string = Color(0xFFF1FA8C),
            comment = Color(0xFF6272A4), number = Color(0xFFBD93F9), lineNumber = Color(0xFF6272A4),
        ),
        EditorTheme(
            "solarized-light", "日光浅色", "Solarized Light", dark = false,
            background = Color(0xFFFDF6E3), foreground = Color(0xFF657B83),
            keyword = Color(0xFF859900), string = Color(0xFF2AA198),
            comment = Color(0xFF93A1A1), number = Color(0xFFD33682), lineNumber = Color(0xFFB9C4C2),
        ),
        EditorTheme(
            "paper", "纸面白", "Paper", dark = false,
            background = Color(0xFFFFFFFF), foreground = Color(0xFF24292E),
            keyword = Color(0xFFD73A49), string = Color(0xFF032F62),
            comment = Color(0xFF6A737D), number = Color(0xFF005CC5), lineNumber = Color(0xFFC6CBD1),
        ),
    )

    fun byId(id: String?): EditorTheme = all.firstOrNull { it.id == id } ?: all.first()

    fun load(ctx: Context): EditorTheme =
        byId(ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).getString("editorTheme", null))

    fun save(ctx: Context, theme: EditorTheme) {
        ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).edit().putString("editorTheme", theme.id).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(initialWorkspaceId: String? = null) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val dev = remember(api) { DevtoolsApi(api) }
    val sel = rememberWorkspaceSelection(api, initialWorkspaceId)
    val ws = sel.id
    val actions = rememberDevtoolsActions()

    val loader = rememberLoader(ws) {
        val id = ws
        if (id.isNullOrBlank()) jsonOf() else dev.getWs("project/info", id)
    }
    val notInstalled = DevtoolsApi.isNotInstalled(loader.state.cause)
    val raw = loader.state.data
    val info = raw?.o("project") ?: raw
    val types = remember(info) { projectTypes(info) }
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) } // 字段键 to 当前值
    var theme by remember { mutableStateOf(EditorThemes.load(ctx)) }

    ScreenScaffold(
        title = L.t("项目", "Project"),
        subtitle = sel.currentTitle,
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { sel.reload(); loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (actions.busy || loader.state.loading && raw != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            WorkspacePicker(sel)
            if (ws.isNullOrBlank() && !sel.loading) {
                EmptyBox(
                    L.t("选一个工作区看它的项目信息", "Pick a workspace to see its project info"),
                    Icons.Default.Folder,
                )
            } else {
                DevtoolsPageGate(
                    notInstalled = notInstalled,
                    loading = loader.state.loading,
                    hasData = raw != null,
                    error = loader.state.error,
                    cause = loader.state.cause,
                    onRetry = { loader.reload() },
                ) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        item { SectionHeader(L.t("项目信息", "Project info")) }
                        item {
                            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Column(Modifier.padding(vertical = 4.dp)) {
                                    ListItem(
                                        colors = cardListItemColors(),
                                        leadingContent = { Icon(Icons.Default.Category, null) },
                                        headlineContent = { Text(L.t("项目类型", "Project type")) },
                                        supportingContent = {
                                            if (types.isEmpty()) Text(L.t("宿主未识别出类型", "The host didn't recognize a type"))
                                            else Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                types.forEach { Tag(it) }
                                            }
                                        },
                                    )
                                    RowDivider()
                                    ProjectFieldRow(
                                        icon = Icons.Default.Badge, label = L.t("应用名", "App name"),
                                        value = info.str("appName"), hint = L.t("显示给用户看的名字", "The name shown to users"),
                                        enabled = !actions.busy,
                                    ) { editing = "appName" to info.str("appName") }
                                    RowDivider()
                                    ProjectFieldRow(
                                        icon = Icons.Default.DriveFileRenameOutline, label = L.t("项目名", "Project name"),
                                        value = info.str("name"), hint = L.t("清单文件里的 name", "The name in the manifest"),
                                        enabled = !actions.busy,
                                    ) { editing = "name" to info.str("name") }
                                    RowDivider()
                                    ProjectFieldRow(
                                        icon = Icons.Default.Inventory2, label = L.t("包名", "Package name"),
                                        value = info.str("packageName"), mono = true,
                                        hint = L.t("如 com.example.app，改动影响安装与商店上架", "e.g. com.example.app; changing it affects installs and store listing"),
                                        enabled = !actions.busy,
                                    ) { editing = "packageName" to info.str("packageName") }
                                    RowDivider()
                                    ProjectFieldRow(
                                        icon = Icons.Default.NewReleases, label = L.t("版本", "Version"),
                                        value = info.str("version"), mono = true,
                                        hint = L.t("清单文件里的 version", "The version in the manifest"),
                                        enabled = !actions.busy,
                                    ) { editing = "version" to info.str("version") }
                                }
                            }
                        }
                        item {
                            Text(
                                L.t("点任意一行修改；保存前宿主会自动打一个快照，改错了可以到「快照」页回滚。",
                                    "Tap a row to edit; the host takes an automatic snapshot before saving, so a bad edit can be rolled back from Snapshots."),
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (sel.currentPath.isNotBlank()) item { KeyValue(L.t("工作区路径", "Workspace path"), sel.currentPath, mono = true) }

                        item { SectionHeader(L.t("编辑器主题", "Editor theme")) }
                        item {
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                EditorThemes.all.forEach { t ->
                                    EditorThemeRow(t, selected = t.id == theme.id) {
                                        theme = t
                                        EditorThemes.save(ctx, t)
                                        toast(ctx, L.t("编辑器主题已设为「${t.displayName}」", "Editor theme set to ${t.displayName}"))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                                Text(
                                    L.t("主题保存在本机；文件预览的代码配色接入后按这里的选择显示。",
                                        "The theme is saved on this phone; code preview colors will follow this choice once wired up."),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { (field, current) ->
        ProjectEditDialog(field, current, onDismiss = { editing = null }) { value ->
            val id = ws ?: return@ProjectEditDialog
            actions.run(ctx, L.t("已保存（改前快照已自动打好）", "Saved (a pre-edit snapshot was taken automatically)")) {
                // 宽松形状：field/value、fields 表、顶层同名字段都带上，宿主认哪个用哪个
                dev.postWs(
                    "project/update", id,
                    "field" to field, "value" to value,
                    "fields" to mapOf(field to value),
                    field to value,
                )
                loader.reload(true)
            }
        }
    }
}

@Composable
private fun ProjectFieldRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    hint: String,
    mono: Boolean = false,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        colors = cardListItemColors(),
        leadingContent = { Icon(icon, null) },
        headlineContent = {
            Text(
                value.ifBlank { L.t("（未设置）", "(not set)") },
                fontFamily = if (mono) FontFamily.Monospace else null,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = { Text("$label · $hint", style = MaterialTheme.typography.labelSmall, maxLines = 2) },
        trailingContent = { Icon(Icons.Default.Edit, L.t("修改", "Edit"), Modifier.size(18.dp)) },
    )
}

@Composable
private fun ProjectEditDialog(field: String, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val label = when (field) {
        "appName" -> L.t("应用名", "App name")
        "name" -> L.t("项目名", "Project name")
        "packageName" -> L.t("包名", "Package name")
        "version" -> L.t("版本", "Version")
        else -> field
    }
    var text by remember(field, current) { mutableStateOf(current) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("修改$label", "Edit $label")) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = null },
                    label = { Text(label) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = if (field == "packageName" || field == "version") FontFamily.Monospace else FontFamily.Default,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (field == "packageName") Text(
                    L.t("包名改动会影响安装覆盖与应用商店上架，确认无误再保存。",
                        "Changing the package name affects install-over upgrades and store listing; double-check before saving."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    L.t("保存前宿主会自动打一个快照，改错了可以回滚。",
                        "The host takes an automatic snapshot before saving, so this can be rolled back."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = text.trim()
                error = when {
                    v.isEmpty() -> L.t("不能为空", "Can't be empty")
                    field == "packageName" && !Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(v) ->
                        L.t("包名形如 com.example.app（小写字母、数字、点分隔）", "Package names look like com.example.app (dot-separated segments)")
                    else -> null
                }
                if (error == null) { onDismiss(); onSave(v) }
            }) { Text(L.t("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

/** 主题行：色板圆点 + 代码小样预览（按主题色板上色），点选持久化。 */
@Composable
private fun EditorThemeRow(theme: EditorTheme, selected: Boolean, onPick: () -> Unit) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onPick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected, onClick = onPick)
                Text(theme.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Tag(if (theme.dark) L.t("深色", "Dark") else L.t("浅色", "Light"))
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(theme.keyword, theme.string, theme.comment, theme.number).forEach { c ->
                        Box(Modifier.size(14.dp).clip(CircleShape).background(c).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val sample = remember(theme) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic)) { append("// ${theme.nameEn}\n") }
                    withStyle(SpanStyle(color = theme.keyword)) { append("fun ") }
                    withStyle(SpanStyle(color = theme.foreground)) { append("main() { val s = ") }
                    withStyle(SpanStyle(color = theme.string)) { append("\"dsh\"") }
                    withStyle(SpanStyle(color = theme.foreground)) { append("; val n = ") }
                    withStyle(SpanStyle(color = theme.number)) { append("42") }
                    withStyle(SpanStyle(color = theme.foreground)) { append(" }") }
                }
            }
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(theme.background)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row {
                    Text("1\n2", fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, color = theme.lineNumber)
                    Spacer(Modifier.width(12.dp))
                    Text(sample, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, color = theme.foreground)
                }
            }
        }
    }
}

/** types 宽松解析：字符串数组、对象数组（name/kind/type）或单个 type 字符串都认。 */
private fun projectTypes(info: JsonObject?): List<String> {
    if (info == null) return emptyList()
    val strs = info.strs("types")
    if (strs.isNotEmpty()) return strs
    val objs = info.objs("types").map { it.str("name").ifBlank { it.str("kind") }.ifBlank { it.str("type") } }.filter { it.isNotBlank() }
    if (objs.isNotEmpty()) return objs
    return listOf(info.str("type"), info.str("kind")).filter { it.isNotBlank() }.distinct()
}
