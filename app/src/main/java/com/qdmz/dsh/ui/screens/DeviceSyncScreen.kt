package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.FavoritesStore
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * 换机同步：偏好打包二维码导出/扫码导入（不含任何凭据——宿主配对凭据永不进二维码，
 * 新机配对走宿主配对码或下面申领的一次性同步券）；收藏库走收藏页的导出/导入备份。
 */
@Composable
fun DeviceSyncScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val hosts by AppState.hosts.collectAsState()
    var ticket by remember { mutableStateOf<String?>(null) }
    var ticketBusy by remember { mutableStateOf(false) }

    fun exportPayload(): String {
        val p = AppState.store.prefs
        val payload = jsonOf(
            "type" to DeviceSync.TYPE, "v" to DeviceSync.VERSION,
            "prefs" to jsonOf(
                "theme" to AppState.store.theme,
                "dynamicColor" to AppState.store.dynamicColor,
                "orientation" to (p.getString("orientation", "auto") ?: "auto"),
                "layoutMode" to (p.getString("layoutMode", "auto") ?: "auto"),
                "lang" to (p.getString("lang", "system") ?: "system"),
                "fontScale" to AppState.store.fontScale.toDouble(),
                "defaultCwd" to AppState.store.defaultCwd,
                "notify" to AppState.store.notifyEnabled,
            ),
            "hosts" to hosts.map { jsonOf("name" to it.hostName, "instanceId" to it.instanceId) },
            "favorites" to FavoritesStore.get(ctx).search("").size,
        )
        return DshJson.encodeToString(JsonObject.serializer(), payload)
    }

    fun importPayload(text: String) {
        val root = parseJsonOrNull(text.trim())?.obj()
        if (root == null || root.str("type") != DeviceSync.TYPE) {
            if (text.trim().startsWith("dshpair://")) toast(ctx, L.t("这是电脑的配对二维码，请到配对页扫码；本页只导入换机同步码。", "That's the computer's pairing code — scan it on the pairing page; this page only imports device-sync codes."))
            else toast(ctx, L.t("这不是 DSH 换机同步码", "Not a DSH device-sync code"))
            return
        }
        AppState.pendingSyncText.value = null
        // v1.1.6：新旧格式归一（鸿蒙 1.1.0 顶层重复字段、早期扁平字段、安卓 v1）
        val prefs = DeviceSync.prefsOf(root)
        prefs.strOrNull("theme")?.let { AppState.setTheme(it) }
        prefs.boolOrNull("dynamicColor")?.let { AppState.setDynamicColor(it) }
        prefs.strOrNull("orientation")?.let { AppState.setOrientation(it) }
        prefs.strOrNull("layoutMode")?.let { AppState.setLayoutMode(it) }
        prefs.strOrNull("lang")?.let { com.qdmz.dsh.ui.L.set(ctx, it) }
        prefs.double("fontScale")?.let { AppState.store.fontScale = it.toFloat() }
        prefs.strOrNull("defaultCwd")?.let { AppState.store.defaultCwd = it }
        prefs.boolOrNull("notify")?.let { AppState.store.notifyEnabled = it }
        val hostNames = DeviceSync.hostLabels(root)
        if (hostNames.isEmpty()) toast(ctx, L.t("偏好已导入。配对与凭据不随同步迁移，请扫电脑上的配对码。", "Preferences imported. Pairings and credentials don't transfer — scan the computer's pairing code."))
        else toast(ctx, L.t("偏好已导入。宿主（${hostNames.joinToString("、")}）需在本机扫电脑上的配对码重新配对；收藏请用收藏页导入备份。",
            "Preferences imported. Re-pair host(s) (${hostNames.joinToString(", ")}) on this phone by scanning the computer's pairing code; import favorites from the Favorites page."))
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { importPayload(it) } }
    val pickQr = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val c = decodeQrFromImage(ctx, uri)
            if (c.isNullOrBlank()) toast(ctx, L.t("这张图里没识别到二维码", "No QR code found in that image")) else importPayload(c)
        }
    }
    val payload = remember(hosts) { exportPayload() }
    // 配对页扫到换机同步码时转来（v1.1.6）
    val prefill by AppState.pendingSyncText.collectAsState()

    ScreenScaffold(L.t("换机同步", "Device sync"), L.t("偏好二维码 · 一次性同步券", "Preference QR · one-time sync ticket"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            InfoBanner(L.t("在新手机：换机同步 → 扫码导入（或从相册导入）。它只迁移主题、通知、语言、布局、宿主名称等偏好，不迁移配对和凭据——新手机仍需扫电脑上的配对码（一台电脑可配对多部手机）。",
                "On the new phone: Device sync → Scan to import (or import from album). It only moves preferences such as theme, notifications, language, layout and host names — not pairings or credentials. The new phone still needs to scan the computer's pairing code (one computer can pair several phones)."), "info")
            prefill?.let { pre ->
                Spacer(Modifier.height(8.dp))
                InfoBanner(L.t("已识别旧手机的换机同步码，点「导入偏好」应用。", "Recognized a device-sync code from your old phone — tap Import preferences to apply it."), "ok")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { importPayload(pre) }) { Text(L.t("导入偏好", "Import preferences")) }
                    TextButton(onClick = { AppState.pendingSyncText.value = null }) { Text(L.t("忽略", "Dismiss")) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(L.t("旧手机：让新手机扫这个码。二维码不含任何凭据，宿主配对不会跟着过去。",
                "Old phone: let the new phone scan this code. No credentials are in it; host pairing does not transfer."),
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            QrImage(payload, 240)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clip.setText(AnnotatedString(payload)); toast(ctx, L.t("已复制同步文本", "Sync text copied")) }) {
                    Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("复制文本", "Copy text"))
                }
                Button(onClick = {
                    scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt(L.t("对准旧机上的换机同步码", "Point at the device-sync code on the old phone")))
                }) {
                    Icon(Icons.Default.QrCodeScanner, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("扫码导入", "Scan to import"))
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { pickQr.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("从相册导入同步码", "Import sync code from album"))
            }
            Spacer(Modifier.height(28.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))
            Text(L.t("一次性同步券（新机入场）", "One-time sync ticket (new device entry)"), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.Start))
            Text(L.t("向当前宿主申领一张一次性入场券，给新手机加入同步组用。券是一次性的，用完即废，不要外传。",
                "Mint a one-time entry ticket from the current host for the new phone. Single use — don't share it."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Start).padding(vertical = 6.dp))
            Button(enabled = !ticketBusy && AppState.api != null, onClick = {
                ticketBusy = true
                scope.launch {
                    try {
                        val r = AppState.api!!.syncTickets(1)
                        val first = r.objs("tickets").firstOrNull()
                            ?: throw IllegalStateException(L.t("宿主没有返回同步券", "Host returned no ticket"))
                        // 券二维码带 host 信息，新机扫码后走正常 pair 并带 ticketId（10 分钟内有效）
                        ticket = DshJson.encodeToString(JsonObject.serializer(),
                            jsonOf("type" to "dsh-sync-ticket", "host" to r.o("host"),
                                "ticket" to first.str("ticket"), "ticketId" to first.str("ticketId")))
                    } catch (e: Exception) { toast(ctx, L.t("申领失败：", "Mint failed: ") + e.userText()) }
                    ticketBusy = false
                }
            }) {
                if (ticketBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.ConfirmationNumber, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp)); Text(L.t("申领同步券", "Mint ticket"))
            }
            ticket?.let { t ->
                Spacer(Modifier.height(14.dp))
                QrImage(t, 200)
                Spacer(Modifier.height(8.dp))
                Text(t.take(120), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { clip.setText(AnnotatedString(t)); toast(ctx, L.t("已复制", "Copied")) }) { Text(L.t("复制券文本", "Copy ticket")) }
            }
        }
    }
}
