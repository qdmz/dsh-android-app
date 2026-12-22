package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import com.qdmz.dsh.core.DeviceSync
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        // v1.1.6：扫到旧手机导出的换机同步码 → 不报「不是配对二维码」，转去换机同步并预填
        if (DeviceSync.isSyncText(raw)) {
            AppState.pendingPairText.value = null
            AppState.pendingSyncText.value = raw.trim()
            text = ""
            toast(ctx, L.t("这是旧手机导出的换机同步码，已转到「换机同步」导入。配对仍需扫电脑上的配对码。", "That's a device-sync code from your old phone — opened Device sync to import it. Pairing still needs the computer's pairing code."))
            Nav.push(Route.DeviceSync)
            return
        }
        busy = true; error = null
        scope.launch {
            try {
                val s = AppState.pair(raw)
                AppState.pendingPairText.value = null
                HostWatcher.resetForHost()
                toast(ctx, L.t("已配对：${s.hostName.ifBlank { s.instanceId }}", "Paired: ${s.hostName.ifBlank { s.instanceId }}"))
                Nav.root(Route.Home)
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

    // 相册导入：配对二维码截图存相册时不用对着另一块屏扫
    val pickQr = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val c = decodeQrFromImage(ctx, uri)
            if (c.isNullOrBlank()) error = L.t("这张图里没识别到二维码，换一张清晰的配对码截图试试", "No QR code found in that image — try a clearer screenshot of the pairing code")
            else { text = c; doPair(c) }
        }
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
        // v1.1.7 合规：首次连接处提示使用已备案大模型
        Spacer(Modifier.height(6.dp))
        Text(L.t("建议在宿主上使用已通过国家生成式人工智能服务备案的大模型（如 DeepSeek 官方 API）。", "We recommend using a model that has completed China's generative AI service filing (e.g. the official DeepSeek API) on your host."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(L.t("对准电脑上的 DSH 配对二维码", "Point at the DSH pairing QR code on your computer"))
                    .setBeepEnabled(false).setOrientationLocked(false))
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text(L.t("扫码配对", "Scan to pair")) }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { pickQr.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text(L.t("从相册导入配对码", "Import pairing code from album")) }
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
        TextButton(onClick = { Nav.push(Route.DeviceSync) }) {
            Icon(Icons.Default.QrCode2, null); Spacer(Modifier.width(4.dp)); Text(L.t("从旧手机导入偏好（换机同步）", "Import preferences from the old phone (Device sync)"))
        }
        TextButton(onClick = { if (AppState.host.value == null) AppState.showGuide.value = true else Nav.push(Route.Guide) }) {
            Icon(Icons.Default.School, null); Spacer(Modifier.width(4.dp)); Text(L.t("新手引导：还没装 DSH？", "Getting started: no DSH yet?"))
        }
        TextButton(onClick = { Nav.push(Route.SelfTest) }) { Icon(Icons.Default.VerifiedUser, null); Spacer(Modifier.width(4.dp)); Text(L.t("运行加密协议自检", "Run crypto self-test")) }
        if (hosts.isNotEmpty()) {
            TextButton(onClick = { AppState.pendingPairText.value = null; if (Nav.top == Route.Pair) Nav.pop() else Nav.root(Route.Home) }) {
                Text(L.t("返回（已配对 ${hosts.size} 台电脑）", "Back (${hosts.size} computers paired)"))
            }
        }
    }
}

/**
 * 从相册图片里识别二维码（配对码截图/保存的二维码图）。ZXing core 随
 * zxing-android-embedded 传递引入。先按最长边 2048 采样解码防大图 OOM，
 * 正常与反色各试一次；识别不到返回 null。
 */
internal suspend fun decodeQrFromImage(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) sample *= 2
        val bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@withContext null
        val w = bmp.width; val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        val hints = mapOf(
            com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE),
            com.google.zxing.DecodeHintType.TRY_HARDER to true,
            com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        val reader = com.google.zxing.MultiFormatReader()
        for (invert in listOf(false, true)) {
            val src = com.google.zxing.RGBLuminanceSource(w, h, pixels)
            val lum = if (invert) src.invert() else src
            try {
                return@withContext reader.decode(
                    com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(lum)), hints).text
            } catch (_: com.google.zxing.NotFoundException) { /* 换反色再试 */ }
        }
        null
    } catch (_: Exception) { null }
}
