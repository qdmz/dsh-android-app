package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun PairScreen(initialText: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var text by remember(initialText) { mutableStateOf(initialText ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val hosts by AppState.hosts.collectAsState()

    fun doPair(raw: String) {
        if (raw.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            try {
                val s = AppState.pair(raw)
                AppState.pendingPairText.value = null
                HostWatcher.resetForHost()
                toast(ctx, L.t("已配对：${s.hostName.ifBlank { s.instanceId }}", "Paired: ${s.hostName.ifBlank { s.instanceId }}"))
                Nav.root(Route.Sessions)
            } catch (e: Exception) {
                error = e.userText()
            } finally { busy = false }
        }
    }

    LaunchedEffect(initialText) { if (!initialText.isNullOrBlank()) doPair(initialText) }

    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val c = r.contents
        if (c != null) { text = c; doPair(c) }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.large, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Hub, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.height(16.dp))
        Text(L.t("DSH 移动端", "DSH Mobile"), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(L.t("与电脑上的 DeepSeek Harness 配对：在电脑 DSH 的「移动端」插件面板打开配对二维码，然后扫码；或复制面板 / 终端（dsh-mobile-plugin-pair）里的 dshpair:// 邀请文本粘贴到下面。", "Pair with DeepSeek Harness on your computer: open the pairing QR code in the Mobile plugin panel of DSH and scan it, or paste the dshpair:// invite text from the panel / terminal (dsh-mobile-plugin-pair) below."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(L.t("对准电脑上的 DSH 配对二维码", "Point at the DSH pairing QR code on your computer"))
                    .setBeepEnabled(false).setOrientationLocked(false))
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text(L.t("扫码配对", "Scan to pair")) }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it }, label = { Text(L.t("或粘贴配对邀请文本（dshpair://…）", "Or paste the pairing invite text (dshpair://…)")) },
            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
            trailingIcon = { IconButton(onClick = { clip.getText()?.text?.let { text = it } }) { Icon(Icons.Default.ContentPaste, L.t("粘贴", "Paste")) } },
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = { doPair(text) }, enabled = !busy && text.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(L.t("正在配对…", "Pairing…")) }
            else Text(L.t("用邀请文本配对", "Pair with invite text"))
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            InfoBanner(it, "error", Modifier.padding(horizontal = 0.dp))
        }
        Spacer(Modifier.height(24.dp))
        DshCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Row {
        Icon(Icons.Default.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(L.t("连接方式：二维码里的局域网 / 直连地址优先（同一 Wi-Fi 最快），中转兜底；配对与之后的每条请求都走协议 v2 端到端加密（AES-256-GCM + HMAC 签名），中转看不到内容。", "Connection: LAN / direct addresses in the QR code are tried first (fastest on the same Wi-Fi), with the relay as fallback; pairing and every later request use protocol v2 end-to-end encryption (AES-256-GCM + HMAC signatures), so the relay can't see the content."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = { Nav.push(Route.SelfTest) }) { Icon(Icons.Default.VerifiedUser, null); Spacer(Modifier.width(4.dp)); Text(L.t("运行加密协议自检", "Run crypto self-test")) }
        if (hosts.isNotEmpty()) {
            TextButton(onClick = { AppState.pendingPairText.value = null; if (Nav.top == Route.Pair) Nav.pop() else Nav.root(Route.Sessions) }) {
                Text(L.t("返回（已配对 ${hosts.size} 台电脑）", "Back (${hosts.size} computers paired)"))
            }
        }
    }
}
