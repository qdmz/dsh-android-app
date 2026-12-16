package com.qdmz.dsh.ui.components


import com.qdmz.dsh.ui.L
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.ui.theme.DshColors

data class DiffLine(val kind: Char, val text: String) // '+', '-', ' ', '@'

object LineDiff {
    /** 行级 LCS diff（超大文件退化为整段替换），输出带 3 行上下文的分段。 */
    fun diff(oldText: String?, newText: String?, context: Int = 3): List<DiffLine> {
        val a = oldText?.split("\n") ?: emptyList()
        val b = newText?.split("\n") ?: emptyList()
        if (a.size.toLong() * b.size > 4_000_000L) return a.map { DiffLine('-', it) } + b.map { DiffLine('+', it) }
        val n = a.size; val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val all = ArrayList<DiffLine>()
        var i = 0; var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { all += DiffLine(' ', a[i]); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { all += DiffLine('-', a[i]); i++ }
                else -> { all += DiffLine('+', b[j]); j++ }
            }
        }
        while (i < n) all += DiffLine('-', a[i++])
        while (j < m) all += DiffLine('+', b[j++])
        // 折叠远离改动的上下文
        val keep = BooleanArray(all.size)
        all.forEachIndexed { k, l -> if (l.kind != ' ') for (x in maxOf(0, k - context)..minOf(all.size - 1, k + context)) keep[x] = true }
        val out = ArrayList<DiffLine>()
        var skipped = 0
        all.forEachIndexed { k, l ->
            if (keep[k]) {
                if (skipped > 0) { out += DiffLine('@', L.t("⋯ 省略 $skipped 行未改动", "⋯ $skipped unchanged lines hidden")); skipped = 0 }
                out += l
            } else skipped++
        }
        if (skipped > 0 && out.isNotEmpty()) out += DiffLine('@', L.t("⋯ 省略 $skipped 行未改动", "⋯ $skipped unchanged lines hidden"))
        return out
    }
}

@Composable
fun DiffLines(lines: List<DiffLine>, maxLines: Int = 2000) {
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        lines.take(maxLines).forEach { l ->
            val bg = when (l.kind) { '+' -> DshColors.addBg; '-' -> DshColors.delBg; '@' -> MaterialTheme.colorScheme.surfaceVariant; else -> androidx.compose.ui.graphics.Color.Transparent }
            val fg = when (l.kind) { '+' -> DshColors.add; '-' -> DshColors.del; '@' -> MaterialTheme.colorScheme.onSurfaceVariant; else -> MaterialTheme.colorScheme.onSurface }
            Text(
                (if (l.kind == '@') "" else "${l.kind} ") + l.text,
                modifier = Modifier.background(bg).padding(horizontal = 6.dp).defaultMinSize(minWidth = 600.dp),
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = fg, softWrap = false,
            )
        }
        if (lines.size > maxLines) Text(L.t("…还有 ${lines.size - maxLines} 行", "…${lines.size - maxLines} more lines"), fontSize = 12.sp)
    }
}

@Composable
fun TextDiff(oldText: String?, newText: String?) {
    val lines = remember(oldText, newText) { LineDiff.diff(oldText, newText) }
    DiffLines(lines)
}
