package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.serialization.json.*

@Composable
fun HostSettingsScreen() {
    val api = AppState.api ?: return
    val loader = rememberLoader { api.hostSettings() }
    var filter by remember { mutableStateOf("") }
    ScreenScaffold(L.t("宿主设置", "Host settings"), navigationIcon = { DrawerButton() }, actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { d ->
            val list = d.objs("namespaces").distinctBy { it.str("ns") }.filter { filter.isBlank() || it.str("ns").contains(filter, true) }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.padding(12.dp)) {
                        if (!d.bool("writable")) Text(L.t("宿主报告设置不可写（只读模式）", "The host reports settings are not writable (read-only mode)"), color = DshColors.warn, style = MaterialTheme.typography.bodySmall)
                        Text(L.t("这里是电脑上 DSH 与各插件的设置（含插件设置），改动按字段路径写入（settings.mutate，带 revision 乐观并发）。标「重启生效」的需要重启 DSH。", "These are the settings of DSH and its plugins on the computer (including plugin settings). Changes are written by field path (settings.mutate with revision-based optimistic concurrency). Items marked \"restart\" need a DSH restart."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                            placeholder = { Text(L.t("按命名空间筛选，如 llm / permission / mcp", "Filter by namespace, e.g. llm / permission / mcp")) }, leadingIcon = { Icon(Icons.Default.Search, null) })
                    }
                }
                items(list, key = { "ns:" + it.str("ns") }) { ns -> HostNamespaceCard(ns, writable = d.boolOrNull("writable") != false) { loader.reload(true) } }
            }
        }
    }
}

/** 一个设置命名空间：按字段元数据画控件（开关 / 点选 / 数字 / 文本），其余字段可按 JSON 编辑。 */
@Composable
fun HostNamespaceCard(ns: JsonObject, writable: Boolean = true, onChanged: () -> Unit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var current by remember(ns) { mutableStateOf(ns) }
    val name = current.str("ns")
    val value = current.o("value") ?: JsonObject(emptyMap())
    val fields = current.objs("fields")
    var editJson by remember { mutableStateOf<Pair<String, JsonElement?>?>(null) }
    var addKey by remember { mutableStateOf(false) }
    var secretFor by remember { mutableStateOf<String?>(null) }

    fun mutate(ops: List<JsonObject>, ok: String = L.t("已保存", "Saved")) {
        scope.act(ctx, ok) {
            val r = api.hostSettingsMutate(name, ops, current.longOrNull("revision"))
            r.o("namespace")?.let { current = it }
            onChanged()
        }
    }

    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.clickable { open = !open }.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (current.str("applies") == "restart") Tag(L.t("重启生效", "Restart to apply"), MaterialTheme.colorScheme.errorContainer)
                Spacer(Modifier.width(4.dp))
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (!open) Text(value.keys.take(6).joinToString(", "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            val described = fields.map { it.str("key") }.toSet()
            fields.forEach { f -> FieldEditor(f, value[f.str("key")], writable) { v -> mutate(listOf(DshApi.opSet(listOf(f.str("key")), v))) } }
            value.filterKeys { it !in described }.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().clickable(enabled = writable) { editJson = k to v }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(k, style = MaterialTheme.typography.bodyMedium)
                        Text(friendlyValue(v, k).take(160), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (writable) Icon(Icons.Default.Edit, L.t("编辑", "Edit"), Modifier.size(16.dp))
                }
            }
            current.objs("secrets").forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.t("密钥 ${s.str("path")}：", "Secret ${s.str("path")}: ") + if (s.bool("set")) L.t("已设置", "Set") else L.t("未设置", "Not set"), style = MaterialTheme.typography.bodySmall, color = if (s.bool("set")) DshColors.add else DshColors.warn)
                        current.strOrNull("credentialRef")?.let { Text(L.t("凭据引用：$it", "Credential ref: $it"), style = MaterialTheme.typography.labelSmall) }
                    }
                    if (writable) TextButton(onClick = { secretFor = s.str("path") }) { Text(L.t("写入", "Write")) }
                }
            }
            Row {
                if (writable) TextButton(onClick = { addKey = true }) { Text(L.t("按路径设置…", "Set by path…")) }
                Spacer(Modifier.weight(1f))
                Text("rev ${current.long("revision")}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
    }
    editJson?.let { (k, v) ->
        InputDialog(L.t("编辑 $name.$k（JSON）", "Edit $name.$k (JSON)"), v.display().let { if (v is JsonPrimitive && v.isString) DshJson.encodeToString(JsonElement.serializer(), v) else it.ifEmpty { "null" } },
            multiline = true, onDismiss = { editJson = null }) { text ->
            val parsed = parseJsonOrNull(text.trim())
            if (parsed == null) toast(ctx, L.t("不是合法 JSON（字符串请加引号）", "Not valid JSON (quote strings)")) else mutate(listOf(DshApi.opSet(listOf(k), parsed)))
        }
    }
    if (addKey) PathSetDialog(onDismiss = { addKey = false }) { path, v, unset ->
        mutate(listOf(if (unset) DshApi.opUnset(path) else DshApi.opSet(path, v)), if (unset) L.t("已恢复默认", "Reset to default") else L.t("已保存", "Saved"))
    }
    secretFor?.let { path ->
        InputDialog(L.t("写入密钥 $path", "Write secret $path"), label = L.t("密钥值（不会回显）", "Secret value (not echoed)"), onDismiss = { secretFor = null }) { v ->
            if (v.isNotBlank()) mutate(listOf(DshApi.opSet(path.split('.'), v.trim())), L.t("已提交（宿主若不接受会提示）", "Submitted (the host will say if it rejects it)"))
        }
    }
}

@Composable
private fun FieldEditor(f: JsonObject, v: JsonElement?, writable: Boolean, onSet: (Any?) -> Unit) {
    val key = f.str("key")
    var dialog by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(key, style = MaterialTheme.typography.bodyMedium)
            if (f.str("type") != "boolean") Text(friendlyValue(v, key).take(120), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when (f.str("type")) {
            "boolean" -> Switch((v as? JsonPrimitive)?.booleanOrNull == true, { onSet(it) }, enabled = writable)
            "enum" -> Box {
                TextButton(onClick = { menu = true }, enabled = writable) { Text(L.t("选择", "Choose")) }
                DropdownMenu(menu, { menu = false }) {
                    f.a("options").forEach { o -> DropdownMenuItem(text = { Text(o.display()) }, onClick = { menu = false; onSet(o) }) }
                }
            }
            else -> if (writable) IconButton(onClick = { dialog = true }) { Icon(Icons.Default.Edit, L.t("编辑", "Edit"), Modifier.size(18.dp)) }
        }
    }
    if (dialog) {
        val number = f.str("type") == "number"
        val isMap = f.str("type") == "map" || v is JsonObject || v is JsonArray
        InputDialog("$key" + (if (number) L.t("（${f.double("min") ?: "-∞"} ~ ${f.double("max") ?: "∞"}）", " (${f.double("min") ?: "-∞"} ~ ${f.double("max") ?: "∞"})") else ""),
            if (isMap) v.display() else (v as? JsonPrimitive)?.content ?: "", multiline = isMap, number = number, onDismiss = { dialog = false }) { t ->
            when {
                number -> t.trim().toDoubleOrNull()?.let { d -> onSet(if (d % 1.0 == 0.0 && f.double("step")?.let { it % 1.0 == 0.0 } != false) d.toLong() else d) }
                isMap -> parseJsonOrNull(t)?.let { onSet(it) }
                else -> onSet(t)
            }
        }
    }
}

@Composable
private fun PathSetDialog(onDismiss: () -> Unit, onDone: (List<String>, JsonElement?, Boolean) -> Unit) {
    var path by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("按路径设置", "Set by path")) },
        text = { Column {
            OutlinedTextField(path, { path = it }, label = { Text(L.t("路径（用 . 分隔，如 providers.myapi.baseURL）", "Path (dot-separated, e.g. providers.myapi.baseURL)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value, { value = it }, label = { Text(L.t("值（JSON；字符串加引号）", "Value (JSON; quote strings)")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
        } },
        confirmButton = {
            Row {
                TextButton(onClick = { onDismiss(); onDone(path.split('.').filter { it.isNotBlank() }, null, true) }, enabled = path.isNotBlank()) { Text(L.t("恢复默认（unset）", "Reset to default (unset)")) }
                TextButton(onClick = { val p = parseJsonOrNull(value.trim()) ?: JsonPrimitive(value); onDismiss(); onDone(path.split('.').filter { it.isNotBlank() }, p, false) }, enabled = path.isNotBlank()) { Text(L.t("设置", "Settings")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

/** 设置值给人看的写法：未设置 / 分组数字 / 对象只报项数与键名 / 数组只报条数。 */
fun friendlyValue(v: JsonElement?, key: String? = null): String = when (v) {
    null, JsonNull -> L.t("（未设置）", "(not set)")
    is JsonPrimitive -> when {
        v.isString -> v.content.ifEmpty { L.t("（空字符串）", "(empty string)") }
        v.booleanOrNull != null -> if (v.boolean) L.t("开", "On") else L.t("关", "Off")
        else -> friendlyLeaf(key, v) ?: v.content
    }
    is JsonObject -> if (v.isEmpty()) L.t("（空）", "(empty)") else L.t("${v.size} 项：", "${v.size} items:") + v.keys.take(5).joinToString(L.t("、", ", ")) + if (v.size > 5) "…" else ""
    is JsonArray -> if (v.isEmpty()) L.t("（空列表）", "(empty list)") else L.t("${v.size} 条：", "${v.size} entries:") + v.take(3).joinToString(L.t("、", ", ")) { (it as? JsonPrimitive)?.content ?: "{…}" } + if (v.size > 3) "…" else ""
}
