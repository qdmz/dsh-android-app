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

/** 1=周一 … 7=周日。 */
fun weekdayName(d: Int): String = (if (L.isEn) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun") else listOf("一", "二", "三", "四", "五", "六", "日")).getOrNull(d - 1) ?: "?"

fun describeTiming(r: JsonObject): String = when (r.str("kind")) {
    "every" -> L.t("每 ", "Every ") + humanSeconds(r.long("everySeconds"))
    "after" -> humanSeconds(r.long("afterSeconds")) + L.t("后一次", " later, once")
    "at" -> L.t("定时一次 ", "Once at ") + r.str("scheduledAt")
    "daily" -> L.t("每天 ${r.str("time")} (${r.str("timeZone")})", "Daily ${r.str("time")} (${r.str("timeZone")})")
    "weekly" -> L.t("每周", "Weekly ") + r.a("weekdays").joinToString(L.t("、", ", ")) { weekdayName((it.prim()?.content?.toIntOrNull() ?: 1)) } + " ${r.str("time")}"
    "cron" -> "cron ${r.str("expression")} (${r.str("timeZone")})"
    "rrule" -> "RRULE " + r.str("rrule").take(60)
    else -> r.str("kind")
}

fun humanSeconds(s: Long): String = when {
    s <= 0 -> "?"
    s % 86400 == 0L -> L.t("${s / 86400} 天", "${s / 86400} d")
    s % 3600 == 0L -> L.t("${s / 3600} 小时", "${s / 3600} h")
    s % 60 == 0L -> L.t("${s / 60} 分钟", "${s / 60} min")
    else -> L.t("$s 秒", "$s s")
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
                if (list.isEmpty()) item { EmptyBox(L.t("还没有定时任务", "No schedules yet")) }
                items(list, key = { it.str("id") }) { r ->
                    val paused = r.str("status") == "paused" || r.str("state") == "inactive"
                    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), onClick = { Nav.push(Route.ScheduleEdit(r)) }) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.str("title").ifBlank { L.t("未命名任务", "Untitled task") }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Tag(when (r.str("status")) { "active" -> L.t("运行中", "Running"); "paused" -> L.t("已暂停", "Paused"); "ended" -> L.t("已结束", "Finished"); else -> r.str("status").ifBlank { r.str("state") } },
                                    if (paused) MaterialTheme.colorScheme.surfaceVariant else DshColors.addBg)
                                if (r.bool("executionActive")) { Spacer(Modifier.width(4.dp)); Tag(L.t("执行中", "Running")) }
                            }
                            Text(describeTiming(r), style = MaterialTheme.typography.bodySmall)
                            if (r.str("prompt").isNotBlank()) Text(r.str("prompt"), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            r.o("target")?.let { t -> Text(L.t("投递：", "Delivery: ") + when (t.str("kind")) { "session" -> L.t("会话 ${t.str("sessionId").takeLast(8)}", "Session ${t.str("sessionId").takeLast(8)}"); "new_once" -> L.t("新会话（之后复用）", "New session (reused afterwards)"); "new" -> L.t("每次新会话", "New session each time"); else -> t.str("kind") }, style = MaterialTheme.typography.labelSmall) }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { scope.act(ctx, if (paused) L.t("已恢复", "Resumed") else L.t("已暂停", "Paused"), { loader.reload(true) }) { api.scheduleAction(if (paused) "resume" else "pause", r.str("id")) } }) { Text(if (paused) L.t("恢复", "Resume") else L.t("暂停", "Pause")) }
                                TextButton(onClick = { scope.act(ctx, L.t("已触发运行", "Run triggered"), { loader.reload(true) }) { api.scheduleAction("run", r.str("id")) } }) { Text(L.t("立即运行", "Run now")) }
                                TextButton(onClick = { viewFor = r }) { Text(L.t("详情", "Details")) }
                                TextButton(onClick = { historyFor = r }) { Text(L.t("历史", "History")) }
                                TextButton(onClick = { deleteFor = r }) { Text(L.t("删除", "Delete"), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
    deleteFor?.let { r -> ConfirmDialog(L.t("删除定时任务", "Delete schedule"), L.t("删除「${r.str("title")}」？", "Delete \"${r.str("title")}\"?"), L.t("删除", "Delete"), true, { deleteFor = null }) {
        scope.act(ctx, L.t("已删除", "Deleted"), { loader.reload(true) }) { api.scheduleDelete(r.str("id"), r.strOrNull("sessionId")) }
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
                            run.strOrNull("sessionId")?.let { sid -> TextButton(onClick = { historyFor = null; Nav.push(Route.Chat(sid)) }) { Text(L.t("打开会话", "Open session")) } }
                        }
                    } ?: Text(h.state.error ?: L.t("加载中…", "Loading…"))
                }
            })
    }
}

private val KINDS get() = listOf("every" to L.t("固定间隔", "Fixed interval"), "daily" to L.t("每天", "Daily"), "weekly" to L.t("每周", "Weekly"), "cron" to "Cron", "at" to L.t("指定时刻一次", "Once at a time"), "after" to L.t("延时一次", "Once after a delay"), "rrule" to "RRULE")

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
            scope.act(ctx, L.t("已保存", "Saved"), { saving = false; Nav.pop() }) {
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
            OutlinedTextField(title, { title = it }, label = { Text(L.t("标题", "Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(prompt, { prompt = it }, label = { Text(L.t("要发给 AI 的提示", "Prompt to send to the AI")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            Box {
                OutlinedButton(onClick = { kindMenu = true }, Modifier.fillMaxWidth()) { Text(L.t("时间规则：", "Schedule rule: ") + (KINDS.firstOrNull { it.first == kind }?.second ?: kind)) }
                DropdownMenu(kindMenu, { kindMenu = false }) { KINDS.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { kind = k; kindMenu = false }) } }
            }
            val num = KeyboardOptions(keyboardType = KeyboardType.Number)
            when (kind) {
                "every" -> OutlinedTextField(everyN, { everyN = it.filter(Char::isDigit) }, label = { Text(L.t("间隔（分钟）", "Interval (minutes)")) }, keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth())
                "after" -> OutlinedTextField(afterN, { afterN = it.filter(Char::isDigit) }, label = { Text(L.t("多少分钟后执行", "Run after how many minutes")) }, keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth())
                "at" -> {
                    OutlinedTextField(date, { date = it }, label = { Text(L.t("日期 YYYY-MM-DD", "Date YYYY-MM-DD")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(time, { time = it }, label = { Text(L.t("时间 HH:MM", "Time HH:MM")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                "daily" -> OutlinedTextField(time, { time = it }, label = { Text(L.t("时间 HH:MM", "Time HH:MM")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                "weekly" -> {
                    OutlinedTextField(time, { time = it }, label = { Text(L.t("时间 HH:MM", "Time HH:MM")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row { (1..7).forEach { d -> FilterChip(d in weekdays, { if (d in weekdays) weekdays.remove(d) else weekdays.add(d) }, label = { Text(weekdayName(d)) }, modifier = Modifier.padding(end = 2.dp)) } }
                }
                "cron" -> OutlinedTextField(cron, { cron = it }, label = { Text(L.t("Cron 表达式（分 时 日 月 周）", "Cron expression (min hour day month weekday)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                "rrule" -> OutlinedTextField(rrule, { rrule = it }, label = { Text(L.t("DTSTART + RRULE 两行", "DTSTART + RRULE (two lines)")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
            if (kind in setOf("at", "daily", "weekly", "cron")) OutlinedTextField(tz, { tz = it }, label = { Text(L.t("时区（IANA，如 Asia/Shanghai）", "Time zone (IANA, e.g. Asia/Shanghai)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(L.t("投递到", "Deliver to"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("session" to L.t("指定会话", "Specific session"), "new_once" to L.t("新会话(复用)", "New session (reused)"), "new" to L.t("每次新会话", "New session each time")).forEach { (k, l) -> FilterChip(targetKind == k, { targetKind = k }, label = { Text(l) }) }
            }
            if (targetKind == "session") OutlinedTextField(targetSession, { targetSession = it }, label = { Text(L.t("会话 ID", "Session ID")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            else {
                OutlinedTextField(cwd, { cwd = it }, label = { Text(L.t("新会话工作目录（可空）", "New session working directory (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(preset, { preset = it }, label = { Text(L.t("Agent 预设 ID（可空）", "Agent preset ID (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text(L.t("启用", "Enabled"), Modifier.weight(1f)); Switch(active, { active = it }) }
            if (editing) Text(L.t("ID：${rec!!.str("id")} · 更新于 ${rec.str("updatedAt")}", "ID: ${rec!!.str("id")} · updated ${rec.str("updatedAt")}"), style = MaterialTheme.typography.labelSmall)
        }
    }
}
