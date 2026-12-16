package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.serialization.json.JsonObject
import java.util.TimeZone

fun describeTiming(r: JsonObject): String = when (r.str("kind")) {
    "every" -> "每 " + humanSeconds(r.long("everySeconds"))
    "after" -> humanSeconds(r.long("afterSeconds")) + "后一次"
    "at" -> "定时一次 " + r.str("scheduledAt")
    "daily" -> "每天 ${r.str("time")} (${r.str("timeZone")})"
    "weekly" -> "每周" + r.a("weekdays").joinToString("、") { "一二三四五六日".getOrNull((it.prim()?.content?.toIntOrNull() ?: 1) - 1)?.toString() ?: "?" } + " ${r.str("time")}"
    "cron" -> "cron ${r.str("expression")} (${r.str("timeZone")})"
    "rrule" -> "RRULE " + r.str("rrule").take(60)
    else -> r.str("kind")
}

fun humanSeconds(s: Long): String = when {
    s <= 0 -> "?"
    s % 86400 == 0L -> "${s / 86400} 天"
    s % 3600 == 0L -> "${s / 3600} 小时"
    s % 60 == 0L -> "${s / 60} 分钟"
    else -> "$s 秒"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulesScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { api.scheduleCatalog().objs("records") }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    var historyFor by remember { mutableStateOf<JsonObject?>(null) }
    var viewFor by remember { mutableStateOf<JsonObject?>(null) }
    ScreenScaffold(L.t("定时任务", "Schedules"), navigationIcon = { DrawerButton() }, actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } },
        fab = { ExtendedFloatingActionButton(onClick = { Nav.push(Route.ScheduleEdit()) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("新建任务", "New task")) }) }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                if (list.isEmpty()) item { EmptyBox("还没有定时任务") }
                items(list, key = { it.str("id") }) { r ->
                    val paused = r.str("status") == "paused" || r.str("state") == "inactive"
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { Nav.push(Route.ScheduleEdit(r)) }) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.str("title").ifBlank { "未命名任务" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Tag(when (r.str("status")) { "active" -> "运行中"; "paused" -> "已暂停"; "ended" -> "已结束"; else -> r.str("status").ifBlank { r.str("state") } },
                                    if (paused) MaterialTheme.colorScheme.surfaceVariant else DshColors.addBg)
                                if (r.bool("executionActive")) { Spacer(Modifier.width(4.dp)); Tag("执行中") }
                            }
                            Text(describeTiming(r), style = MaterialTheme.typography.bodySmall)
                            if (r.str("prompt").isNotBlank()) Text(r.str("prompt"), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            r.o("target")?.let { t -> Text("投递：" + when (t.str("kind")) { "session" -> "会话 ${t.str("sessionId").takeLast(8)}"; "new_once" -> "新会话（之后复用）"; "new" -> "每次新会话"; else -> t.str("kind") }, style = MaterialTheme.typography.labelSmall) }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { scope.act(ctx, if (paused) "已恢复" else "已暂停", { loader.reload(true) }) { api.scheduleAction(if (paused) "resume" else "pause", r.str("id")) } }) { Text(if (paused) "恢复" else "暂停") }
                                TextButton(onClick = { scope.act(ctx, "已触发运行", { loader.reload(true) }) { api.scheduleAction("run", r.str("id")) } }) { Text(L.t("立即运行", "Run now")) }
                                TextButton(onClick = { viewFor = r }) { Text(L.t("详情", "Details")) }
                                TextButton(onClick = { historyFor = r }) { Text(L.t("历史", "History")) }
                                TextButton(onClick = { deleteFor = r }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
    deleteFor?.let { r -> ConfirmDialog("删除定时任务", "删除「${r.str("title")}」？", "删除", true, { deleteFor = null }) {
        scope.act(ctx, "已删除", { loader.reload(true) }) { api.scheduleDelete(r.str("id"), r.strOrNull("sessionId")) }
    } }
    viewFor?.let { r ->
        val v = rememberLoader(r.str("id")) { api.scheduleView(r.str("id"), r.strOrNull("sessionId")) }
        AlertDialog(onDismissRequest = { viewFor = null }, confirmButton = {
            Row {
                TextButton(onClick = { viewFor = null; Nav.push(Route.ScheduleEdit(r)) }) { Text(L.t("编辑", "Edit")) }
                TextButton(onClick = { viewFor = null }) { Text(L.t("关闭", "Close")) }
            }
        }, title = { Text(r.str("title").ifBlank { L.t("任务详情", "Task details") }) }, text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                v.state.data?.let { d ->
                    val rec = d.o("record") ?: d.o("schedule") ?: d.o("task") ?: d
                    Text(describeTiming(rec.o("timing") ?: rec), style = MaterialTheme.typography.bodyMedium)
                    rec.strOrNull("nextRunAt")?.let { LabeledRow(L.t("下次运行", "Next run"), it) }
                    rec.strOrNull("lastRunAt")?.let { LabeledRow(L.t("上次运行", "Last run"), it) }
                    if (rec.str("prompt").isNotBlank()) { Text(L.t("提示词", "Prompt"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge); MarkdownText(rec.str("prompt")) }
                    ReadableData(JsonObject(d.filterKeys { it != "ok" }), Modifier.padding(top = 8.dp), title = L.t("全部字段", "All fields"))
                } ?: v.state.error?.let { ErrorCard(it, v.state.cause) { v.reload() } } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        })
    }
    historyFor?.let { r ->
        val h = rememberLoader(r.str("id")) { api.scheduleHistory(r.str("id"), r.strOrNull("sessionId")) }
        AlertDialog(onDismissRequest = { historyFor = null }, confirmButton = { TextButton(onClick = { historyFor = null }) { Text(L.t("关闭", "Close")) } },
            title = { Text(L.t("运行历史", "Run history")) }, text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    h.state.data?.let { d ->
                        val runs = d.objs("runs").ifEmpty { d.objs("items") }.ifEmpty { d.objs("history") }
                        if (runs.isEmpty()) ReadableData(d)
                        runs.forEach { run ->
                            Text((run.strOrNull("startedAt") ?: run.strOrNull("at") ?: run.long("time").let { formatFullTime(it) }) + " · " + run.str("status").ifBlank { run.str("outcome") },
                                style = MaterialTheme.typography.bodySmall)
                            run.strOrNull("sessionId")?.let { sid -> TextButton(onClick = { historyFor = null; Nav.push(Route.Chat(sid)) }) { Text("打开会话") } }
                        }
                    } ?: Text(h.state.error ?: "加载中…")
                }
            })
    }
}

private val KINDS = listOf("every" to "固定间隔", "daily" to "每天", "weekly" to "每周", "cron" to "Cron", "at" to "指定时刻一次", "after" to "延时一次", "rrule" to "RRULE")

@Composable
fun ScheduleEditScreen(r: Route.ScheduleEdit) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rec = r.record
    val editing = rec != null
    var title by remember { mutableStateOf(rec?.str("title") ?: "") }
    var prompt by remember { mutableStateOf(rec?.str("prompt") ?: "") }
    var kind by remember { mutableStateOf(rec?.str("kind")?.ifBlank { null } ?: "every") }
    var everyN by remember { mutableStateOf(rec?.long("everySeconds")?.takeIf { it > 0 }?.let { (it / 60).toString() } ?: "60") }
    var afterN by remember { mutableStateOf(rec?.long("afterSeconds")?.takeIf { it > 0 }?.let { (it / 60).toString() } ?: "30") }
    var time by remember { mutableStateOf(rec?.str("time")?.ifBlank { null } ?: "09:00") }
    var date by remember { mutableStateOf(rec?.str("scheduledAt")?.take(10)?.ifBlank { null } ?: java.time.LocalDate.now().plusDays(1).toString()) }
    var tz by remember { mutableStateOf(rec?.str("timeZone")?.ifBlank { null } ?: TimeZone.getDefault().id) }
    var cron by remember { mutableStateOf(rec?.str("expression")?.ifBlank { null } ?: "0 9 * * 1-5") }
    var rrule by remember { mutableStateOf(rec?.str("rrule") ?: "") }
    val weekdays = remember { mutableStateListOf<Int>().apply { rec?.a("weekdays")?.mapNotNull { it.prim()?.content?.toIntOrNull() }?.let { addAll(it) } ?: addAll(listOf(1, 2, 3, 4, 5)) } }
    val t0 = rec?.o("target")
    var targetKind by remember { mutableStateOf(t0?.str("kind")?.ifBlank { null } ?: if (r.sessionId != null) "session" else "new_once") }
    var targetSession by remember { mutableStateOf(t0?.str("sessionId")?.ifBlank { null } ?: r.sessionId ?: rec?.str("targetSessionId") ?: "") }
    var cwd by remember { mutableStateOf(t0?.o("create")?.str("cwd") ?: AppState.store.defaultCwd) }
    var preset by remember { mutableStateOf(t0?.o("create")?.str("agentPreset") ?: "") }
    var active by remember { mutableStateOf(rec?.let { it.str("status") != "paused" && it.str("state") != "inactive" } ?: true) }
    var saving by remember { mutableStateOf(false) }
    var kindMenu by remember { mutableStateOf(false) }

    fun timing(): JsonObject = when (kind) {
        "every" -> jsonOf("kind" to "every", "every_seconds" to (everyN.toLongOrNull() ?: 60) * 60)
        "after" -> jsonOf("kind" to "after", "after_seconds" to (afterN.toLongOrNull() ?: 30) * 60)
        "at" -> jsonOf("kind" to "at", "at" to mapOf("date" to date.trim(), "time" to time.trim(), "time_zone" to tz.trim()))
        "daily" -> jsonOf("kind" to "daily", "daily" to mapOf("time" to time.trim(), "time_zone" to tz.trim()))
        "weekly" -> jsonOf("kind" to "weekly", "weekly" to mapOf("time" to time.trim(), "time_zone" to tz.trim(), "weekdays" to weekdays.sorted()))
        "rrule" -> jsonOf("kind" to "rrule", "rrule" to rrule.trim())
        else -> jsonOf("kind" to "cron", "cron" to mapOf("expression" to cron.trim(), "time_zone" to tz.trim()))
    }
    fun target(): JsonObject = when (targetKind) {
        "session" -> jsonOf("kind" to "session", "sessionId" to targetSession.trim())
        else -> jsonOf("kind" to targetKind, "create" to mapOf("cwd" to cwd.trim().ifEmpty { null }, "agentPreset" to preset.trim().ifEmpty { null }).filterValues { it != null })
    }

    ScreenScaffold(if (editing) L.t("编辑定时任务", "Edit schedule") else L.t("新建定时任务", "New schedule"), actions = {
        TextButton(onClick = {
            saving = true
            scope.act(ctx, "已保存", { saving = false; Nav.pop() }) {
                try {
                    if (editing) {
                        api.scheduleUpdate(rec!!.str("id"), jsonOf("title" to title.trim(), "prompt" to prompt, "timing" to timing(), "target" to target(), "active" to active), rec.strOrNull("updatedAt"))
                    } else {
                        val created = api.scheduleCreate(title.trim(), prompt, timing(), target()).o("record")
                        if (!active && created != null) api.scheduleAction("pause", created.str("id"))
                    }
                } finally { saving = false }
            }
        }, enabled = !saving && title.isNotBlank() && prompt.isNotBlank()) { Text(L.t("保存", "Save")) }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(prompt, { prompt = it }, label = { Text("要发给 AI 的提示") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            Box {
                OutlinedButton(onClick = { kindMenu = true }, Modifier.fillMaxWidth()) { Text("时间规则：" + (KINDS.firstOrNull { it.first == kind }?.second ?: kind)) }
                DropdownMenu(kindMenu, { kindMenu = false }) { KINDS.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { kind = k; kindMenu = false }) } }
            }
            val num = KeyboardOptions(keyboardType = KeyboardType.Number)
            when (kind) {
                "every" -> OutlinedTextField(everyN, { everyN = it.filter(Char::isDigit) }, label = { Text("间隔（分钟）") }, keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth())
                "after" -> OutlinedTextField(afterN, { afterN = it.filter(Char::isDigit) }, label = { Text("多少分钟后执行") }, keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth())
                "at" -> {
                    OutlinedTextField(date, { date = it }, label = { Text("日期 YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(time, { time = it }, label = { Text("时间 HH:MM") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                "daily" -> OutlinedTextField(time, { time = it }, label = { Text("时间 HH:MM") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                "weekly" -> {
                    OutlinedTextField(time, { time = it }, label = { Text("时间 HH:MM") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row { (1..7).forEach { d -> FilterChip(d in weekdays, { if (d in weekdays) weekdays.remove(d) else weekdays.add(d) }, label = { Text("一二三四五六日"[d - 1].toString()) }, modifier = Modifier.padding(end = 2.dp)) } }
                }
                "cron" -> OutlinedTextField(cron, { cron = it }, label = { Text("Cron 表达式（分 时 日 月 周）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                "rrule" -> OutlinedTextField(rrule, { rrule = it }, label = { Text("DTSTART + RRULE 两行") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
            if (kind in setOf("at", "daily", "weekly", "cron")) OutlinedTextField(tz, { tz = it }, label = { Text("时区（IANA，如 Asia/Shanghai）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("投递到", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("session" to "指定会话", "new_once" to "新会话(复用)", "new" to "每次新会话").forEach { (k, l) -> FilterChip(targetKind == k, { targetKind = k }, label = { Text(l) }) }
            }
            if (targetKind == "session") OutlinedTextField(targetSession, { targetSession = it }, label = { Text("会话 ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            else {
                OutlinedTextField(cwd, { cwd = it }, label = { Text("新会话工作目录（可空）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(preset, { preset = it }, label = { Text("Agent 预设 ID（可空）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("启用", Modifier.weight(1f)); Switch(active, { active = it }) }
            if (editing) Text("ID：${rec!!.str("id")} · 更新于 ${rec.str("updatedAt")}", style = MaterialTheme.typography.labelSmall)
        }
    }
}
