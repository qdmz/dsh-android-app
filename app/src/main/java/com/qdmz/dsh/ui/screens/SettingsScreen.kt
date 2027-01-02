package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.BuildConfig
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.Notifier
import com.qdmz.dsh.notify.WatchService
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val theme by AppState.theme.collectAsState()
    val dynamicColor by AppState.dynamicColor.collectAsState()
    var notify by remember { mutableStateOf(AppState.store.notifyEnabled) }
    var bg by remember { mutableStateOf(AppState.store.backgroundService) }
    var langDialog by remember { mutableStateOf(false) }
    var orientDialog by remember { mutableStateOf(false) }
    var layoutDialog by remember { mutableStateOf(false) }
    var mirrorDialog by remember { mutableStateOf(false) }
    val orientation by AppState.orientation.collectAsState()
    val layoutMode by AppState.layoutMode.collectAsState()
    var autoCheck by remember { mutableStateOf(AppState.store.autoUpdateCheck) }
    var mirror by remember { mutableStateOf(AppState.store.updateMirror) }
    var checking by remember { mutableStateOf(false) }
    var nApproval by remember { mutableStateOf(AppState.store.notifyApproval) }
    var nDone by remember { mutableStateOf(AppState.store.notifyDone) }
    var nSub by remember { mutableStateOf(AppState.store.notifySubagent) }
    var voiceMode by remember { mutableStateOf(AppState.store.voiceMode) }
    var voiceDialog by remember { mutableStateOf(false) }
    var proxyPortDialog by remember { mutableStateOf(false) }
    var hostProxyPort by remember { mutableStateOf(AppState.store.browserHostProxyPort) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var cacheSize by remember { mutableLongStateOf(0L) }
    LaunchedEffect(confirmClearCache) { cacheSize = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.qdmz.dsh.data.OfflineCache.sizeBytes() } }
    val scope = rememberCoroutineScope()
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast(ctx, L.t("未授予通知权限，提醒将无法显示", "Notification permission denied; alerts won't show"))
    }
    fun ensurePermission() { if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(ctx)) perm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    ScreenScaffold(L.t("App 设置", "App settings"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsGroup(L.t("外观", "Appearance")) {
                ThemeModeRow(com.qdmz.dsh.data.themeModeOf(theme)) { AppState.setTheme(it) }
                RowDivider()
                val dynSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                // 桌面版没有壁纸取色与屏幕方向，不显示这两项（安卓 isDesktop 恒为 false）
                if (!com.qdmz.dsh.AppFlavor.isDesktop) ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Wallpaper, null) },
                    headlineContent = { Text(L.t("跟随壁纸取色", "Wallpaper colors")) },
                    supportingContent = { Text(if (dynSupported) L.t("Android 12+ 用系统壁纸生成的配色代替 DSH 品牌色（默认关）", "Use colors from your wallpaper instead of the DSH palette (Android 12+, off by default)")
                        else L.t("需要 Android 12 或更高版本", "Requires Android 12 or later")) },
                    trailingContent = { Switch(dynamicColor && dynSupported, { AppState.setDynamicColor(it) }, enabled = dynSupported) })
                if (!com.qdmz.dsh.AppFlavor.isDesktop) RowDivider()
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { langDialog = true }, leadingContent = { Icon(Icons.Default.Translate, null) },
                    headlineContent = { Text("语言 / Language") }, supportingContent = { Text(langLabel(com.qdmz.dsh.ui.L.lang)) })
                if (!com.qdmz.dsh.AppFlavor.isDesktop) RowDivider()
                if (!com.qdmz.dsh.AppFlavor.isDesktop) ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { orientDialog = true }, leadingContent = { Icon(Icons.Default.ScreenRotation, null) },
                    headlineContent = { Text(com.qdmz.dsh.ui.L.t("屏幕方向", "Orientation")) }, supportingContent = { Text(orientLabel(orientation)) })
                RowDivider()
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { layoutDialog = true }, leadingContent = { Icon(Icons.Default.VerticalSplit, null) },
                    headlineContent = { Text(com.qdmz.dsh.ui.L.t("布局模式", "Layout")) }, supportingContent = { Text(layoutLabel(layoutMode)) })
            }
            SettingsGroup(L.t("语音与离线", "Voice & offline")) {
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { voiceDialog = true }, leadingContent = { Icon(Icons.Default.Mic, null) },
                    headlineContent = { Text(L.t("语音识别", "Speech recognition")) }, supportingContent = { Text(voiceLabel(voiceMode)) })
                RowDivider()
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { confirmClearCache = true }, leadingContent = { Icon(Icons.Default.OfflinePin, null) },
                    headlineContent = { Text(L.t("离线缓存", "Offline cache")) },
                    supportingContent = { Text(L.t("按电脑分开保存会话列表和最近消息，断网时也能翻看。已占用 ", "Sessions and recent messages are cached per host for offline reading. Using ") + formatBytes(cacheSize) + L.t("，点按清空", " · tap to clear")) })
            }
            SettingsGroup(L.t("内置浏览器", "Browser")) {
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { proxyPortDialog = true }, leadingContent = { Icon(Icons.Default.Dns, null) },
                    headlineContent = { Text(L.t("宿主代理端口（经 DSH 宿主打开网址）", "Host proxy port (open URLs via DSH host)")) },
                    supportingContent = { Text(if (hostProxyPort.isBlank()) L.t("未设置。在宿主机器上运行一个只监听本机的 HTTP 代理（Clash 7890、tinyproxy 8888 等），把端口填在这里，内置浏览器即可「经 DSH 宿主」打开任意网址。", "Not set. Run an HTTP proxy listening on localhost on the host (Clash 7890, tinyproxy 8888, …) and enter its port to open any URL \"via DSH host\" in the browser.")
                        else L.t("宿主本机 localhost:$hostProxyPort · 点按修改", "Host localhost:$hostProxyPort · tap to change")) })
            }
            SettingsGroup(L.t("通知", "Notifications")) {
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Notifications, null) }, headlineContent = { Text(L.t("审批 / 提问 / 完成提醒", "Approval / question / done alerts")) },
                    supportingContent = { Text(L.t("会话需要你处理或跑完时弹本地通知（App 进程在运行时）", "Local notification when a session needs you or finishes (while the app process runs)")) },
                    trailingContent = { Switch(notify, { notify = it; AppState.store.notifyEnabled = it; if (it) ensurePermission() }) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.SyncAlt, null) }, headlineContent = { Text(L.t("后台保持连接", "Stay connected in background")) },
                    supportingContent = { Text(com.qdmz.dsh.AppFlavor.pick(L.t("用前台服务常驻，退到后台也能收到提醒（会多耗一些电）。契约只支持 APNs 远程推送，Android 没有 FCM 通道，所以 App 被系统杀掉后收不到提醒。", "Keeps a foreground service so alerts arrive in background (uses more battery). The contract only supports APNs push; there is no FCM channel, so alerts stop if the system kills the app."),
                        L.t("关闭窗口后程序留在系统托盘，继续接收提醒（托盘气泡 / 系统通知中心）；退出程序后收不到。", "After you close the window the app stays in the system tray and keeps delivering alerts (tray balloon / notification center); none arrive after you quit."))) },
                    trailingContent = { Switch(bg, { on ->
                        bg = on; AppState.store.backgroundService = on
                        if (on) { ensurePermission(); WatchService.start(ctx) } else WatchService.stop(ctx)
                    }) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Gavel, null) }, headlineContent = { Text(L.t("审批 / 提问提醒", "Approval / question alerts")) },
                    trailingContent = { Switch(nApproval, { nApproval = it; AppState.store.notifyApproval = it }) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.TaskAlt, null) }, headlineContent = { Text(L.t("会话完成 / 出错提醒", "Session done / error alerts")) },
                    trailingContent = { Switch(nDone, { nDone = it; AppState.store.notifyDone = it }) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.AccountTree, null) }, headlineContent = { Text(L.t("子代理完成提醒", "Subagent done alerts")) },
                    trailingContent = { Switch(nSub, { nSub = it; AppState.store.notifySubagent = it }) })
            }
            SettingsGroup(com.qdmz.dsh.ui.L.t("更新", "Updates")) {
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable(enabled = !checking) {
                    checking = true
                    scope.launch {
                        try {
                            val r = com.qdmz.dsh.update.AppUpdater.fetchLatest(mirror.ifBlank { null })
                            AppState.store.lastUpdateCheck = System.currentTimeMillis()
                            if (r.isNewer) { com.qdmz.dsh.update.UpdateState.available.value = r; com.qdmz.dsh.update.UpdateState.showDialog.value = true }
                            else toast(ctx, L.t("已是最新版本", "Up to date") + L.t("（v${BuildConfig.VERSION_NAME}）", " (v${BuildConfig.VERSION_NAME})"))
                        } catch (e: Exception) { toast(ctx, L.t("检查失败：", "Check failed: ") + (e.message ?: "")) }
                        checking = false
                    }
                }, leadingContent = { Icon(Icons.Default.SystemUpdate, null) },
                    headlineContent = { Text(com.qdmz.dsh.ui.L.t("检查更新", "Check for updates")) },
                    supportingContent = { Text(if (checking) L.t("检查中…", "Checking…") else L.t("当前", "Current") + L.t(" v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）· GitHub Releases", " v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · GitHub Releases")) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Autorenew, null) }, headlineContent = { Text(L.t("启动时自动检查（每天最多一次）", "Check on launch (at most daily)")) },
                    trailingContent = { Switch(autoCheck, { autoCheck = it; AppState.store.autoUpdateCheck = it }) })
                RowDivider()
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { mirrorDialog = true }, leadingContent = { Icon(Icons.Default.CloudDownload, null) },
                    headlineContent = { Text(L.t("下载线路", "Download route")) }, supportingContent = { Text(mirrorLabel(mirror)) })
            }
            SettingsGroup(L.t("安全", "Security")) {
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { Nav.push(Route.SelfTest) }, leadingContent = { Icon(Icons.Default.VerifiedUser, null) },
                    headlineContent = { Text(L.t("加密协议自检", "Crypto self-test")) }, supportingContent = { Text(L.t("与宿主测试向量逐字节比对", "Byte-for-byte check against host test vectors")) })
                RowDivider()
                ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Key, null) }, headlineContent = { Text(L.t("本机设备密钥 ID", "Device key ID")) },
                    supportingContent = { Text(remember { runCatching { AppState.store.identity().keyId }.getOrDefault("—") } + com.qdmz.dsh.AppFlavor.pick(L.t("（设备主密钥与凭据保存在 Android Keystore 加密存储中）", " (device key and credentials are kept in Android Keystore-encrypted storage)"),
                        L.t("（设备主密钥与凭据保存在本机数据目录的 AES-256-GCM 加密文件中）", " (device key and credentials are kept in AES-256-GCM encrypted files in the app data folder)"))) })
                RowDivider()
                ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { Nav.push(Route.Devices) }, leadingContent = { Icon(Icons.Default.Devices, null) },
                    headlineContent = { Text(L.t("连接线路、已配对设备、解除配对", "Routes, paired devices, unpair")) })
            }
            AboutGroups()
        }
    }
    if (langDialog) ChoiceDialog("语言 / Language", listOf("system", "zh", "en").map { it to langLabel(it) }, com.qdmz.dsh.ui.L.lang, { langDialog = false }) { com.qdmz.dsh.ui.L.set(ctx, it) }
    if (orientDialog) ChoiceDialog(com.qdmz.dsh.ui.L.t("屏幕方向", "Orientation"), listOf("auto", "portrait", "landscape").map { it to orientLabel(it) }, orientation, { orientDialog = false }) { AppState.setOrientation(it) }
    if (layoutDialog) ChoiceDialog(com.qdmz.dsh.ui.L.t("布局模式", "Layout"), listOf("auto", "single", "dual").map { it to layoutLabel(it) }, layoutMode, { layoutDialog = false }) { AppState.setLayoutMode(it) }
    if (mirrorDialog) ChoiceDialog(L.t("下载线路", "Download route"), (listOf("", "direct") + com.qdmz.dsh.update.AppUpdater.MIRRORS).map { it to mirrorLabel(it) }, mirror, { mirrorDialog = false }) { mirror = it; AppState.store.updateMirror = it }
    if (voiceDialog) ChoiceDialog(L.t("语音识别", "Speech recognition"), listOf("auto", "host", "phone").map { it to voiceLabel(it) }, voiceMode, { voiceDialog = false }) {
        voiceMode = it; AppState.store.voiceMode = it; com.qdmz.dsh.ui.components.HostVoice.invalidate()
    }
    if (confirmClearCache) ConfirmDialog(L.t("清空离线缓存", "Clear offline cache"), L.t("删除本机保存的所有会话列表和消息缓存（不影响电脑上的数据）。", "Deletes all cached sessions and messages on this phone (host data is untouched)."),
        L.t("清空", "Clear"), danger = true, onDismiss = { confirmClearCache = false }) { com.qdmz.dsh.data.OfflineCache.clearAll(); toast(ctx, L.t("已清空", "Cleared")) }
    if (proxyPortDialog) InputDialog(L.t("宿主代理端口", "Host proxy port"), hostProxyPort, L.t("如 7890 / 8888；留空 = 不用", "e.g. 7890 / 8888; empty = off"), number = true, onDismiss = { proxyPortDialog = false }) { v ->
        val p = v.filter(Char::isDigit).take(5)
        if (p.isNotBlank() && (p.toIntOrNull() ?: 0) !in 1..65535) toast(ctx, L.t("端口无效", "Invalid port")) else { hostProxyPort = p; AppState.store.browserHostProxyPort = p }
    }
}

/** 关于内容（版本 / 引导 / 外链 / 投诉举报）：设置页与抽屉「关于」页共用，与鸿蒙抽屉关于入口对齐。 */
@Composable
fun AboutGroups() {
    val ctx = LocalContext.current
    SettingsGroup(L.t("关于", "About")) {
        // v1.1.6（与鸿蒙 1.1.1 对齐）：版本一行、协议另起一行小字，长说明精简为一行提示
        ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.Info, null) },
            headlineContent = { Text(com.qdmz.dsh.AppFlavor.appName + " v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " + com.qdmz.dsh.AppFlavor.platformName) },
            supportingContent = {
                Column {
                    Text(L.t("协议 dsh-mobile v2（端到端加密信封）· 更新经 GitHub Releases", "Protocol dsh-mobile v2 (end-to-end encrypted envelope) · updates via GitHub Releases"),
                        style = MaterialTheme.typography.bodySmall)
                    Text(L.t("AI 生成内容已标注，请自行甄别；本应用为第三方开源客户端，与深度求索无隶属关系。",
                        "AI-generated content is labeled; please judge it yourself. This is an independent open-source client, not affiliated with DeepSeek."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
            })
        RowDivider()
        ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { Nav.push(Route.Guide) }, leadingContent = { Icon(Icons.Default.School, null) },
            headlineContent = { Text(L.t("新手引导", "Getting started")) },
            supportingContent = { Text(L.t("重看：安装 DSH、配对、可选扩展", "Replay: install DSH, pairing, optional add-ons")) })
        RowDivider()
        LinkRow(Icons.Default.Star, L.t("觉得好用？去 GitHub 点个 Star ⭐", "Like it? Star it on GitHub ⭐"), PROJECT_URL, highlight = true)
        RowDivider()
        LinkRow(Icons.Default.Dns, L.t("服务器扩展包说明（凭据 / 连接器 / 终端 / Agent 协作群 / 服务器浏览器）", "Server companion guide (credentials, connectors, terminal, agent groups, server browser)"), com.qdmz.dsh.core.DshCompanion.DOCS_URL)
        RowDivider()
        LinkRow(Icons.Default.Forum, L.t("渠道插件 dsh-mobile-channels（飞书 / 企业微信等）", "Channels plugin dsh-mobile-channels (Feishu, WeCom, …)"), CHANNELS_URL)
        RowDivider()
        LinkRow(Icons.Default.PrivacyTip, L.t("隐私政策", "Privacy policy"), PRIVACY_URL)
    }
    // v1.1.7 合规：投诉举报渠道与 AI 内容标识说明（与 AI 安全评估报告 2.5 / 2.7 一致）
    SettingsGroup(L.t("投诉举报", "Complaints & reports")) {
        ListItem(colors = cardListItemColors(), modifier = Modifier.clickable { copyText(ctx, "email", REPORT_EMAIL); toast(ctx, L.t("举报邮箱已复制", "Email address copied")) },
            leadingContent = { Icon(Icons.Default.Email, null) },
            headlineContent = { Text(L.t("举报邮箱", "Report by email")) }, supportingContent = { Text(REPORT_EMAIL) },
            trailingContent = { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy"), Modifier.size(18.dp)) })
        RowDivider()
        LinkRow(Icons.Default.Flag, L.t("GitHub Issues 反馈", "Report on GitHub Issues"), REPORT_ISSUES_URL)
        RowDivider()
        ListItem(colors = cardListItemColors(), leadingContent = { Icon(Icons.Default.AutoAwesome, null) },
            headlineContent = { Row(verticalAlignment = Alignment.CenterVertically) { Text(L.t("AI 内容标识说明", "AI content labels")); Spacer(Modifier.width(6.dp)); AiLabel() } },
            supportingContent = { Text(L.t("AI 回复、摘要、结论等旁持续显示「AI 生成」标签；复制时末尾自动附「（内容由 AI 生成）」，保存 / 分享的文本文件开头加 AI 生成声明。请勿删除或篡改标识。发现违法有害信息或其它问题，请通过上面的方式联系：1 个工作日内响应，15 个工作日内处理完毕。",
                "AI replies, summaries and conclusions always show an \"AI-generated\" label; copied text ends with \"(AI-generated)\" and saved or shared text files start with an AI-generated notice. Please don't remove or alter these labels. To report illegal or harmful content or other problems, contact us above: we respond within 1 business day and resolve within 15 business days.")) })
    }
}

/** 抽屉「关于」页（其它组，App 设置之后，与鸿蒙 1.0.9 抽屉同位置）。 */
@Composable
fun AboutScreen() {
    ScreenScaffold(L.t("关于", "About"), navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            AboutGroups()
        }
    }
}

const val PROJECT_URL = "https://github.com/qdmz/dsh-android-app"
const val PRIVACY_URL = "https://github.com/qdmz/dsh-android-app/blob/main/docs/privacy-policy.md"
const val CHANNELS_URL = "https://github.com/qdmz/dsh-mobile-channels"
const val REPORT_EMAIL = "qdmzhost@gmail.com"
const val REPORT_ISSUES_URL = "https://github.com/qdmz/dsh-android-app/issues"

/** 关于页的外链行：点按用系统浏览器打开。 */
@Composable
private fun LinkRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, url: String, highlight: Boolean = false) {
    val ctx = LocalContext.current
    ListItem(colors = cardListItemColors(),
        modifier = Modifier.clickable { try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (_: Exception) { toast(ctx, url) } },
        leadingContent = { Icon(icon, null, tint = if (highlight) com.qdmz.dsh.ui.theme.DshColors.warn else LocalContentColor.current) },
        headlineContent = { Text(title, fontWeight = if (highlight) androidx.compose.ui.text.font.FontWeight.SemiBold else null) },
        supportingContent = { Text(url.removePrefix("https://"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline) })
}

/** 深浅模式三段选择：浅色 / 深色 / 跟随系统。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeModeRow(mode: String, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Palette, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(L.t("深浅模式", "Theme"), style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(10.dp))
        val opts = listOf("light" to (L.t("浅色", "Light") to Icons.Default.LightMode), "dark" to (L.t("深色", "Dark") to Icons.Default.DarkMode), "system" to (L.t("跟随系统", "System") to Icons.Default.BrightnessAuto))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (v, lt) ->
                SegmentedButton(selected = mode == v, onClick = { onPick(v) }, shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                    icon = { SegmentedButtonDefaults.Icon(mode == v) { Icon(lt.second, null, Modifier.size(SegmentedButtonDefaults.IconSize)) } }) {
                    Text(lt.first, maxLines = 1)
                }
            }
        }
    }
}

private fun voiceLabel(v: String) = when (v) {
    "host" -> L.t("优先电脑上的 DSH 识别", "Prefer host (DSH) recognition")
    "phone" -> L.t("只用手机系统识别", "Phone recognizer only")
    else -> L.t("自动（电脑可用时由电脑识别，否则用手机）", "Auto (host when available, else phone)")
}

private fun langLabel(v: String) = when (v) { "zh" -> "简体中文"; "en" -> "English"; else -> "跟随系统 / System" }
private fun orientLabel(v: String) = when (v) { "portrait" -> com.qdmz.dsh.ui.L.t("竖屏", "Portrait"); "landscape" -> com.qdmz.dsh.ui.L.t("横屏", "Landscape"); else -> com.qdmz.dsh.ui.L.t("自动", "Auto") }
private fun layoutLabel(v: String) = when (v) { "single" -> com.qdmz.dsh.AppFlavor.pick(com.qdmz.dsh.ui.L.t("手机单栏", "Single pane"), com.qdmz.dsh.ui.L.t("单栏", "Single pane")); "dual" -> com.qdmz.dsh.AppFlavor.pick(com.qdmz.dsh.ui.L.t("平板双栏（手机横屏也双栏）", "Two panes (also phone landscape)"), com.qdmz.dsh.ui.L.t("双栏", "Two panes")); else -> com.qdmz.dsh.ui.L.t("自动（宽屏双栏）", "Auto (two panes when wide)") }
private fun mirrorLabel(v: String) = when (v) { "" -> L.t("自动（直连慢或失败时换国内镜像）", "Auto (mirror if direct is slow)"); "direct" -> L.t("仅 GitHub 直连", "GitHub direct only"); else -> L.t("镜像 ", "Mirror ") + v.removePrefix("https://").trimEnd('/') }
