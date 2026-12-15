package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.serialization.json.JsonObject

private val RANGES = listOf("today" to "今天", "yesterday" to "昨天", "3d" to "3 天", "7d" to "7 天", "30d" to "30 天", "all" to "全部")

/** 用量统计（/stats/overview）：指标卡 + 每日堆叠柱 + token 构成环形图 + 模型 / 会话排行 + 年度热力图。 */
@Composable
fun StatsScreen() {
    val api = AppState.api ?: return
    var range by remember { mutableStateOf("7d") }
    var showRaw by remember { mutableStateOf(false) }
    // 新插件一次回包里 ranges 带齐各档，切换范围不用再请求；老插件没有 ranges 时按档单独取
    val loader = rememberLoader { api.statsOverview("7d") }
    ScreenScaffold(L.t("用量统计", "Usage"), navigationIcon = { DrawerButton() }, actions = {
        IconButton(onClick = { showRaw = !showRaw }) { Icon(if (showRaw) Icons.Default.BarChart else Icons.Default.DataObject, if (showRaw) "图表" else "原始数据") }
        IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RANGES.forEach { (k, l) -> FilterChip(range == k, { range = k }, label = { Text(l) }) }
            }
            LoadView(loader) { d ->
                val inline = d.o("ranges")?.o(range) ?: d.o("overview")?.takeIf { it.str("range") == range }
                if (inline != null) StatsContent(inline, range, showRaw)
                else {
                    val single = rememberLoader(range) { api.statsOverview(range) }
                    LoadView(single) { d2 -> StatsContent(d2.o("overview") ?: d2, range, showRaw) }
                }
            }
        }
    }
}

@Composable
private fun StatsContent(ov: JsonObject, range: String, showRaw: Boolean) {
    if (showRaw) Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) { JsonTree(ov, "overview", startExpanded = true) }
    else StatsBody(ov, range)
}

@Composable
private fun StatsBody(ov: JsonObject, range: String) {
    val colors = chartColors()
    val kpi = ov.o("kpi")
    val uncached = kpi.long("uncachedInputTokens"); val cacheR = kpi.long("cacheReadTokens"); val cacheW = kpi.long("cacheWriteTokens"); val out = kpi.long("outputTokens")
    val total = uncached + cacheR + cacheW + out
    val inputAll = uncached + cacheR + cacheW
    val hit = if (inputAll > 0) cacheR * 100.0 / inputAll else null
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 指标卡
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("总 Tokens", formatCompact(total), Modifier.weight(1f), Icons.Default.Token, sub = "输入 ${formatCompact(inputAll)} · 输出 ${formatCompact(out)}", accent = colors[0])
            StatCard("缓存命中率", hit?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—", Modifier.weight(1f), Icons.Default.Bolt, sub = "命中 ${formatCompact(cacheR)} tokens", accent = colors[2])
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("会话", formatNumber(kpi.long("sessions")), Modifier.weight(1f), Icons.Default.Forum, sub = "${formatNumber(kpi.long("turns"))} 轮对话", accent = colors[1])
            StatCard("模型请求", formatNumber(kpi.long("steps")), Modifier.weight(1f), Icons.Default.SwapVert, sub = "活跃 ${kpi.long("days")} 天", accent = colors[3])
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("模型耗时", formatDuration(kpi.long("llmMs")), Modifier.weight(1f), Icons.Default.Psychology, accent = colors[4])
            StatCard("工具耗时", formatDuration(kpi.long("toolMs")), Modifier.weight(1f), Icons.Default.Build, sub = "总活跃 ${formatDuration(kpi.long("activeMs"))}", accent = colors[5])
        }

        // 每日用量
        val days = ov.objs("days").takeLast(31)
        if (days.isNotEmpty()) ChartCard("每日 Token 用量", "按天堆叠：未缓存输入 / 缓存读 / 缓存写 / 输出") {
            val series = listOf(BarSeries("未缓存输入", colors[0]), BarSeries("缓存读", colors[2]), BarSeries("缓存写", colors[3]), BarSeries("输出", colors[1]))
            StackedBarChart(
                labels = days.map { it.str("day").let { s -> if (s.length >= 10) s.substring(5) else s } },
                series = series,
                values = days.map { listOf(it.long("uncachedInputTokens"), it.long("cacheReadTokens"), it.long("cacheWriteTokens"), it.long("outputTokens")) },
            )
            val req = days.sumOf { it.long("requests") }; val turns = days.sumOf { it.long("turns") }
            Text("区间内 ${formatNumber(req)} 次请求 · ${formatNumber(turns)} 轮", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // Token 构成
        if (total > 0) ChartCard("Token 构成", rangeLabel(range)) {
            DonutChart(listOf("未缓存输入" to uncached, "缓存读" to cacheR, "缓存写" to cacheW, "输出" to out), colors = listOf(colors[0], colors[2], colors[3], colors[1]))
        }

        // 模型排行
        val models = ov.objs("models")
        if (models.isNotEmpty()) ChartCard("按模型", "${models.size} 个模型 · 按计费 tokens 排序") {
            if (models.size > 1) {
                DonutChart(models.take(6).map { modelName(it) to it.long("billedTokens") } +
                    (if (models.size > 6) listOf("其他" to models.drop(6).sumOf { it.long("billedTokens") }) else emptyList()), size = 116)
                Spacer(Modifier.height(10.dp))
            }
            val maxM = models.maxOf { it.long("billedTokens") }
            models.take(12).forEachIndexed { i, m ->
                RankBar(modelName(m), m.long("billedTokens"), maxM, colors[i % colors.size], formatCompact(m.long("billedTokens")),
                    sub = listOfNotNull(m.str("providerName").ifBlank { m.str("provider") }.ifBlank { null }, "${formatNumber(m.long("requests"))} 次请求", "${formatNumber(m.long("turns"))} 轮",
                        m.longOrNull("lastAt")?.takeIf { it > 0 }?.let { "最近 " + formatTime(it) }).joinToString(" · "))
            }
        } else ChartCard("按模型", null) { Text("这个区间还没有按模型记账的数据", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        // 会话排行
        val sessions = ov.objs("sessions")
        if (sessions.isNotEmpty()) ChartCard("用量最多的会话", null) {
            val maxS = sessions.maxOf { it.long("billedTokens") }.coerceAtLeast(1)
            sessions.sortedByDescending { it.long("billedTokens") }.take(10).forEach { s ->
                RankBar(s.str("title").ifBlank { s.str("sessionId").take(16) }, s.long("billedTokens"), maxS, colors[1], formatCompact(s.long("billedTokens")),
                    sub = listOfNotNull("${formatNumber(s.long("turns"))} 轮", s.longOrNull("lastAt")?.takeIf { it > 0 }?.let { formatTime(it) }, s.str("cwd").ifBlank { null }?.substringAfterLast('/')).joinToString(" · "))
            }
        }

        // 上下文构成（最近一次）
        ov.o("composition")?.let { c ->
            val sys = c.long("systemTokens"); val tools = c.long("toolsTokens"); val msg = c.long("messageTokens")
            if (sys + tools + msg > 0) ChartCard("最近一次请求的上下文构成", ov.longOrNull("compositionAt")?.let { formatFullTime(it) }) {
                DonutChart(listOf("系统提示" to sys, "工具定义" to tools, "对话消息" to msg), colors = listOf(colors[4], colors[5], colors[0]), centerLabel = "上下文", size = 116)
            }
        }

        // 年度热力图
        val heat = ov.objs("heatmap").map { it.str("day") to it.long("tokens") }
        if (heat.isNotEmpty()) ChartCard("活跃热力图", "每格一天，颜色越深 token 越多") { Heatmap(heat) }

        val untracked = ov.long("untrackedBilled"); val history = ov.long("historyBilled")
        if (untracked > 0 || history > 0) Text(listOfNotNull(
            if (untracked > 0) "未归属到日期的用量 ${formatCompact(untracked)}" else null,
            if (history > 0) "首采前历史 ${formatCompact(history)}" else null).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ov.longOrNull("generatedAt")?.let { Text("统计时间 ${formatFullTime(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
    }
}

private fun modelName(m: JsonObject) = m.str("modelName").ifBlank { m.str("model") }.ifBlank { "未知模型" }
private fun rangeLabel(r: String) = RANGES.firstOrNull { it.first == r }?.second ?: r

@Composable
fun ChartCard(title: String, subtitle: String?, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}
