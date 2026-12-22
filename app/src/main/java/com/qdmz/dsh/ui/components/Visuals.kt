package com.qdmz.dsh.ui.components


import com.qdmz.dsh.ui.L
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 图表配色：Material 3 主色系 + 几种区分度高的辅色。 */
@Composable
fun chartColors(): List<Color> = listOf(
    MaterialTheme.colorScheme.primary,
    MaterialTheme.colorScheme.tertiary,
    Color(0xFF26A69A),
    Color(0xFFFFA726),
    Color(0xFFAB47BC),
    Color(0xFF42A5F5),
    Color(0xFFEF5350),
    Color(0xFF8D6E63),
)

/** 小号统计药丸：粗体数字 + 说明。 */
@Composable
fun StatPill(value: String, label: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(4.dp))
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/** 首字母头像（没有图标的插件 / 模型用）。 */
@Composable
fun PluginAvatar(name: String, size: Int = 40) {
    val colors = chartColors()
    val c = colors[(name.hashCode() and 0x7fffffff) % colors.size]
    Box(Modifier.size(size.dp).background(c.copy(alpha = 0.18f), RoundedCornerShape((size / 4).dp)), contentAlignment = Alignment.Center) {
        Text(name.trimStart('@').firstOrNull()?.uppercase() ?: "?", color = c, fontWeight = FontWeight.Bold, fontSize = (size / 2.4).sp)
    }
}

@Composable
fun IconStat(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(2.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 指标卡：图标 + 大号数值 + 标题 + 可选副标题。 */
@Composable
fun StatCard(title: String, value: String, modifier: Modifier = Modifier, icon: ImageVector? = null, sub: String? = null, accent: Color = MaterialTheme.colorScheme.primary) {
    DshCard(modifier) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Box(Modifier.size(30.dp).background(accent.copy(alpha = 0.14f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(17.dp), tint = accent)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 图例一项。 */
@Composable
fun LegendItem(color: Color, label: String, value: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) { Spacer(Modifier.width(6.dp)); Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium) }
    }
}

class BarSeries(val label: String, val color: Color)

/**
 * 堆叠柱状图：每根柱是一天（或一个桶），由若干系列叠起来。点按柱子显示当天明细。
 * values[i][s] = 第 i 根柱第 s 个系列的值。
 */
@Composable
fun StackedBarChart(
    labels: List<String>, series: List<BarSeries>, values: List<List<Long>>,
    modifier: Modifier = Modifier, height: Int = 180, valueFormat: (Long) -> String = { formatCompact(it) },
) {
    var selected by remember(labels) { mutableIntStateOf(-1) }
    val progress by animateFloatAsState(1f, tween(600), label = "bars")
    val totals = values.map { it.sum() }
    val max = (totals.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(20.dp)) {
            val i = selected
            if (i in labels.indices) Text(L.t("${labels[i]} · 合计 ${valueFormat(totals[i])}  ", "${labels[i]} · total ${valueFormat(totals[i])}  ") + series.indices.filter { values[i][it] > 0 }.joinToString("  ") { "${series[it].label} ${valueFormat(values[i][it])}" },
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(L.t("峰值 ${valueFormat(max)} · 点按柱子看明细", "Peak ${valueFormat(max)} · tap a bar for details"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(height.dp).pointerInput(labels) {
            detectTapGestures { o ->
                val n = labels.size
                if (n > 0) { val idx = (o.x / (size.width / n)).toInt().coerceIn(0, n - 1); selected = if (selected == idx) -1 else idx }
            }
        }) {
            val n = labels.size
            if (n == 0) return@Canvas
            for (g in 1..3) {
                val y = size.height * (1 - g / 3f)
                drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            }
            val slot = size.width / n
            val bw = (slot * 0.62f).coerceAtMost(48.dp.toPx())
            for (i in 0 until n) {
                val x = i * slot + (slot - bw) / 2
                if (i == selected) drawRect(highlight, Offset(i * slot, 0f), Size(slot, size.height))
                var top = size.height
                values[i].forEachIndexed { s, v ->
                    if (v <= 0) return@forEachIndexed
                    val h = size.height * (v.toFloat() / max) * progress
                    top -= h
                    drawRect(series[s].color, Offset(x, top), Size(bw, h))
                }
            }
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.5f)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val step = if (labels.size > 10) (labels.size + 5) / 6 else 1
            labels.forEachIndexed { i, l ->
                Text(if (i % step == 0) l else "", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, maxLines = 1,
                    color = if (i == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            series.forEach { s -> LegendItem(s.color, s.label) }
        }
    }
}

/** 环形图：中心显示合计，右侧图例带百分比。 */
@Composable
fun DonutChart(
    slices: List<Pair<String, Long>>, modifier: Modifier = Modifier, colors: List<Color> = chartColors(),
    centerLabel: String = L.t("合计", "Total"), valueFormat: (Long) -> String = { formatCompact(it) }, size: Int = 132,
) {
    val total = slices.sumOf { it.second }.coerceAtLeast(0L)
    val progress by animateFloatAsState(1f, tween(700), label = "donut")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = this.size.minDimension * 0.16f
                val d = this.size.minDimension - stroke
                val tl = Offset((this.size.width - d) / 2, (this.size.height - d) / 2)
                drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                if (total > 0) {
                    var start = -90f
                    slices.forEachIndexed { i, (_, v) ->
                        if (v <= 0) return@forEachIndexed
                        val sweep = 360f * v / total * progress
                        drawArc(colors[i % colors.size], start, (sweep - 1.2f).coerceAtLeast(0.5f), false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Butt))
                        start += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(valueFormat(total), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(centerLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            slices.forEachIndexed { i, (label, v) ->
                val pct = if (total > 0) v * 100.0 / total else 0.0
                LegendItem(colors[i % colors.size], label, "${valueFormat(v)} · ${String.format(java.util.Locale.US, "%.1f%%", pct)}")
            }
        }
    }
}

/** 横向占比条（排行榜用）。 */
@Composable
fun RankBar(label: String, value: Long, max: Long, color: Color, trailing: String, sub: String? = null) {
    val frac by animateFloatAsState(if (max > 0) (value.toFloat() / max).coerceIn(0f, 1f) else 0f, tween(600), label = "rank")
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(trailing, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(color, RoundedCornerShape(4.dp)))
        }
        if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 一年热力图（GitHub 风格）：按周排列，颜色深浅表示 token 量。days = 按日期升序的 (日期, 值)。 */
@Composable
fun Heatmap(days: List<Pair<String, Long>>, modifier: Modifier = Modifier, weeks: Int = 26) {
    val base = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val ring = MaterialTheme.colorScheme.onSurface // 深色模式下选中框也要看得见（v1.1.3，原为固定黑色）
    val shown = days.takeLast(weeks * 7)
    val max = (shown.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    var selected by remember(days) { mutableIntStateOf(-1) }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(weeks / 7f).pointerInput(shown) {
            detectTapGestures { o ->
                val cell = size.width / weeks.toFloat()
                val col = (o.x / cell).toInt(); val row = (o.y / cell).toInt()
                val idx = col * 7 + row
                selected = if (idx in shown.indices) idx else -1
            }
        }) {
            val cell = size.width / weeks
            val gap = cell * 0.18f
            shown.forEachIndexed { i, (_, v) ->
                val col = i / 7; val row = i % 7
                val c = if (v <= 0) empty else base.copy(alpha = 0.25f + 0.75f * (v.toFloat() / max))
                drawRoundRect(c, Offset(col * cell + gap / 2, row * cell + gap / 2), Size(cell - gap, cell - gap), CornerRadius(cell * 0.2f))
                if (i == selected) drawRoundRect(ring.copy(alpha = 0.7f), Offset(col * cell + gap / 2, row * cell + gap / 2), Size(cell - gap, cell - gap), CornerRadius(cell * 0.2f), style = Stroke(2f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val s = selected
            Text(if (s in shown.indices) "${shown[s].first} · ${formatCompact(shown[s].second)} tokens" else L.t("近 $weeks 周 · 点按格子看当天", "Last $weeks weeks · tap a cell for that day"),
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(L.t("少 ", "Less "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(0f, 0.3f, 0.55f, 0.8f, 1f).forEach { a ->
                Box(Modifier.padding(horizontal = 1.dp).size(9.dp).background(if (a == 0f) empty else base.copy(alpha = 0.25f + 0.75f * a), RoundedCornerShape(2.dp)))
            }
            Text(L.t(" 多", " More"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
