package com.qdmz.dsh.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.ui.theme.DshBg
import kotlin.math.cos
import kotlin.math.sin

/*
 * v1.0.13 视觉组件：胶囊 chip / 行尾 pill 下拉 / 二选一大卡 / 全宽 56dp 主按钮 / 大圆角输入卡 / 页底说明 / Agent 图标 / 六边形插画。
 */

/** 全宽大胶囊主按钮，高 56dp；禁用时灰 #C9CED8。 */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, icon: ImageVector? = null) {
    val dark = DshBg.isDark()
    Button(onClick = onClick, enabled = enabled && !busy, modifier = modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(disabledContainerColor = if (dark) DshBg.disabledButtonDark else DshBg.disabledButton,
            disabledContentColor = if (dark) Color(0xFF8A90A0) else Color(0xFF8A90A0))) {
        if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(10.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** 页底说明：小号灰字居中。 */
@Composable
fun FooterNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

/** 大圆角 24dp 白卡输入框（占位灰字）。 */
@Composable
fun InputCard(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, minHeight: Int = 120, singleLine: Boolean = false, mono: Boolean = false) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(24.dp), modifier = modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))) {
        Box(Modifier.heightIn(min = minHeight.dp).padding(horizontal = 20.dp, vertical = 18.dp)) {
            BasicTextField(value, onValue, singleLine = singleLine, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, fontFamily = if (mono) FontFamily.Monospace else null),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner -> if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline); inner() })
        }
    }
}

/** 胶囊 chip：浅蓝灰底 #D9DFEC、左侧圆形图标；选中加深 + 靛蓝字 + 勾。 */
@Composable
fun PillChip(text: String, selected: Boolean, onClick: () -> Unit, leading: (@Composable () -> Unit)? = null, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val bg = when { !enabled -> cs.surfaceContainerHigh.copy(alpha = 0.6f); selected -> cs.primaryContainer; else -> cs.secondaryContainer }
    val fg = when { !enabled -> cs.outline; selected -> cs.primary; else -> cs.onSecondaryContainer }
    Surface(color = bg, shape = RoundedCornerShape(50), modifier = Modifier.clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick),
        border = if (selected) BorderStroke(1.5.dp, DshBg.selectedBorder) else null) {
        Row(Modifier.padding(start = if (leading != null) 6.dp else 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { Box(Modifier.size(30.dp).background(cs.surfaceContainerLowest.copy(alpha = 0.85f), CircleShape), contentAlignment = Alignment.Center) { leading() }; Spacer(Modifier.width(8.dp)) }
            Text(text, color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            if (selected) { Spacer(Modifier.width(6.dp)); Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = fg) }
        }
    }
}

/** 行尾下拉 pill：图标 + 文字 + 上下箭头，点开 DropdownMenu。options = (值, 文字, 图标)。 */
@Composable
fun PillDropdown(value: String, options: List<Triple<String, String, ImageVector>>, onPick: (String) -> Unit, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val cur = options.firstOrNull { it.first == value } ?: options.first()
    val cs = MaterialTheme.colorScheme
    val active = value == options.first().first
    Box {
        Surface(color = if (active) cs.primaryContainer else cs.surfaceContainerHigh, shape = RoundedCornerShape(50),
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(enabled = enabled) { open = true }) {
            Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(cur.third, null, Modifier.size(16.dp), tint = if (active) cs.primary else cs.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(cur.second, style = MaterialTheme.typography.labelLarge, color = if (active) cs.primary else cs.onSurface)
                Icon(Icons.Default.UnfoldMore, null, Modifier.size(16.dp), tint = cs.outline)
            }
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label, ic) ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(ic, null) }, trailingIcon = if (v == value) ({ Icon(Icons.Default.Check, null) }) else null,
                    onClick = { open = false; onPick(v) })
            }
        }
    }
}

/** 二选一大卡：插图 + 粗体标题 + 灰色副标题；选中 浅靛蓝底 #DCE2F5 + 1.5dp 靛蓝描边、标题靛蓝。 */
@Composable
fun ChoiceCard(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, art: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = if (selected) cs.primaryContainer else cs.surfaceContainerLowest, shape = RoundedCornerShape(24.dp),
        border = if (selected) BorderStroke(1.5.dp, DshBg.selectedBorder) else BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick)) {
        Column(Modifier.padding(18.dp)) {
            Box(Modifier.height(64.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { art() }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (selected) cs.primary else cs.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2)
        }
    }
}

private fun DrawScope.hexagon(c: Offset, r: Float, fill: Color?, stroke: Color?) {
    val p = Path()
    for (i in 0 until 6) {
        val a = Math.toRadians((60.0 * i) - 30.0)
        val x = c.x + r * cos(a).toFloat(); val y = c.y + r * sin(a).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    if (fill != null) drawPath(p, fill)
    if (stroke != null) drawPath(p, stroke, style = Stroke(1.6.dp.toPx()))
}

/** 「分工做」插图：一个大六边形分出三条线到三个小六边形。highlight=选中时用琥珀实色。 */
@Composable
fun SplitArt(highlight: Boolean) {
    val amber = DshBg.amber
    val soft = Color(0xFFE9CFA0)
    val line = if (highlight) amber else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    Canvas(Modifier.size(width = 150.dp, height = 64.dp)) {
        val h = size.height
        val big = Offset(h * 0.38f, h * 0.5f)
        hexagon(big, h * 0.3f, if (highlight) amber else soft, if (highlight) null else amber.copy(alpha = 0.5f))
        val smalls = listOf(Offset(size.width * 0.8f, h * 0.16f), Offset(size.width * 0.92f, h * 0.5f), Offset(size.width * 0.8f, h * 0.84f))
        smalls.forEach { s ->
            drawLine(line, Offset(big.x + h * 0.34f, big.y), Offset(s.x - h * 0.2f, s.y), 1.6.dp.toPx(), cap = StrokeCap.Round)
            hexagon(s, h * 0.15f, if (highlight) amber else Color.White.copy(alpha = 0.9f), if (highlight) null else line)
        }
    }
}

/** 「各想各的」插图：三个小六边形各连一条线汇到一个大六边形。 */
@Composable
fun ParallelArt(highlight: Boolean) {
    val amber = DshBg.amber
    val line = if (highlight) amber else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val fillSmall = if (highlight) amber else Color(0xFFE9CFA0)
    Canvas(Modifier.size(width = 150.dp, height = 64.dp)) {
        val h = size.height
        val smalls = listOf(Offset(h * 0.2f, h * 0.17f), Offset(h * 0.48f, h * 0.5f), Offset(h * 0.2f, h * 0.83f))
        val big = Offset(size.width * 0.78f, h * 0.5f)
        smalls.forEach { s ->
            drawLine(line, Offset(s.x + h * 0.16f, s.y), Offset(big.x - h * 0.33f, big.y + (s.y - big.y) * 0.25f), 1.8.dp.toPx(), cap = StrokeCap.Round)
            hexagon(s, h * 0.15f, fillSmall, null)
        }
        hexagon(big, h * 0.3f, if (highlight) amber else Color(0xFFE9CFA0), if (highlight) null else amber.copy(alpha = 0.5f))
    }
}

/** Agent 图标：按内置 id 给一个有辨识度的小徽标（非官方 logo），自定义 CLI / HTTP 用通用图标。 */
@Composable
fun AgentIcon(id: String, type: String = "cli", size: Int = 36) {
    val s = size.dp
    val shape = RoundedCornerShape((size * 0.3f).dp)
    when (id) {
        "claude" -> Box(Modifier.size(s).background(Color(0xFFD97757), shape), contentAlignment = Alignment.Center) { Text("✳", color = Color.White, fontSize = (size * 0.5f).sp, fontWeight = FontWeight.Bold) }
        "codex" -> Box(Modifier.size(s).background(Brush.linearGradient(listOf(Color(0xFF8EA2FF), Color(0xFF4A5BD4))), CircleShape), contentAlignment = Alignment.Center) { Text(">_", color = Color.White, fontSize = (size * 0.34f).sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace) }
        "gemini" -> Canvas(Modifier.size(s)) {
            val c = center; val r = this.size.minDimension * 0.42f
            val p = Path().apply { moveTo(c.x, c.y - r); quadraticTo(c.x, c.y, c.x + r, c.y); quadraticTo(c.x, c.y, c.x, c.y + r); quadraticTo(c.x, c.y, c.x - r, c.y); quadraticTo(c.x, c.y, c.x, c.y - r); close() }
            drawPath(p, Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF9B72CB), Color(0xFFD96570)), Offset(0f, 0f), Offset(this.size.width, this.size.height)))
        }
        "qwen" -> Box(Modifier.size(s).background(Color(0xFF615CED), shape), contentAlignment = Alignment.Center) { Text("Q", color = Color.White, fontSize = (size * 0.48f).sp, fontWeight = FontWeight.Black) }
        "opencode" -> Box(Modifier.size(s).background(MaterialTheme.colorScheme.surfaceContainerLowest, shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape), contentAlignment = Alignment.Center) {
            Box(Modifier.size((size * 0.5f).dp).border((size * 0.12f).dp, MaterialTheme.colorScheme.onSurface))
        }
        "pi" -> Box(Modifier.size(s).background(MaterialTheme.colorScheme.onSurface, shape), contentAlignment = Alignment.Center) { Text("π", color = MaterialTheme.colorScheme.surface, fontSize = (size * 0.55f).sp, fontWeight = FontWeight.Bold) }
        "dsh" -> Box(Modifier.size(s).background(Color(0xFF4D6BFE).copy(alpha = 0.16f), shape), contentAlignment = Alignment.Center) { Icon(Icons.Default.Hub, null, Modifier.size((size * 0.6f).dp), tint = Color(0xFF4D6BFE)) }
        else -> Box(Modifier.size(s).background(MaterialTheme.colorScheme.secondaryContainer, shape), contentAlignment = Alignment.Center) {
            Icon(if (type == "openai") Icons.Default.AutoAwesome else Icons.Default.Terminal, null, Modifier.size((size * 0.55f).dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 分组卡里的一行：左图标 + 标题/副标题 + 右侧内容；行间分隔线左缩进对齐文字。 */
@Composable
fun GroupRow(title: String, subtitle: String? = null, leading: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}
