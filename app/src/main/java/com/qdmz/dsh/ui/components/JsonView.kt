package com.qdmz.dsh.ui.components


import com.qdmz.dsh.ui.L
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import java.text.DecimalFormat
import java.util.Locale

/* ── 数值格式化：给最终用户看的数字一律带分组 / 单位 ── */

fun formatNumber(n: Number): String = when (n) {
    is Double, is Float -> if (n.toDouble() % 1.0 == 0.0 && kotlin.math.abs(n.toDouble()) < 1e15) DecimalFormat("#,##0").format(n.toLong()) else DecimalFormat("#,##0.##").format(n.toDouble())
    else -> DecimalFormat("#,##0").format(n.toLong())
}

/** token 等大数：1,234 / 12.3K / 4.56M / 1.2B。 */
fun formatCompact(n: Long): String {
    val a = kotlin.math.abs(n)
    return when {
        a < 10_000 -> formatNumber(n)
        a < 1_000_000 -> String.format(Locale.US, "%.1fK", n / 1e3)
        a < 1_000_000_000 -> String.format(Locale.US, "%.2fM", n / 1e6)
        else -> String.format(Locale.US, "%.2fB", n / 1e9)
    }
}

/** 毫秒时长：850 ms / 12.3 s / 4 分 12 秒 / 3 小时 5 分。 */
fun formatDuration(ms: Long): String = when {
    ms < 1000 -> "$ms ms"
    ms < 60_000 -> String.format(Locale.US, L.t("%.1f 秒", "%.1f s"), ms / 1000.0)
    ms < 3_600_000 -> L.t("${ms / 60_000} 分 ${(ms / 1000) % 60} 秒", "${ms / 60_000} min ${(ms / 1000) % 60} s")
    else -> L.t("${ms / 3_600_000} 小时 ${(ms / 60_000) % 60} 分", "${ms / 3_600_000} h ${(ms / 60_000) % 60} min")
}

private val TIME_KEY = Regex("(?i)(at|time|ts|timestamp|date|expires|since|until)$")
private val DURATION_KEY = Regex("(?i)(ms|millis|durationms|latencyms|elapsedms)$")
private val BYTES_KEY = Regex("(?i)(bytes|size|filesize)$")

/** 按字段名猜一个叶子值的友好显示（时间戳 → 日期、毫秒 → 时长、字节 → KB/MB），认不出就给分组数字。 */
fun friendlyLeaf(key: String?, p: JsonPrimitive): String? {
    if (p.isString) return null
    val k = key ?: ""
    val l = p.longOrNull
    if (l != null) {
        if (TIME_KEY.containsMatchIn(k) && l in 946_684_800_000L..4_102_444_800_000L) return formatFullTime(l)
        if (TIME_KEY.containsMatchIn(k) && l in 946_684_800L..4_102_444_800L) return formatFullTime(l * 1000)
        if (DURATION_KEY.containsMatchIn(k) && l >= 0) return formatDuration(l)
        if (BYTES_KEY.containsMatchIn(k) && l >= 1024) return formatBytes(l)
        if (kotlin.math.abs(l) >= 10_000) return formatNumber(l)
        return null
    }
    val d = p.doubleOrNull ?: return null
    return if (kotlin.math.abs(d) >= 10_000) formatNumber(d) else null
}

/* ── JSON 配色（亮 / 暗各一套，接近常见编辑器主题） ── */

class JsonPalette(val key: Color, val string: Color, val number: Color, val bool: Color, val nul: Color, val punct: Color)

@Composable
fun jsonPalette(): JsonPalette {
    val dark = MaterialTheme.colorScheme.background.let { (it.red + it.green + it.blue) / 3f < 0.5f }
    return if (dark) JsonPalette(Color(0xFF9CDCFE), Color(0xFFCE9178), Color(0xFFB5CEA8), Color(0xFF569CD6), Color(0xFFC586C0), Color(0xFF9DA5B4))
    else JsonPalette(Color(0xFF0451A5), Color(0xFFA31515), Color(0xFF098658), Color(0xFF0000FF), Color(0xFF795E26), Color(0xFF6A737D))
}

/** 带缩进与语法高亮的 JSON 文本。 */
fun highlightJson(el: JsonElement, pal: JsonPalette, maxChars: Int = 400_000): AnnotatedString = buildAnnotatedString {
    fun ind(n: Int) = append("  ".repeat(n))
    fun str(s: String) = buildString {
        append('"')
        s.forEach { c ->
            when (c) {
                '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
            }
        }
        append('"')
    }
    fun walk(e: JsonElement, depth: Int) {
        if (length > maxChars) return
        when (e) {
            is JsonObject -> {
                if (e.isEmpty()) { withStyle(SpanStyle(color = pal.punct)) { append("{}") }; return }
                withStyle(SpanStyle(color = pal.punct)) { append("{\n") }
                var i = 0
                e.forEach { (k, v) ->
                    ind(depth + 1)
                    withStyle(SpanStyle(color = pal.key)) { append(str(k)) }
                    withStyle(SpanStyle(color = pal.punct)) { append(": ") }
                    walk(v, depth + 1)
                    if (++i < e.size) withStyle(SpanStyle(color = pal.punct)) { append(",") }
                    append("\n")
                }
                ind(depth); withStyle(SpanStyle(color = pal.punct)) { append("}") }
            }
            is JsonArray -> {
                if (e.isEmpty()) { withStyle(SpanStyle(color = pal.punct)) { append("[]") }; return }
                withStyle(SpanStyle(color = pal.punct)) { append("[\n") }
                e.forEachIndexed { i, v ->
                    ind(depth + 1); walk(v, depth + 1)
                    if (i < e.size - 1) withStyle(SpanStyle(color = pal.punct)) { append(",") }
                    append("\n")
                }
                ind(depth); withStyle(SpanStyle(color = pal.punct)) { append("]") }
            }
            JsonNull -> withStyle(SpanStyle(color = pal.nul)) { append("null") }
            is JsonPrimitive -> when {
                e.isString -> withStyle(SpanStyle(color = pal.string)) { append(str(e.content)) }
                e.booleanOrNull != null -> withStyle(SpanStyle(color = pal.bool, fontWeight = FontWeight.Medium)) { append(e.content) }
                else -> withStyle(SpanStyle(color = pal.number)) { append(e.content) }
            }
        }
    }
    walk(el, 0)
    if (length > maxChars) append(L.t("\n… 已截断（内容过长）", "\n… truncated (too long)"))
}

fun prettyJson(el: JsonElement): String = Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(JsonElement.serializer(), el)

/** 原文视图：等宽、语法高亮、可横向滚动、可选中复制。 */
@Composable
fun JsonCodeView(el: JsonElement, modifier: Modifier = Modifier) {
    val pal = jsonPalette()
    val text = remember(el, pal) { highlightJson(el, pal) }
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp)) {
        SelectionContainer {
            Text(text, Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, softWrap = false)
        }
    }
}

/**
 * 树形视图：对象 / 数组可折叠（显示子项数），叶子按类型着色，并按字段名把时间戳、时长、字节、大数换成友好写法
 * （原值在旁边灰字保留）。大数组每次只摆 50 项，避免一次画几千行。
 */
@Composable
fun JsonTree(el: JsonElement?, name: String? = null, depth: Int = 0, startExpanded: Boolean = depth < 1) {
    val pal = jsonPalette()
    var open by remember { mutableStateOf(startExpanded) }
    val pad = Modifier.padding(start = (14 * depth).dp + 4.dp, end = 8.dp)
    when (el) {
        is JsonObject, is JsonArray -> {
            val size = if (el is JsonObject) el.size else (el as JsonArray).size
            Row(pad.fillMaxWidth().clip6().clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (open) Icons.Default.ExpandMore else Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (name != null) Text(name, style = MaterialTheme.typography.bodySmall, color = pal.key, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(6.dp))
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(4.dp)) {
                    Text(if (el is JsonObject) L.t("{ $size 项 }", "{ $size keys }") else L.t("[ $size 条 ]", "[ $size items ]"), Modifier.padding(horizontal = 5.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!open) {
                    Spacer(Modifier.width(6.dp))
                    Text(previewOf(el), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (open) {
                if (el is JsonObject) el.forEach { (k, v) -> JsonTree(v, k, depth + 1) }
                else {
                    val arr = el as JsonArray
                    var shown by remember { mutableIntStateOf(50) }
                    arr.take(shown).forEachIndexed { i, v -> JsonTree(v, "#$i", depth + 1) }
                    if (arr.size > shown) TextButton(onClick = { shown += 100 }, Modifier.padding(start = (14 * (depth + 1)).dp)) { Text(L.t("再显示 ${minOf(100, arr.size - shown)} 条（共 ${arr.size}）", "Show ${minOf(100, arr.size - shown)} more (${arr.size} total)")) }
                }
            }
        }
        else -> Row(pad.fillMaxWidth().padding(start = 18.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
            if (name != null) Text(L.t("$name：", "$name: "), style = MaterialTheme.typography.bodySmall, color = pal.key)
            SelectionContainer(Modifier.weight(1f, fill = false)) {
                val p = el as? JsonPrimitive
                when {
                    el == null || el is JsonNull -> Text("null", style = MaterialTheme.typography.bodySmall, color = pal.nul, fontFamily = FontFamily.Monospace)
                    p != null && p.isString -> Text(p.content, style = MaterialTheme.typography.bodySmall, color = pal.string)
                    p?.booleanOrNull != null -> StatusChip(if (p.boolean) L.t("是 · true", "Yes · true") else L.t("否 · false", "No · false"), ok = if (p.boolean) true else null)
                    p != null -> {
                        val f = friendlyLeaf(name, p)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f ?: p.content, style = MaterialTheme.typography.bodySmall, color = pal.number, fontFamily = FontFamily.Monospace)
                            if (f != null) Text("  ${p.content}", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}

private fun previewOf(el: JsonElement): String = when (el) {
    is JsonObject -> el.entries.take(3).joinToString(", ") { (k, v) -> "$k: " + ((v as? JsonPrimitive)?.content?.take(24) ?: if (v is JsonObject) "{…}" else "[…]") }
    is JsonArray -> ""
    else -> ""
}

private fun Modifier.clip6() = this.then(Modifier.background(Color.Transparent, RoundedCornerShape(6.dp)))
