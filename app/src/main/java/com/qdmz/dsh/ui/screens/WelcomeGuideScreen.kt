package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.Onboarding
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.AppFlavor
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch

/*
 * 新用户欢迎引导（v1.1.4）：4 屏，可跳过，底部圆点 + 下一步；最后一屏「开始配对」。
 *  1 DSH 是什么 / 手机端能做什么   2 在电脑或服务器安装 DSH + 移动端插件
 *  3 连接配对（扫码 / 相册导入，局域网 / 中转，常见报错）   4 可选：扩展包、消息通道与快照插件
 * 首次启动（未配对且没看过）自动显示；设置 → 关于「新手引导」与配对页可重看。
 */

/** onDone(startPairing)：true = 点了「开始配对」，false = 跳过 / 关闭。 */
@Composable
fun WelcomeGuideScreen(onDone: (Boolean) -> Unit) {
    val pager = rememberPagerState(pageCount = { Onboarding.PAGE_COUNT })
    val scope = rememberCoroutineScope()
    WelcomeGuideContent(
        page = pager.currentPage,
        onSkip = { onDone(false) },
        onBack = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } },
        onNext = {
            if (pager.currentPage >= Onboarding.PAGE_COUNT - 1) onDone(true)
            else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        },
    ) { mod ->
        HorizontalPager(pager, mod, beyondViewportPageCount = 0) { p -> GuidePage(p) }
    }
}

/** 外框（顶栏跳过 + 底部圆点/按钮），中间内容由调用方放（实际用 Pager，截图测试直接放某一屏）。 */
@Composable
internal fun WelcomeGuideContent(page: Int, onSkip: () -> Unit, onBack: () -> Unit, onNext: () -> Unit, body: @Composable (Modifier) -> Unit) {
    val last = page >= Onboarding.PAGE_COUNT - 1
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L.t("新手引导", "Getting started") + "  ${page + 1}/${Onboarding.PAGE_COUNT}", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onSkip) { Text(if (last) L.t("关闭", "Close") else L.t("跳过", "Skip")) }
        }
        body(Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PageDots(page, Onboarding.PAGE_COUNT)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (page > 0) {
                    OutlinedButton(onClick = onBack, modifier = Modifier.height(56.dp), shape = CircleShape) { Text(L.t("上一步", "Back")) }
                    Spacer(Modifier.width(12.dp))
                }
                PrimaryButton(if (last) L.t("开始配对", "Start pairing") else L.t("下一步", "Next"), onNext, Modifier.weight(1f),
                    icon = if (last) Icons.Default.QrCodeScanner else null)
            }
        }
    }
}

@Composable
private fun PageDots(page: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val sel = i == page
            Surface(color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), shape = CircleShape,
                modifier = Modifier.height(8.dp).width(if (sel) 22.dp else 8.dp)) {}
        }
    }
}

/** 单屏内容（可滚动）。 */
@Composable
internal fun GuidePage(p: Int) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        when (p) {
            0 -> GuideIntro()
            1 -> GuideInstall()
            2 -> GuidePair()
            else -> GuideExtras()
        }
    }
}

@Composable
private fun GuideHero(icon: ImageVector, title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.large, modifier = Modifier.size(64.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, desc: String) {
    ListItem(colors = cardListItemColors(),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(desc) })
}

@Composable
private fun StepRow(n: Int, title: String, desc: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = CircleShape, modifier = Modifier.size(26.dp)) {
            Box(contentAlignment = Alignment.Center) { Text("$n", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (desc.isNotBlank()) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CmdLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 2.dp))
}

private fun openUrl(ctx: Context, url: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { toast(ctx, url) } }

// ---------- 1. DSH 是什么 ----------
@Composable
private fun GuideIntro() {
    GuideHero(Icons.Default.Hub, AppFlavor.pick(L.t("欢迎使用 DSH 移动端", "Welcome to DSH Mobile"), L.t("欢迎使用 DSH 桌面版", "Welcome to DSH Desktop")),
        AppFlavor.pick(L.t("DSH（DeepSeek Harness）是跑在你自己电脑或服务器上的 AI 编程助手。手机不直连大模型，而是加密连到你的 DSH：对话、审批、文件和 Git 都在你的机器上执行。",
            "DSH (DeepSeek Harness) is an AI coding agent that runs on your own computer or server. The phone never talks to the model directly — it connects to your DSH over an encrypted channel, and chats, approvals, files and Git all run on your machine."), L.t("DSH（DeepSeek Harness）是跑在你自己电脑或服务器上的 AI 编程助手。桌面版不直连大模型，而是加密连到你的 DSH（可以是另一台电脑、服务器，也可以就是这台电脑）：对话、审批、文件和 Git 都在 DSH 所在的机器上执行。", "DSH (DeepSeek Harness) is an AI coding agent that runs on your own computer or server. The desktop app never talks to the model directly — it connects to your DSH (another computer, a server, or this computer) over an encrypted channel, and chats, approvals, files and Git all run on that machine.")))
    SettingsGroup(AppFlavor.pick(L.t("手机上可以做", "On your phone you can"), L.t("桌面版可以做", "In the desktop app you can"))) {
        FeatureRow(Icons.Default.Forum, L.t("随时对话与审批", "Chat and approve anywhere"), L.t("发任务、看进度、批准工具调用、语音输入、分享到 App", "Send tasks, watch progress, approve tool calls, voice input, share into the app"))
        RowDivider()
        FeatureRow(Icons.Default.Folder, L.t("文件、Git 与产物", "Files, Git and artifacts"), L.t("浏览工作区、预览与下载产物、查看提交和改动", "Browse workspaces, preview and download artifacts, review commits and diffs"))
        RowDivider()
        FeatureRow(Icons.Default.Tune, L.t("管理电脑上的 DSH", "Manage DSH on the computer"), L.t("插件、模型渠道、MCP、技能、定时任务、宿主设置", "Plugins, model channels, MCP, skills, schedules, host settings"))
        RowDivider()
        FeatureRow(Icons.Default.Lock, L.t("端到端加密", "End-to-end encrypted"), L.t("配对与每条请求都加密签名，中转服务器看不到内容", "Pairing and every request are encrypted and signed; relays can't read them"))
    }
    Spacer(Modifier.height(12.dp))
    InfoBanner(AppFlavor.pick(L.t("接下来三步：在电脑装好 DSH → 打开配对二维码 → 用手机扫码。大约 5 分钟。", "Next: install DSH on the computer → open the pairing QR code → scan it with your phone. About 5 minutes."), L.t("接下来三步：在电脑装好 DSH → 打开配对二维码 → 在桌面版里截屏识别或粘贴邀请文本。大约 5 分钟。", "Next: install DSH on the computer → open the pairing QR code → capture it from the screen or paste the invite text in the desktop app. About 5 minutes.")), "info",
        Modifier.padding(horizontal = 16.dp))
}

// ---------- 2. 安装 ----------
@Composable
private fun GuideInstall() {
    val ctx = LocalContext.current
    var os by rememberSaveable { mutableStateOf("unix") }
    GuideHero(Icons.Default.Computer, L.t("在电脑 / 服务器上安装 DSH", "Install DSH on your computer or server"),
        L.t("一键脚本会装 Node.js 22（如缺）、DSH 本体和移动端插件 dsh-mobile-plugin，并生成启动脚本。重复运行是安全的，不会动已有配对。",
            "The one-line script installs Node.js 22 (if missing), DSH and the mobile plugin dsh-mobile-plugin, and writes a start script. Safe to re-run; existing pairings are kept."))
    PluginRequiredCard(ctx)
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillChip("Linux / macOS", os == "unix", { os = "unix" }, leading = { Icon(Icons.Default.Terminal, null, Modifier.size(16.dp)) })
        PillChip("Windows", os == "win", { os = "win" }, leading = { Icon(Icons.Default.DesktopWindows, null, Modifier.size(16.dp)) })
    }
    if (os == "unix") {
        CmdLabel(L.t("终端里以普通用户运行（不要 sudo 整个脚本）：", "Run in a terminal as a normal user (don't sudo the whole script):"))
        CompanionCmdBox(ctx, Onboarding.unixInstall())
        CmdLabel(L.t("jsDelivr 打不开时用 GitHub：", "If jsDelivr is unreachable, use GitHub:"))
        CompanionCmdBox(ctx, Onboarding.unixInstall(github = true))
        CmdLabel(L.t("可选参数：-s -- --systemd（Linux 常驻）、--port 3080", "Options: -s -- --systemd (Linux, keep running), --port 3080"))
    } else {
        CmdLabel(L.t("普通 PowerShell 运行（不需要管理员）：", "Run in a normal PowerShell (no admin needed):"))
        CompanionCmdBox(ctx, Onboarding.windowsInstall())
        CmdLabel(L.t("jsDelivr 打不开时用 GitHub：", "If jsDelivr is unreachable, use GitHub:"))
        CompanionCmdBox(ctx, Onboarding.windowsInstall(github = true))
    }
    PluginOnlySection(ctx)
    Spacer(Modifier.height(8.dp))
    InfoBanner(L.t("必须用 profile 方式启动（dsh web …，一键脚本生成的 start-dsh-mobile 脚本就是）。用无头 node host.js 启动时，宿主设置、模型渠道、插件管理在手机上都用不了。",
        "DSH must run with a profile (dsh web …, which is what the generated start-dsh-mobile script does). Started headless (node host.js), host settings, model channels and plugin management won't work from the phone."), "warn",
        Modifier.padding(horizontal = 16.dp))
    CollapsibleSection(L.t("手动启动命令", "Manual start command")) {
        CompanionCmdBox(ctx, Onboarding.startCommand())
        CmdLabel(L.t("启动后电脑浏览器打开 http://127.0.0.1:3080 能看到 DSH 界面即成功。模型渠道的 API Key 写在电脑的 ~/.dsh/.env（OFM_<渠道ID>_KEY=…），不经过手机。",
            "Then open http://127.0.0.1:3080 in the computer's browser to check. Model API keys go in ~/.dsh/.env on the computer (OFM_<CHANNEL_ID>_KEY=…), never through the phone."))
    }
    TextButton(onClick = { openUrl(ctx, if (L.isEn) Onboarding.GUIDE_URL_EN else Onboarding.GUIDE_URL) }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("完整新手指南（GitHub）", "Full beginner guide (GitHub)"))
    }
}

/** 手机连接的硬前提：电脑上的 DSH 装了官方移动端插件。 */
@Composable
private fun PluginRequiredCard(ctx: Context) {
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Extension, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(L.t("必须先装移动端插件", "The mobile plugin is required"), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(AppFlavor.pick(L.t("手机要连上，电脑上的 DSH 必须装 DSH 官方移动端插件 ${Onboarding.PLUGIN_NAME}（作者 ${Onboarding.PLUGIN_AUTHOR}）。没装它，手机扫码也连不上。下面的一键脚本会自动装好，不用另外操作。",
                    "To connect the phone, DSH on the computer must have the official DSH mobile plugin ${Onboarding.PLUGIN_NAME} (by ${Onboarding.PLUGIN_AUTHOR}). Without it the phone can't connect, even after scanning. The one-line script below installs it for you."), L.t("桌面版和手机一样经 DSH 官方移动端插件 ${Onboarding.PLUGIN_NAME}（作者 ${Onboarding.PLUGIN_AUTHOR}）连接，DSH 必须装它，否则配对码也连不上。下面的一键脚本会自动装好，不用另外操作。", "The desktop app connects through the official DSH mobile plugin ${Onboarding.PLUGIN_NAME} (by ${Onboarding.PLUGIN_AUTHOR}), just like the phone; DSH must have it or pairing won't work. The one-line script below installs it for you.")),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { openUrl(ctx, Onboarding.PLUGIN_REPO) }, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                    Text("github.com/WNLUO/dsh-mobile-plugin")
                }
            }
        }
    }
}

/** 已经装好 DSH 的用户：只补装插件 + profile 方式重启；无界面服务器打印配对码。 */
@Composable
private fun PluginOnlySection(ctx: Context) {
    SettingsGroup(L.t("已经装好 DSH？只需装插件", "Already have DSH? Just add the plugin")) {
        StepRow(1, L.t("把插件装进 web profile", "Add the plugin to the web profile"),
            L.t("用的是别的 profile，就把 web 换成它的名字。", "If you use another profile, replace web with its name."))
        CompanionCmdBox(ctx, Onboarding.pluginAdd())
        StepRow(2, L.t("用 profile 方式重启 DSH", "Restart DSH with the profile"),
            L.t("先停掉正在运行的 DSH，再运行下面的命令；插件会随 profile 自动加载。不要用 node host.js 启动。",
                "Stop the running DSH first, then run this; the plugin loads with the profile. Don't start it with node host.js."))
        CompanionCmdBox(ctx, Onboarding.restartCommand())
        StepRow(3, L.t("没有图形界面的服务器：打印配对二维码", "Headless server: print the pairing QR code"),
            L.t("先在插件面板或配置接口里打开远程控制。插件装在 profile 里，命令不一定在 PATH 中，用完整路径：",
                "Turn on remote control first. The plugin lives inside the profile, so the command may not be on PATH; use the full path:"))
        CompanionCmdBox(ctx, Onboarding.pairCommand())
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- 3. 配对 ----------
@Composable
private fun GuidePair() {
    val ctx = LocalContext.current
    GuideHero(Icons.Default.QrCode2, AppFlavor.pick(L.t("连接配对", "Pair your phone"), L.t("连接配对", "Pair this app")),
        AppFlavor.pick(L.t("电脑上打开配对二维码，手机扫一下就连上了。", "Open the pairing QR code on the computer and scan it with the phone."), L.t("DSH 那台电脑上打开配对二维码，桌面版截屏识别或粘贴邀请文本就连上了。", "Open the pairing QR code on the DSH computer, then capture it from the screen or paste the invite text here.")))
    SettingsGroup(L.t("步骤", "Steps")) {
        StepRow(1, L.t("电脑打开配对二维码", "Open the QR code on the computer"),
            L.t("浏览器打开 DSH（http://127.0.0.1:3080）→「移动端」插件面板 → 打开远程控制，配好中转地址或局域网直连，面板会显示二维码。", "Open DSH in a browser (http://127.0.0.1:3080) → Mobile plugin panel → turn on remote control, set a relay or LAN direct; the panel shows a QR code."))
        StepRow(2, L.t("没有图形界面的服务器", "Headless server"), L.t("在终端运行下面的命令，打印二维码和 dshpair:// 邀请文本：", "Run this in a terminal to print the QR code and the dshpair:// invite text:"))
        CompanionCmdBox(ctx, Onboarding.pairCommand())
        StepRow(3, AppFlavor.pick(L.t("手机扫码，或从相册导入截图", "Scan, or import a screenshot"), L.t("截屏识别、图片文件或粘贴邀请文本", "Screen capture, image file or invite text")),
            AppFlavor.pick(L.t("配对页点「扫码配对」；二维码截图已在相册里就点「从相册导入配对码」；也可以粘贴邀请文本。", "Tap \"Scan to pair\"; if the QR screenshot is in your album, tap \"Import pairing code from album\"; or paste the invite text."), L.t("配对页点「扫描屏幕上的二维码」（二维码显示在这台电脑上时）；或「从图片文件识别」、把截图拖进窗口；也可以粘贴邀请文本。", "Use \"Scan a QR code on screen\" when the code is shown on this computer; or \"Recognize from an image file\" / drag a screenshot into the window; or paste the invite text.")))
        // v1.1.6：一台电脑可以配多部手机（插件有设备列表）
        FeatureRow(Icons.Default.Devices, L.t("一台电脑可以配对多部手机", "One computer can pair several phones"),
            L.t("每部手机各扫一次电脑上的配对码（码用过会自动换新）；在电脑端插件面板的设备列表里可以单独解绑某一部。", "Each phone scans the computer's pairing code once (the code refreshes after use); unpair any single phone from the device list in the computer's plugin panel."))
    }
    SettingsGroup(L.t("局域网与中转", "LAN and relay")) {
        FeatureRow(Icons.Default.Wifi, L.t("局域网直连", "LAN direct"), L.t("手机与电脑在同一 Wi-Fi 时最快；连不上先查路由器的 AP 隔离。", "Fastest when phone and computer share Wi-Fi; if it fails, check the router's AP/client isolation."))
        RowDivider()
        FeatureRow(Icons.Default.Public, L.t("中转", "Relay"), L.t("不在同一网络时经中转连接，内容端到端加密，中转看不到。二维码里两种地址都有，App 自动优先直连。", "Used when you're on different networks; end-to-end encrypted so the relay can't read it. The QR code carries both; the app prefers direct."))
    }
    SettingsGroup(L.t("常见报错", "Common errors")) {
        FeatureRow(Icons.Default.Refresh, L.t("配对码错误 / 已过期", "Invalid or expired code"), L.t("一张码只能用一次，过期或用过就回面板刷新二维码再扫。", "Each code works once; if it expired or was used, refresh the QR code in the panel and scan again."))
        RowDivider()
        FeatureRow(Icons.Default.QrCodeScanner, L.t("扫不出来", "Won't scan"), L.t("放大电脑上的二维码，或截图发到手机后用「从相册导入」。", "Enlarge the QR code, or screenshot it to the phone and use album import."))
        RowDivider()
        FeatureRow(Icons.Default.CloudOff, L.t("配对成功但连不上", "Paired but can't connect"), L.t("确认电脑上 DSH 还在运行；之后可在「设备与连接」里对每条线路探活。", "Make sure DSH is still running; later you can probe each route in Devices & links."))
    }
}

// ---------- 4. 可选扩展 ----------
@Composable
private fun GuideExtras() {
    val ctx = LocalContext.current
    GuideHero(Icons.Default.Extension, L.t("可选：服务器扩展", "Optional: server add-ons"),
        L.t("核心功能只需要 DSH + 移动端插件。下面几个按需再装，App 会自动探测，没装时相关页面只显示安装说明。",
            "The core only needs DSH + the mobile plugin. These are optional; the app detects them and shows install steps when they're missing."))
    SettingsGroup(L.t("DSH Mobile Companion 扩展包（Linux）", "DSH Mobile Companion (Linux)")) {
        FeatureRow(Icons.Default.Key, L.t("凭据库", "Credential vault"), L.t("加密保存网站登录，agent 只能代填、读不到密码", "Encrypted site logins; the agent can fill them but never read them"))
        RowDivider()
        FeatureRow(Icons.Default.Terminal, L.t("终端与服务器浏览器", "Terminal and server browser"), L.t("手机上开服务器终端、操作服务器上的 Chromium", "Open a server terminal and drive the server's Chromium from the phone"))
        RowDivider()
        FeatureRow(Icons.Default.Link, L.t("连接器", "Connectors"), L.t("GitHub、Gmail、Google Drive、阿里云盘接给 agent", "GitHub, Gmail, Google Drive and Aliyun Drive for the agent"))
        RowDivider()
        FeatureRow(Icons.Default.Groups, L.t("Agent 管理与协作群", "Agents and agent groups"), L.t("让 Claude Code、Codex、Gemini 等一起分工或各自作答", "Have Claude Code, Codex, Gemini and others split work or answer side by side"))
        CollapsibleSection(L.t("安装命令", "Install command")) {
            CompanionCmdBox(ctx, Onboarding.companionInstall())
            CmdLabel(L.t("jsDelivr 打不开时用 GitHub：", "If jsDelivr is unreachable, use GitHub:"))
            CompanionCmdBox(ctx, Onboarding.companionInstall(github = true))
        }
    }
    SettingsGroup(L.t("消息通道插件 dsh-mobile-channels", "Message channels plugin")) {
        FeatureRow(Icons.Default.Sms, L.t("在 IM 里用 DSH", "Use DSH from chat apps"), L.t("微信、QQ、飞书、钉钉、Telegram 里直接给 DSH 发任务；在 App「消息通道」里配置", "Send tasks to DSH from WeChat, QQ, Feishu, DingTalk or Telegram; set up in Message channels"))
        CollapsibleSection(L.t("安装命令", "Install command")) {
            CompanionCmdBox(ctx, Onboarding.channelsInstall)
            CmdLabel(L.t("装完重启 DSH。", "Restart DSH afterwards."))
        }
    }
    SettingsGroup(L.t("快照与拉取插件 ${Onboarding.DEVTOOLS_NAME}", "Snapshots & Pull plugin ${Onboarding.DEVTOOLS_NAME}")) {
        FeatureRow(Icons.Default.History, L.t("工作区快照与回滚", "Workspace snapshots and rollback"),
            L.t("改坏了能一键滚回改动前的样子：发消息前自动打点（可关），也能手动打点、看差异；回滚前还会自动打点。快照存在电脑的影子仓库里，不碰工作区自己的 .git，不是 git 仓库也能用。",
                "Roll back to how the workspace looked before a change: automatic snapshot before each message you send (can be turned off), manual snapshots and diffs, and a pre-rollback snapshot is always taken. Snapshots live in a shadow repo on the computer, never touching the workspace's own .git; non-git workspaces work too."))
        RowDivider()
        FeatureRow(Icons.Default.Sync, L.t("Git 拉取与推送", "Git pull and push"),
            L.t("手机上拉取远端新提交（只 fast-forward，有冲突留给电脑处理、绝不自动合并），也能把本地提交推上去（永不强推）。",
                "Pull new commits from the phone (fast-forward only; conflicts stay on the computer, never auto-merged) and push local commits (never force-push)."))
        RowDivider()
        FeatureRow(Icons.Default.Extension, L.t("独立插件，不怕移动插件升级覆盖", "Standalone plugin, safe from mobile-plugin upgrades"),
            L.t("它和移动端插件并存、互不覆盖：移动插件每日升级只换它自己那一份，快照和拉取不受影响。装好重启 DSH 后，App 扩展页刷新即可安装「快照与拉取」。",
                "It coexists with the mobile plugin without overwriting it: daily mobile-plugin upgrades only replace that plugin, snapshots and pull keep working. After installing and restarting DSH, pull-to-refresh the app's extension page to install \"Snapshots & Pull\"."))
        CollapsibleSection(L.t("安装命令", "Install command")) {
            CmdLabel(L.t("插件包（tgz）先放进电脑的 ~/.dsh/packages/ 持久目录，再装进 profile：",
                "Put the plugin package (tgz) in ~/.dsh/packages/ on the computer first, then add it to the profile:"))
            CompanionCmdBox(ctx, Onboarding.devtoolsInstall())
            CmdLabel(L.t("装完确认 ~/.dsh/profiles/web/package.json 的 dsh.profile.bundles 里有 ${Onboarding.DEVTOOLS_NAME}（只放进 node_modules 不登记不会装载），然后重启 DSH。一键脚本可带 --with-devtools（Windows：-WithDevtools）自动完成这一步。",
                "Then make sure ${Onboarding.DEVTOOLS_NAME} is listed in dsh.profile.bundles in ~/.dsh/profiles/web/package.json (sitting in node_modules without that entry is never loaded), and restart DSH. The one-line script can do this for you with --with-devtools (Windows: -WithDevtools)."))
        }
    }
    Spacer(Modifier.height(12.dp))
    InfoBanner(L.t("准备好了？点下面「开始配对」。之后可在 设置 → 关于 →「新手引导」重看本页。", "Ready? Tap \"Start pairing\" below. You can reopen this guide from Settings → About → Getting started."), "ok",
        Modifier.padding(horizontal = 16.dp))
}
