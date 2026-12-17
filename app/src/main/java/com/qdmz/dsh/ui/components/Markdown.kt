package com.qdmz.dsh.ui.components


import com.qdmz.dsh.ui.L
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 轻量 Markdown：标题、段落、粗体/斜体/删除线/行内代码/链接、代码块（带高亮）、引用、列表、任务、表格、分隔线。 */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Para(val text: String) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Item(val ordered: Boolean, val marker: String, val indent: Int, val text: String, val checked: Boolean?) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

object MarkdownParser {
    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val ulItem = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val olItem = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
    private val task = Regex("^\\[( |x|X)]\\s+(.*)$")
    private val rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val tableSep = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

    fun parse(src: String): List<MdBlock> {
        val lines = src.replace("\r\n", "\n").split("\n")
        val out = mutableListOf<MdBlock>()
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += MdBlock.Para(para.toString().trim()); para.setLength(0) }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flush()
                val fence = trimmed.take(3)
                val lang = trimmed.drop(3).trim()
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith(fence)) { sb.append(lines[i]).append('\n'); i++ }
                out += MdBlock.Code(lang, sb.toString().trimEnd('\n'))
                i++; continue
            }
            if (line.isBlank()) { flush(); i++; continue }
            val h = heading.matchEntire(trimmed)
            if (h != null) { flush(); out += MdBlock.Heading(h.groupValues[1].length, h.groupValues[2].trimEnd('#', ' ')); i++; continue }
            if (rule.matches(line)) { flush(); out += MdBlock.Rule; i++; continue }
            if (trimmed.startsWith(">")) {
                flush()
                val sb = StringBuilder()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) { sb.append(lines[i].trimStart().removePrefix(">").removePrefix(" ")).append('\n'); i++ }
                out += MdBlock.Quote(sb.toString().trim())
                continue
            }
            if (trimmed.startsWith("|") && i + 1 < lines.size && tableSep.matches(lines[i + 1])) {
                flush()
                val header = cells(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trimStart().startsWith("|")) { rows += cells(lines[i].trim()); i++ }
                out += MdBlock.Table(header, rows)
                continue
            }
            val ul = ulItem.matchEntire(line)
            val ol = olItem.matchEntire(line)
            if (ul != null || ol != null) {
                flush()
                val indent = ((ul?.groupValues?.get(1) ?: ol!!.groupValues[1]).length / 2).coerceAtMost(4)
                var text = ul?.groupValues?.get(2) ?: ol!!.groupValues[3]
                var checked: Boolean? = null
                task.matchEntire(text)?.let { checked = it.groupValues[1] != " "; text = it.groupValues[2] }
                out += MdBlock.Item(ol != null, if (ol != null) ol.groupValues[2] + "." else "•", indent, text, checked)
                i++; continue
            }
            if (para.isNotEmpty()) para.append('\n')
            para.append(line)
            i++
        }
        flush()
        return out
    }

    private fun cells(row: String): List<String> = row.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

    /** 行内语法 → AnnotatedString。 */
    fun inline(text: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 13.sp)) { append(text.substring(i + 1, end)) }
                        i = end + 1
                    } else { append(c); i++ }
                }
                text.startsWith("**", i) || text.startsWith("__", i) -> {
                    val mark = text.substring(i, i + 2)
                    val end = text.indexOf(mark, i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inline(text.substring(i + 2, end), codeBg, linkColor)) }
                        i = end + 2
                    } else { append(mark); i += 2 }
                }
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(inline(text.substring(i + 2, end), codeBg, linkColor)) }
                        i = end + 2
                    } else { append("~~"); i += 2 }
                }
                (c == '*' || c == '_') && i + 1 < n && text[i + 1] != ' ' && (i == 0 || !text[i - 1].isLetterOrDigit()) -> {
                    val end = text.indexOf(c, i + 1)
                    if (end > i + 1 && text[end - 1] != ' ') {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inline(text.substring(i + 1, end), codeBg, linkColor)) }
                        i = end + 1
                    } else { append(c); i++ }
                }
                c == '[' -> {
                    val close = text.indexOf("](", i)
                    val end = if (close > 0) text.indexOf(')', close + 2) else -1
                    if (close > i && end > close) {
                        val label = text.substring(i + 1, close)
                        val url = text.substring(close + 2, end)
                        withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(label) }
                        i = end + 1
                    } else { append(c); i++ }
                }
                text.startsWith("http://", i) || text.startsWith("https://", i) -> {
                    var end = i
                    while (end < n && !text[end].isWhitespace() && text[end] !in "）)」>，。、\"'") end++
                    val url = text.substring(i, end)
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(url) }
                    i = end
                }
                else -> { append(c); i++ }
            }
        }
    }
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val blocks = remember(text) { MarkdownParser.parse(text) }
    val codeBg = com.qdmz.dsh.ui.theme.DshColors.semantic.codeHeader
    val link = MaterialTheme.colorScheme.primary
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Heading -> Text(MarkdownParser.inline(b.text, codeBg, link), color = color, style = when (b.level) {
                    1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall
                }, fontWeight = FontWeight.SemiBold)
                is MdBlock.Para -> SelectionContainer { Text(MarkdownParser.inline(b.text, codeBg, link), color = color, style = MaterialTheme.typography.bodyMedium) }
                is MdBlock.Code -> CodeBlock(b.code, b.lang)
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Spacer(Modifier.width(8.dp))
                    MarkdownText(b.text, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is MdBlock.Item -> Row(Modifier.padding(start = (16 * b.indent).dp)) {
                    Text(when (b.checked) { true -> "☑"; false -> "☐"; null -> b.marker }, color = color, modifier = Modifier.width(if (b.ordered) 24.dp else 16.dp))
                    SelectionContainer { Text(MarkdownParser.inline(b.text, codeBg, link), color = color, style = MaterialTheme.typography.bodyMedium) }
                }
                is MdBlock.Table -> MdTable(b, codeBg, link)
                MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun MdTable(t: MdBlock.Table, codeBg: Color, link: Color) {
    val cols = maxOf(t.header.size, t.rows.maxOfOrNull { it.size } ?: 0)
    Column(Modifier.horizontalScroll(rememberScrollState()).background(codeBg.copy(alpha = 0.4f), RoundedCornerShape(6.dp))) {
        listOf(t.header).plus(t.rows).forEachIndexed { ri, row ->
            Row {
                for (ci in 0 until cols) {
                    Text(MarkdownParser.inline(row.getOrElse(ci) { "" }, codeBg, link),
                        modifier = Modifier.widthIn(min = 64.dp, max = 240.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall, fontWeight = if (ri == 0) FontWeight.Bold else null)
                }
            }
            if (ri == 0) HorizontalDivider()
        }
    }
}

@Composable
fun CodeBlock(code: String, lang: String = "", maxLines: Int = Int.MAX_VALUE) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val highlighted = remember(code, lang, dark) { Highlighter.highlight(code, lang, dark) }
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    Surface(color = sem.codeBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Column {
            Row(Modifier.fillMaxWidth().background(sem.codeHeader).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Code, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(lang.ifBlank { "code" }, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { clip.setText(AnnotatedString(code)); toast(ctx, L.t("已复制", "Copied")) }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) {
                    Icon(Icons.Default.ContentCopy, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("复制", "Copy"), style = MaterialTheme.typography.labelMedium)
                }
            }
            SelectionContainer {
                Text(highlighted, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 18.sp, maxLines = maxLines, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
