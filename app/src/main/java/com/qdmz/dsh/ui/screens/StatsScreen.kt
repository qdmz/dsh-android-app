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

private val RANGES get() = listOf("today" to L.t("今天", "Today"), "yesterday" to L.t("昨天", "Yesterday"), "3d" to L.t("3 天", "3 days"), "7d" to L.t("7 天", "7 days"), "30d" to L.t("30 天", "30 days"), "all" to L.t("全部", "All"))

/** 用量统计（/stats/overview）：指标卡 + 每日堆叠柱 + token 构成环形图 + 模型 / 会话排行 + 年度热力图。 */
@Composable
fun StatsScreen() {
    val api = AppState.api ?: return
    var range by remember { mutableStateOf("7d") }
    var showRaw by remember { mutableStateOf(false) }
    // 新插件一次回包里 ranges 带齐各档，切换范围不用再请求；老插件没有 ranges 时按档单独取
    val loader = rememberLoader { api.statsOverview("7d") }
    ScreenScaffold(L.t("用量统计", "Usage"), navigationIcon = { DrawerButton() }, actions = {
        IconButton(onClick = { showRaw = !showRaw }) { Icon(if (showRaw) Icons.Default.BarChart else Icons.Default.DataObject, if (showRaw) L.t("图表", "Charts") else L.t("原始数据", "Raw data")) }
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
            StatCard(L.t("总 Tokens", "Total tokens"), formatCompact(total), Modifier.weight(1f), Icons.Default.Token, sub = L.t("输入 ${formatCompact(inputAll)} · 输出 ${formatCompact(out)}", "Input ${formatCompact(inputAll)} · output ${formatCompact(out)}"), accent = colors[0])
            StatCard(L.t("缓存命中率", "Cache hit rate"), hit?.let { String.format(java.util.Locale.US, "%.1f%%", it) } ?: "—", Modifier.weight(1f), Icons.Default.Bolt, sub = L.t("命中 ${formatCompact(cacheR)} tokens", "${formatCompact(cacheR)} tokens hit"), accent = colors[2])
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(L.t("会话", "Sessions"), formatNumber(kpi.long("sessions")), Modifier.weight(1f), Icons.Default.Forum, sub = L.t("${formatNumber(kpi.long("turns"))} 轮对话", "${formatNumber(kpi.long("turns"))} turns"), accent = colors[1])
            StatCard(L.t("模型请求", "Model requests"), formatNumber(kpi.long("steps")), Modifier.weight(1f), Icons.Default.SwapVert, sub = L.t("活跃 ${kpi.long("days")} 天", "Active ${kpi.long("days")} days"), accent = colors[3])
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(L.t("模型耗时", "Model time"), formatDuration(kpi.long("llmMs")), Modifier.weight(1f), Icons.Default.Psychology, accent = colors[4])
            StatCard(L.t("工具耗时", "Tool time"), formatDuration(kpi.long("toolMs")), Modifier.weight(1f), Icons.Default.Build, sub = L.t("总活跃 ${formatDuration(kpi.long("activeMs"))}", "Total active ${formatDuration(kpi.long("activeMs"))}"), accent = colors[5])
        }

        // 每日用量
        val days = ov.objs("days").takeLast(31)
        if (days.isNotEmpty()) ChartCard(L.t("每日 Token 用量", "Daily token usage"), L.t("按天堆叠：未缓存输入 / 缓存读 / 缓存写 / 输出", "Stacked by day: uncached input / cache read / cache write / output")) {
            val series = listOf(BarSeries(L.t("未缓存输入", "Uncached input"), colors[0]), BarSeries(L.t("缓存读", "Cache read"), colors[2]), BarSeries(L.t("缓存写", "Cache write"), colors[3]), BarSeries(L.t("输出", "Output"), colors[1]))
            StackedBarChart(
                labels = days.map { it.str("day").let { s -> if (s.length >= 10) s.substring(5) else s } },
                series = series,
                values = days.map { listOf(it.long("uncachedInputTokens"), it.long("cacheReadTokens"), it.long("cacheWriteTokens"), it.long("outputTokens")) },
            )
            val req = days.sumOf { it.long("requests") }; val turns = days.sumOf { it.long("turns") }
            Text(L.t("区间内 ${formatNumber(req)} 次请求 · ${formatNumber(turns)} 轮", "${formatNumber(req)} requests · ${formatNumber(turns)} turns in range"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // Token 构成
        if (total > 0) ChartCard(L.t("Token 构成", "Token breakdown"), rangeLabel(range)) {
            DonutChart(listOf(L.t("未缓存输入", "Uncached input") to uncached, L.t("缓存读", "Cache read") to cacheR, L.t("缓存写", "Cache write") to cacheW, L.t("输出", "Output") to out), colors = listOf(colors[0], colors[2], colors[3], colors[1]))
        }

        // 模型排行
        val models = ov.objs("models")
        if (models.isNotEmpty()) ChartCard(L.t("按模型", "By model"), L.t("${models.size} 个模型 · 按计费 tokens 排序", "${models.size} models · sorted by billed tokens")) {
            if (models.size > 1) {
                DonutChart(models.take(6).map { modelName(it) to it.long("billedTokens") } +
                    (if (models.size > 6) listOf(L.t("其他", "Other") to models.drop(6).sumOf { it.long("billedTokens") }) else emptyList()), size = 116)
                Spacer(Modifier.height(10.dp))
            }
            val maxM = models.maxOf { it.long("billedTokens") }
            models.take(12).forEachIndexed { i, m ->
                RankBar(modelName(m), m.long("billedTokens"), maxM, colors[i % colors.size], formatCompact(m.long("billedTokens")),
                    sub = listOfNotNull(m.str("providerName").ifBlank { m.str("provider") }.ifBlank { null }, L.t("${formatNumber(m.long("requests"))} 次请求", "${formatNumber(m.long("requests"))} requests"), L.t("${formatNumber(m.long("turns"))} 轮", "${formatNumber(m.long("turns"))} turns"),
                        m.longOrNull("lastAt")?.takeIf { it > 0 }?.let { L.t("最近 ", "Last ") + formatTime(it) }).joinToString(" · "))
            }
        } else ChartCard(L.t("按模型", "By model"), null) { Text(L.t("这个区间还没有按模型记账的数据", "No per-model data in this range yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        // 会话排行
        val sessions = ov.objs("sessions")
        if (sessions.isNotEmpty()) ChartCard(L.t("用量最多的会话", "Top sessions by usage"), null) {
            val maxS = sessions.maxOf { it.long("billedTokens") }.coerceAtLeast(1)
            sessions.sortedByDescending { it.long("billedTokens") }.take(10).forEach { s ->
                RankBar(s.str("title").ifBlank { s.str("sessionId").take(16) }, s.long("billedTokens"), maxS, colors[1], formatCompact(s.long("billedTokens")),
                    sub = listOfNotNull(L.t("${formatNumber(s.long("turns"))} 轮", "${formatNumber(s.long("turns"))} turns"), s.longOrNull("lastAt")?.takeIf { it > 0 }?.let { formatTime(it) }, s.str("cwd").ifBlank { null }?.substringAfterLast('/')).joinToString(" · "))
            }
        }

        // 上下文构成（最近一次）
        ov.o("composition")?.let { c ->
            val sys = c.long("systemTokens"); val tools = c.long("toolsTokens"); val msg = c.long("messageTokens")
            if (sys + tools + msg > 0) ChartCard(L.t("最近一次请求的上下文构成", "Context breakdown of the latest request"), ov.longOrNull("compositionAt")?.let { formatFullTime(it) }) {
                DonutChart(listOf(L.t("系统提示", "System prompt") to sys, L.t("工具定义", "Tool definitions") to tools, L.t("对话消息", "Messages") to msg), colors = listOf(colors[4], colors[5], colors[0]), centerLabel = L.t("上下文", "Context"), size = 116)
            }
        }

        // 年度热力图
        val heat = ov.objs("heatmap").map { it.str("day") to it.long("tokens") }
        if (heat.isNotEmpty()) ChartCard(L.t("活跃热力图", "Activity heatmap"), L.t("每格一天，颜色越深 token 越多", "One cell per day; darker means more tokens")) { Heatmap(heat) }

        val untracked = ov.long("untrackedBilled"); val history = ov.long("historyBilled")
        if (untracked > 0 || history > 0) Text(listOfNotNull(
            if (untracked > 0) L.t("未归属到日期的用量 ${formatCompact(untracked)}", "Usage not attributed to a date ${formatCompact(untracked)}") else null,
            if (history > 0) L.t("首采前历史 ${formatCompact(history)}", "History before first sample ${formatCompact(history)}") else null).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ov.longOrNull("generatedAt")?.let { Text(L.t("统计时间 ${formatFullTime(it)}", "As of ${formatFullTime(it)}"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
    }
}

private fun modelName(m: JsonObject) = m.str("modelName").ifBlank { m.str("model") }.ifBlank { L.t("未知模型", "Unknown model") }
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
