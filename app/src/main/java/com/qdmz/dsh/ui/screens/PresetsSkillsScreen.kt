package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Composable
fun PresetsSkillsScreen() {
    var tab by remember { mutableIntStateOf(0) }
    ScreenScaffold(L.t("Agent 预设与技能", "Agent presets & skills"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad)) {
            DshTabs(listOf(L.t("Agent 预设", "Agent presets"), L.t("技能", "Skills")), tab) { tab = it }
            if (tab == 0) PresetsTab() else SkillsTab()
        }
    }
}

@Composable
private fun PresetsTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.agentPresets() }
    var view by remember { mutableStateOf<JsonObject?>(null) }
    var copyFrom by remember { mutableStateOf<JsonObject?>(null) }
    var removeFor by remember { mutableStateOf<JsonObject?>(null) }
    LoadView(loader) { d ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (d.boolOrNull("authorable") == false) item { Text(L.t("宿主未开放预设编写（只能复制 / 设默认 / 删除自建预设）", "The host doesn't allow authoring presets (you can only copy / set default / delete custom presets)"), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
            items(d.objs("presets"), key = { it.str("id") }) { p ->
                val system = p.str("trust") == "system"
                ListItem(
                    modifier = Modifier.clickable { scope.act(ctx) { view = api.agentPresetRead(p.str("id")) } },
                    headlineContent = { Text(p.str("name").ifBlank { p.str("id") }) },
                    supportingContent = { Text(listOfNotNull(p.str("id"), p.str("trust").ifBlank { null }, p.str("description").ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.labelSmall, maxLines = 2) },
                    leadingContent = { Icon(if (p.bool("isDefault")) Icons.Default.Star else Icons.Default.Psychology, null) },
                    trailingContent = {
                        var m by remember { mutableStateOf(false) }
                        IconButton(onClick = { m = true }) { Icon(Icons.Default.MoreVert, null) }
                        DropdownMenu(m, { m = false }) {
                            if (!p.bool("isDefault")) DropdownMenuItem(text = { Text(L.t("设为默认", "Set as default")) }, onClick = { m = false; scope.act(ctx, L.t("已设为默认", "Set as default"), { loader.reload(true) }) { api.agentPresetDefault(p.str("id")) } })
                            DropdownMenuItem(text = { Text(L.t("复制为新预设", "Copy as new preset")) }, onClick = { m = false; copyFrom = p })
                            if (!system) DropdownMenuItem(text = { Text(L.t("删除", "Delete")) }, onClick = { m = false; removeFor = p })
                        }
                    },
                )
            }
        }
    }
    view?.let { v -> AlertDialog(onDismissRequest = { view = null }, confirmButton = { TextButton(onClick = { view = null }) { Text(L.t("关闭", "Close")) } },
        title = { Text(v.str("name").ifBlank { v.str("agentPreset") }) },
        text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            Text(L.t("信任级别：", "Trust level: ") + v.str("trust"), style = MaterialTheme.typography.labelSmall)
            if (v.str("content").isNotBlank()) CodeBlock(v.str("content"), "md") else ReadableData(v)
        } }) }
    copyFrom?.let { p -> InputDialog(L.t("复制「${p.str("id")}」为", "Copy \"${p.str("id")}\" as"), label = L.t("新预设 ID（小写字母、数字、连字符）", "New preset ID (lowercase letters, digits, hyphens)"), onDismiss = { copyFrom = null }) { id ->
        if (id.isNotBlank()) scope.act(ctx, L.t("已复制", "Copied"), { loader.reload(true) }) { api.agentPresetCopy(p.str("id"), id.trim(), null) }
    } }
    removeFor?.let { p -> ConfirmDialog(L.t("删除预设", "Delete preset"), L.t("删除预设 ${p.str("id")}？", "Delete preset ${p.str("id")}?"), L.t("删除", "Delete"), true, { removeFor = null }) {
        scope.act(ctx, L.t("已删除", "Deleted"), { loader.reload(true) }) { api.agentPresetRemove(p.str("id")) }
    } }
}

@Composable
fun SkillsScreen() {
    ScreenScaffold(L.t("技能", "Skills"), subtitle = L.t("SKILL.md · 用户级 / 工作区级", "SKILL.md · user-level / workspace-level"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad)) { SkillsTab() }
    }
}

@Composable
private fun SkillsTab() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.skillList(null) }
    var editor by remember { mutableStateOf<JsonObject?>(null) } // {name, scope, content, revision} 或 {new:true}
    var trash by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<JsonObject?>(null) }
    LoadView(loader) { d ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { installing = true }) { Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("安装", "Install")) }
                    OutlinedButton(onClick = { editor = jsonOf("new" to true, "scope" to "user", "content" to "---\nname: my-skill\ndescription: \n---\n\n") }) { Text(L.t("新建", "New")) }
                    OutlinedButton(onClick = { trash = true }) { Text(L.t("已停用 / 回收站", "Disabled / trash")) }
                }
            }
            if (d.objs("skills").isEmpty()) item { EmptyBox(L.t("没有可编辑的技能（用户级技能目录", "No editable skills (user skills folder ") + (if (d.o("roots").bool("user")) L.t("存在", "exists") else L.t("不存在", "doesn't exist")) + L.t("）", ")")) }
            items(d.objs("skills"), key = { it.str("scope") + it.str("name") }) { s ->
                ListItem(
                    modifier = Modifier.clickable { scope.act(ctx) { preview = api.skillContent(null, s.str("name"), s.str("scope")) } },
                    headlineContent = { Text(s.str("name")) },
                    supportingContent = { Text(listOfNotNull(if (s.str("scope") == "user") L.t("用户级", "User") else L.t("工作区级", "Workspace"), s.str("description").ifBlank { null }).joinToString(" · "), maxLines = 2, style = MaterialTheme.typography.labelSmall) },
                    leadingContent = { IconBadge(Icons.Default.AutoStories, MaterialTheme.colorScheme.secondary, 36) },
                    trailingContent = { StatusChip(L.t("已启用", "Enabled"), ok = true) },
                )
            }
        }
    }
    editor?.let { e -> SkillEditorDialog(e, onDismiss = { editor = null }) { loader.reload(true) } }
    if (installing) SkillInstallDialog(onDismiss = { installing = false }) { loader.reload(true) }
    preview?.let { pv ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(pv.str("name")) },
            text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text((if (pv.str("scope") == "user") L.t("用户级", "User") else L.t("工作区级", "Workspace")) + " · " + formatBytes(pv.long("bytes")), style = MaterialTheme.typography.labelSmall)
                MarkdownText(pv.str("content").replace(Regex("^---[\\s\\S]*?\\n---\\n"), ""))
            } },
            confirmButton = { TextButton(onClick = { editor = pv; preview = null }) { Text(L.t("编辑", "Edit")) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { val n = pv.str("name"); val sc = pv.str("scope"); val rev = pv.str("revision"); preview = null
                        scope.act(ctx, L.t("已停用（可在回收站恢复）", "Disabled (restorable from trash)"), { loader.reload(true) }) { api.skillDelete(null, n, sc, rev) } }) { Text(L.t("停用", "Disabled")) }
                    TextButton(onClick = { preview = null }) { Text(L.t("关闭", "Close")) }
                }
            })
    }
    if (trash) {
        val t = rememberLoader { api.skillTrash() }
        AlertDialog(onDismissRequest = { trash = false }, confirmButton = { TextButton(onClick = { trash = false }) { Text(L.t("关闭", "Close")) } }, title = { Text(L.t("技能回收站", "Skills trash")) },
            text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val entries = t.state.data?.objs("entries")?.ifEmpty { t.state.data?.objs("items") ?: emptyList() } ?: emptyList()
                if (t.state.data != null && entries.isEmpty()) Text(L.t("回收站是空的", "Trash is empty"))
                t.state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                entries.forEach { en ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(en.str("name").ifBlank { en.str("entry") }, Modifier.weight(1f))
                        TextButton(onClick = { scope.act(ctx, L.t("已恢复启用", "Re-enabled"), { t.reload(); loader.reload(true) }) { api.skillRestore(null, en.str("entry").ifBlank { en.str("id") }) } }) { Text(L.t("恢复启用", "Re-enable")) }
                    }
                }
            } })
    }
}

@Composable
private fun SkillEditorDialog(e: JsonObject, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = e.bool("new")
    var name by remember { mutableStateOf(e.str("name")) }
    var content by remember { mutableStateOf(e.str("content")) }
    var skillScope by remember { mutableStateOf(e.str("scope").ifBlank { "user" }) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (isNew) L.t("新建技能", "New skill") else L.t("编辑技能 ${e.str("name")}", "Edit skill ${e.str("name")}")) },
        text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
            if (isNew) {
                OutlinedTextField(name, { name = it }, label = { Text(L.t("技能名（小写字母、数字、连字符）", "Skill name (lowercase letters, digits, hyphens)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row { listOf("user" to L.t("用户级", "User"), "workspace" to L.t("工作区级", "Workspace")).forEach { (k, l) -> FilterChip(skillScope == k, { skillScope = k }, label = { Text(l) }, modifier = Modifier.padding(end = 6.dp)) } }
            }
            OutlinedTextField(content, { content = it }, label = { Text("SKILL.md") }, minLines = 12, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text(L.t("删除（移入回收站）", "Delete (move to trash)"), color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                try {
                    if (isNew) api.skillCreate(null, name.trim(), content, skillScope)
                    else api.skillSave(null, e.str("name"), e.str("scope"), content, e.str("revision"), e.str("content"))
                    toast(ctx, L.t("已保存", "Saved")); onDismiss(); onSaved()
                } catch (ex: ApiError) {
                    toast(ctx, if (ex.httpStatus == 409) L.t("冲突：电脑上已被修改，请关闭后重新打开再改", "Conflict: it was modified on the computer; close and reopen before editing") else ex.userText())
                } catch (ex: Exception) { toast(ctx, ex.userText()) }
            }
        }) { Text(L.t("保存", "Save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
    if (confirmDelete) ConfirmDialog(L.t("删除技能", "Delete skill"), L.t("把 ${e.str("name")} 移入回收站？", "Move ${e.str("name")} to trash?"), L.t("删除", "Delete"), true, { confirmDelete = false }) {
        scope.act(ctx, L.t("已删除", "Deleted"), { onDismiss(); onSaved() }) { api.skillDelete(null, e.str("name"), e.str("scope"), e.str("revision")) }
    }
}


/** 从 SKILL.md 的 frontmatter 里取 name。 */
private fun skillNameOf(md: String): String? = Regex("(?m)^name:\\s*['\"]?([a-z0-9][a-z0-9-]*)").find(md)?.groupValues?.get(1)

/** GitHub 页面地址 → raw 地址；目录 / 仓库地址补 SKILL.md。 */
private fun rawSkillUrl(u: String): String {
    var url = u.trim()
    val m = Regex("^https://github\\.com/([^/]+)/([^/]+)(?:/(?:blob|tree)/([^/]+)(/.*)?)?/?$").find(url)
    if (m != null) {
        val (owner, repo, ref, path) = m.destructured
        val p = path.trimEnd('/')
        url = "https://raw.githubusercontent.com/$owner/$repo/${ref.ifBlank { "HEAD" }}" + (if (p.endsWith(".md", true)) p else "$p/SKILL.md")
    }
    return url
}

/** 安装技能：网址（SKILL.md 或 GitHub 目录）/ 手机里的 zip / 直接粘贴。落盘走契约的 /skill/create。 */
@Composable
private fun SkillInstallDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) }
    var url by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var skillScope by remember { mutableStateOf("user") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val pickZip = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val (md, folder) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    var best: Pair<String, String>? = null
                    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
                        java.util.zip.ZipInputStream(ins).use { z ->
                            while (true) {
                                val e = z.nextEntry ?: break
                                if (!e.isDirectory && e.name.substringAfterLast('/').equals("SKILL.md", true)) {
                                    val text = z.readBytes().decodeToString()
                                    if (best == null || e.name.length < best!!.second.length) best = text to e.name
                                }
                            }
                        }
                    }
                    val b = best ?: throw java.io.IOException(L.t("压缩包里没有 SKILL.md", "No SKILL.md in the archive"))
                    b.first to b.second.substringBeforeLast('/', "").substringAfterLast('/')
                }
                content = md; name = skillNameOf(md) ?: folder.lowercase().replace(Regex("[^a-z0-9-]"), "-")
                note = L.t("已从压缩包读出 SKILL.md（只安装正文；references / scripts 附件请在电脑上补齐）", "Read SKILL.md from the archive (only the body is installed; add references / scripts on the computer)")
            } catch (e: Exception) { note = L.t("读取失败：", "Read failed: ") + (e.message ?: e.javaClass.simpleName) }
            busy = false
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("安装技能", "Install skill")) },
        text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
            DshTabs(listOf(L.t("网址", "URL"), L.t("压缩包", "Archive"), L.t("粘贴", "Paste")), mode) { mode = it }
            Spacer(Modifier.height(8.dp))
            when (mode) {
                0 -> {
                    OutlinedTextField(url, { url = it }, label = { Text(L.t("SKILL.md 或 GitHub 目录地址", "SKILL.md or GitHub folder URL")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://github.com/owner/repo/tree/main/skills/xxx") })
                    TextButton(enabled = url.isNotBlank() && !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val raw = rawSkillUrl(url)
                                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    val c = java.net.URL(raw).openConnection() as java.net.HttpURLConnection
                                    c.connectTimeout = 10000; c.readTimeout = 20000
                                    if (c.responseCode !in 200..299) throw java.io.IOException(L.t("HTTP ${c.responseCode}：$raw", "HTTP ${c.responseCode}: $raw"))
                                    c.inputStream.use { it.readBytes().decodeToString() }
                                }
                                content = text; name = skillNameOf(text) ?: name
                                note = L.t("已下载 ${text.length} 字（${raw.substringAfter("://").take(60)}）", "Downloaded ${text.length} chars (${raw.substringAfter("://").take(60)})")
                            } catch (e: Exception) { note = L.t("下载失败：", "Download failed: ") + (e.message ?: e.javaClass.simpleName) }
                            busy = false
                        }
                    }) { Text(if (busy) L.t("下载中…", "Downloading…") else L.t("下载", "Download")) }
                }
                1 -> OutlinedButton(onClick = { pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, enabled = !busy) { Text(L.t("选择 .zip 文件", "Choose a .zip file")) }
                else -> {}
            }
            note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
            OutlinedTextField(name, { name = it.lowercase() }, label = { Text(L.t("技能名（小写字母、数字、连字符）", "Skill name (lowercase letters, digits, hyphens)")) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Row { listOf("user" to L.t("用户级（全局）", "User level (global)"), "workspace" to L.t("工作区级", "Workspace")).forEach { (k, l) -> FilterChip(skillScope == k, { skillScope = k }, label = { Text(l) }, modifier = Modifier.padding(end = 6.dp)) } }
            OutlinedTextField(content, { content = it; if (name.isBlank()) skillNameOf(it)?.let { n -> name = n } }, label = { Text(L.t("SKILL.md 内容", "SKILL.md content")) }, minLines = 8, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            Text(L.t("外来技能会让 AI 按其中的步骤操作，请只安装可信来源。", "Third-party skills make the AI follow their steps; only install from trusted sources."), style = MaterialTheme.typography.labelSmall, color = com.qdmz.dsh.ui.theme.DshColors.warn)
        } },
        confirmButton = { TextButton(enabled = !busy && name.isNotBlank() && content.isNotBlank(), onClick = {
            scope.launch {
                try { api.skillCreate(null, name.trim(), content, skillScope); toast(ctx, L.t("已安装，新会话即可使用", "Installed; available in new sessions")); onDismiss(); onDone() }
                catch (e: Exception) { toast(ctx, friendlyMessage(e.userText(), e)) }
            }
        }) { Text(L.t("安装", "Install")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}
