package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.ui.L
import java.util.Locale

/**
 * 首次启动语言选择（v1.1.14）：未配对且从未选过语言时，在新手引导之前显示。
 * 页面本身双语呈现，默认高亮跟随系统语言的选项；选定后持久化（L.set），
 * 之后可在 设置 → 语言 里切换（跟随系统 / 中文 / English）。
 */
@Composable
fun LanguagePickerScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val systemZh = Locale.getDefault().language.startsWith("zh")
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Translate, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(20.dp))
        Text("选择语言", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Choose your language", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(
            "之后可在「设置 → 语言」里修改\nYou can change this later in Settings → Language",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        LangOption("简体中文", "Chinese (Simplified)", highlighted = systemZh) { L.set(ctx, "zh"); onDone() }
        Spacer(Modifier.height(12.dp))
        LangOption("English", "英文", highlighted = !systemZh) { L.set(ctx, "en"); onDone() }
        Spacer(Modifier.height(20.dp))
        TextButton(onClick = { L.set(ctx, "system"); onDone() }) {
            Text("跟随系统 / Follow system")
        }
    }
}

@Composable
private fun LangOption(title: String, subtitle: String, highlighted: Boolean, onClick: () -> Unit) {
    val colors = if (highlighted) ButtonDefaults.buttonColors()
        else ButtonDefaults.outlinedButtonColors()
    if (highlighted) {
        Button(onClick, Modifier.fillMaxWidth().height(64.dp), shape = RoundedCornerShape(16.dp), colors = colors) {
            LangOptionText(title, subtitle)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.Check, null)
        }
    } else {
        OutlinedButton(onClick, Modifier.fillMaxWidth().height(64.dp), shape = RoundedCornerShape(16.dp), colors = colors) {
            LangOptionText(title, subtitle)
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun LangOptionText(title: String, subtitle: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall)
    }
}
