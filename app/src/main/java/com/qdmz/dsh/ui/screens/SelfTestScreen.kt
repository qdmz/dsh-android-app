package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.SelfTest
import com.qdmz.dsh.ui.components.ScreenScaffold
import com.qdmz.dsh.ui.theme.DshColors

@Composable
fun SelfTestScreen() {
    val steps = remember { SelfTest.run() }
    val ok = steps.all { it.ok }
    ScreenScaffold(L.t("加密协议自检", "Crypto self-test"), if (ok) L.t("全部通过（${steps.size} 项）", "All passed (${steps.size} checks)") else L.t("有 ${steps.count { !it.ok }} 项失败", "${steps.count { !it.ok }} checks failed")) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            item {
                Text(L.t("与宿主 test/e2ee-vectors.json 逐字节比对：HKDF 派生、SHA-256、HMAC 签名、AES-256-GCM 封/解（pair/up/down/params）与规范串。", "Byte-for-byte comparison with the host's test/e2ee-vectors.json: HKDF derivation, SHA-256, HMAC signatures, AES-256-GCM seal/open (pair/up/down/params) and the canonical string."),
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
            items(steps) { s ->
                ListItem(
                    leadingContent = { Icon(if (s.ok) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (s.ok) DshColors.add else DshColors.del) },
                    headlineContent = { Text(s.name) },
                    supportingContent = { SelectionContainer { Text(s.detail, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) } },
                )
            }
        }
    }
}
