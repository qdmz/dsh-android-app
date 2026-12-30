package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * 消息通道（v1.0.10）：管理 DSH 插件 dsh-mobile-channels（企微 / 飞书 / 微信 ClawBot / 钉钉 / Telegram / QQ …）。
 * 全部请求经移动端插件的 extension/data 转发（见 core/MobileChannels.kt）。通道类型来自宿主 /info，
 * 新类型自动出现；这里只给已知类型配图标和品牌色。
 */

/* ───────────────────────── 类型外观 ───────────────────────── */

object McLook {
    fun icon(kind: String): ImageVector = when (ChannelFields.normalize(kind)) {
        "wechat" -> Icons.AutoMirrored.Filled.Chat
        "wecom" -> Icons.Default.BusinessCenter
        "feishu" -> Icons.Default.Flight
        "qq" -> Icons.Default.Forum
        "dingtalk" -> Icons.Default.NotificationsActive
        "telegram" -> Icons.AutoMirrored.Filled.Send
        "yuanbao" -> Icons.Default.AutoAwesome
        else -> Icons.Default.Hub
    }

    fun color(kind: String): Color = when (ChannelFields.normalize(kind)) {
        "wechat" -> Color(0xFF07C160)
        "wecom" -> Color(0xFF2F7CF6)
        "feishu" -> Color(0xFF00B8A9)
        "qq" -> Color(0xFF12B7F5)
        "dingtalk" -> Color(0xFF1677FF)
        "telegram" -> Color(0xFF229ED9)
        "yuanbao" -> Color(0xFF7B61FF)
        else -> Color(0xFF6B7280)
    }

    /** 宿主给的 label 优先；没有时用已知名称；再没有用 kind 本身。 */
    fun label(kind: String, hostLabel: String? = null): String = hostLabel?.takeIf { it.isNotBlank() && it != kind } ?: when (ChannelFields.normalize(kind)) {
        "wechat" -> L.t("微信 ClawBot", "WeChat ClawBot")
        "wecom" -> L.t("企业微信", "WeCom")
        "feishu" -> L.t("飞书", "Feishu / Lark")
        "qq" -> L.t("QQ 机器人", "QQ Bot")
        "dingtalk" -> L.t("钉钉", "DingTalk")
        "telegram" -> "Telegram"
        "yuanbao" -> L.t("元宝 Bot", "Yuanbao Bot")
        else -> kind
    }

    /** 状态 → (文字, ok?)；ok=null 为中性。 */
    fun state(s: String): Pair<String, Boolean?> = when (s) {
        "online" -> L.t("在线", "Online") to true
        "connecting" -> L.t("连接中", "Connecting") to null
        "reconnecting" -> L.t("重连中", "Reconnecting") to null
        "paused" -> L.t("已暂停", "Paused") to null
        "stopped" -> L.t("已停用", "Stopped") to null
        "needs_login" -> L.t("需要登录", "Needs login") to false
        "kicked" -> L.t("被挤下线", "Kicked") to false
        "error" -> L.t("出错", "Error") to false
        "external" -> L.t("官方插件", "Official plugin") to null
        else -> s to null
    }

    fun maturity(m: String): String? = when (m) {
        "beta" -> "Beta"; "skeleton" -> L.t("预览", "Preview"); "external" -> L.t("官方插件", "Official"); else -> null
    }
}

@Composable
fun McKindBadge(kind: String, size: Int = 40) {
    val c = McLook.color(kind)
    Surface(color = c.copy(alpha = 0.14f), shape = RoundedCornerShape((size * 0.3).dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(McLook.icon(kind), null, tint = c, modifier = Modifier.size((size * 0.52).dp)) }
    }
}

/** 错误转人话：认得出的通道 / 权限错误给中文，其余走通用。 */
fun mcErrText(e: Throwable): String {
    val a = e as? ApiError ?: return e.userText()
    return when (a.code) {
        "permission-denied" -> L.t("这台手机没有「写」权限：请在电脑端 DSH 的设备管理里把它改为可写（files.write）后重试", "This phone lacks write permission: grant it files.write in DSH's device manager on the computer, then retry")
        "window-expired" -> L.t("微信 24 小时窗口已过：先在微信里给 ClawBot 发一条消息，再推送", "WeChat's 24-hour window has closed: message the ClawBot in WeChat first, then retry")
        "channel-offline" -> L.t("通道不在线", "Channel is offline")
        "no-approval" -> L.t("这条审批已超时或已被处理", "This approval already expired or was handled")
        "use-official-plugin" -> L.t("QQ 请使用腾讯官方插件 @tencent-connect/dsh-qqbot", "For QQ, use Tencent's official plugin @tencent-connect/dsh-qqbot")
        "sdk-missing" -> L.t("宿主缺少该通道的可选依赖（如飞书 SDK），请在电脑端按插件 README 补装", "The host lacks this channel's optional dependency (e.g. the Feishu SDK); install it per the plugin README")
        "bad-proxy" -> L.t("代理地址格式不对：支持 http:// https:// socks5:// socks5h://，可带 user:pass@", "Bad proxy address: use http:// https:// socks5:// socks5h://, optionally with user:pass@")
        "bad-pin" -> L.t("数字格式不对（4–8 位）", "Wrong format (4–8 digits)")
        else -> listOfNotNull(a.hostMessage.ifBlank { null }, a.chip.ifBlank { null }).joinToString(" · ")
    }
}

/** 列表页与详情页共享的 /info（详情页需要 kind 的登录方式与字段）。 */
object McCache { var info by mutableStateOf<ChannelsInfo?>(null) }

/* ───────────────────────── 列表页 ───────────────────────── */

class McData(val probe: ChannelsProbe, val channels: List<ChannelSummary> = emptyList(),
             val pending: List<ChannelApproval> = emptyList(), val recent: List<ChannelApproval> = emptyList())

@Composable
fun MsgChannelsScreen() {
    val api = AppState.api ?: return
    val host by AppState.host.collectAsState()
    val mc = remember(api) { MobileChannelsApi(api) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader(host?.instanceId) {
        when (val p = mc.probe()) {
            is ChannelsProbe.Ready -> coroutineScope {
                McCache.info = p.info
                val ch = async { mc.channels() }
                val ap = async { try { mc.approvals() } catch (_: Exception) { emptyList<ChannelApproval>() to emptyList() } }
                val (pend, rec) = ap.await()
                McData(p, ch.await(), pend, rec)
            }
            else -> McData(p)
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var integration by remember { mutableStateOf<ChannelKind?>(null) }
    var logs by remember { mutableStateOf<List<ChannelLog>?>(null) }
    var busyIds by remember { mutableStateOf(setOf<String>()) }
    val data = loader.state.data
    val ready = data?.probe as? ChannelsProbe.Ready
    // 轮询：审批 3 秒、通道 6 秒（只在页面可见且插件就绪时）
    LaunchedEffect(ready != null, tab) {
        if (ready == null) return@LaunchedEffect
        while (true) {
            delay(if (tab == 1) 3000 else 6000)
            if (tab == 2) logs = try { mc.logs(limit = 200).sortedByDescending { it.seq } } catch (_: Exception) { logs } else loader.reload(silent = true)
        }
    }
    LaunchedEffect(tab, ready != null) { if (tab == 2 && ready != null && logs == null) logs = try { mc.logs(limit = 200).sortedByDescending { it.seq } } catch (_: Exception) { emptyList() } }
    val readOnly = ready?.info?.readOnly == true
    ScreenScaffold(L.t("消息通道", "Message channels"),
        subtitle = ready?.info?.let { i -> listOfNotNull("dsh-mobile-channels v${i.version}", i.mode.ifBlank { null }).joinToString(" · ") },
        navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { loader.reload(); if (tab == 2) logs = null }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } },
        fab = {
            if (ready != null && tab == 0 && !readOnly) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("添加通道", "Add channel")) })
        }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                data == null && loader.state.loading -> SkeletonList()
                data == null -> ErrorBox(loader.state.error ?: "", loader.state.cause) { loader.reload() }
                else -> MsgChannelsContent(data, tab, { tab = it }, logs, busyIds, readOnly,
                    onRetry = { loader.reload() },
                    onOpen = { c -> Nav.push(Route.MsgChannel(c.id, c.label)) },
                    onToggle = { c, on ->
                        busyIds = busyIds + c.id
                        scope.launch {
                            try { mc.setEnabled(c.id, on); loader.reload(silent = true) } catch (e: Exception) { toast(ctx, mcErrText(e)) }
                            busyIds = busyIds - c.id
                        }
                    },
                    onDecide = { a, ok ->
                        busyIds = busyIds + a.id
                        scope.launch {
                            try { mc.decide(a.id, ok); toast(ctx, if (ok) L.t("已同意", "Approved") else L.t("已拒绝", "Rejected")) } catch (e: Exception) { toast(ctx, mcErrText(e)) }
                            busyIds = busyIds - a.id
                            loader.reload(silent = true)
                        }
                    })
            }
            if (loader.state.loading && data != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
    if (adding && ready != null) AddChannelDialog(ready.info.kinds, onDismiss = { adding = false }) { kind, label ->
        if (kind.external) { adding = false; if (kind.externalIntegration == "qqbot" || kind.kind == "qq") Nav.push(Route.QqBot) else integration = kind; return@AddChannelDialog }
        scope.launch {
            try {
                val r = mc.create(kind.kind, label, emptyMap(), emptyMap(), enable = false)
                val ch = r.o("channel")?.let { MobileChannelsApi.parseChannel(it) }
                adding = false
                loader.reload(silent = true)
                if (ch != null) Nav.push(Route.MsgChannel(ch.id, ch.label))
            } catch (e: Exception) { toast(ctx, mcErrText(e)) }
        }
    }
    integration?.let { k -> IntegrationDialog(mc, k) { integration = null } }
}

@Composable
internal fun MsgChannelsContent(
    d: McData, tab: Int, onTab: (Int) -> Unit, logs: List<ChannelLog>?, busy: Set<String>, readOnly: Boolean,
    onRetry: () -> Unit, onOpen: (ChannelSummary) -> Unit, onToggle: (ChannelSummary, Boolean) -> Unit, onDecide: (ChannelApproval, Boolean) -> Unit,
) {
    when (val p = d.probe) {
        is ChannelsProbe.NotInstalled -> McInstallGuide(p.detail, running = false, onRetry = onRetry, presence = p.presence, profile = p.profile)
        is ChannelsProbe.NotRunning -> McInstallGuide(p.detail, running = true, onRetry = onRetry)
        is ChannelsProbe.Ready -> Column(Modifier.fillMaxSize()) {
            if (p.info.standby) InfoBanner(L.t(
                "消息通道正由这台电脑上另一个 DSH 进程运行（pid ${p.info.standbyHolderPid}${if (p.info.standbyHolderProfile.isNotBlank()) "，profile ${p.info.standbyHolderProfile}" else ""}）。请连接那个 DSH 管理，或停掉它，本进程 30 秒内自动接管。",
                "Channels are being run by another DSH process on this computer (pid ${p.info.standbyHolderPid}${if (p.info.standbyHolderProfile.isNotBlank()) ", profile ${p.info.standbyHolderProfile}" else ""}). Manage them there, or stop it and this one takes over within 30 s."), "warn")
            val pend = d.pending.size
            DshTabs(listOf(L.t("通道", "Channels") + " ${d.channels.size}", L.t("待审批", "Approvals") + if (pend > 0) " $pend" else "", L.t("日志", "Logs")), tab, onTab)
            when (tab) {
                0 -> McChannelList(d.channels, p.info, busy, readOnly, onOpen, onToggle)
                1 -> McApprovalList(d.pending, d.recent, d.channels, busy, onDecide)
                else -> McLogList(logs, d.channels)
            }
        }
    }
}

/** 没装 / 没登记 / 没跑：安装命令 + 复制，不报错。 */
@Composable
internal fun McInstallGuide(detail: String, running: Boolean, onRetry: () -> Unit, presence: PluginPresence = PluginPresence.Unknown, profile: String? = null) {
    val ctx = LocalContext.current
    val loaded = !running && presence == PluginPresence.Loaded
    val failed = !running && presence == PluginPresence.Failed
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        EmptyBox(
            when {
                running -> L.t("插件已经登记，但管理接口没有响应：多半是装好后还没重启 DSH，或守护进程形态没在运行。", "The plugin is registered but its admin API didn't answer — DSH probably needs a restart, or the daemon isn't running.")
                loaded -> L.t("消息通道插件已经在这台 DSH 上运行，但没装在移动端插件所在的 profile，所以手机访问不到（service-unknown）。用下面的命令升级到 ${MobileChannels.PLUGIN_VERSION}（会装进正确的 profile，并能自动登记），再重启 DSH。",
                    "The channels plugin is running on this DSH, but it isn't installed in the profile the mobile plugin lives in, so the phone can't reach it (service-unknown). Upgrade to ${MobileChannels.PLUGIN_VERSION} with the command below (it installs into the right profile and self-registers), then restart DSH.")
                failed -> L.t("消息通道插件装上了，但 DSH 加载它失败。请看电脑上 DSH 的启动日志，或用下面的命令重装后重启 DSH。", "The channels plugin is installed but DSH failed to load it. Check DSH's startup log on the computer, or reinstall with the command below and restart DSH.")
                else -> L.t("让企业微信、飞书、微信 ClawBot、钉钉、Telegram、QQ 的消息进 DSH 会话，回复自动回推；审批也能在 IM 里点。", "Bring WeCom, Feishu, WeChat ClawBot, DingTalk, Telegram and QQ messages into DSH sessions, with replies pushed back and approvals in the chat.")
            },
            Icons.Default.Sms,
            when {
                running -> L.t("消息通道插件未运行", "Channels plugin not running")
                loaded -> L.t("插件已运行，但没有登记到手机", "Plugin running but not registered")
                failed -> L.t("消息通道插件加载失败", "Channels plugin failed to load")
                else -> L.t("需要安装消息通道插件", "Channels plugin required")
            })
        if (running) {
            SectionHeader(L.t("在 DSH 所在电脑上重启 DSH", "Restart DSH on the computer"))
            Text(L.t("用你平时启动 DSH 的方式重启（例如 dsh web，或移动宿主的服务）。守护进程形态请检查 systemctl --user status dsh-mobile-channels。", "Restart DSH the way you normally start it (e.g. dsh web, or the mobile host service). For daemon mode check systemctl --user status dsh-mobile-channels."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        SectionHeader(L.t("在 DSH 所在电脑上执行（自动识别 profile）", "Run on the DSH computer (detects the profile)"))
        McCmdBox(MobileChannels.INSTALL_COMMAND)
        Text(L.t("以运行 DSH 的普通用户执行（不要 sudo）。脚本会找出装了移动端插件的 profile 和正在运行的 profile 并装进去。装好后用你平时的方式重启 DSH，再回到这里点「重新检测」。",
            "Run as the user that runs DSH (no sudo). The script finds the profile(s) holding the mobile plugin and the running profile and installs there. Then restart DSH the usual way and tap \"Check again\"."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        SectionHeader(if (profile != null) L.t("或手动装进这台 DSH 的 profile：$profile", "Or install manually into this DSH's profile: $profile") else L.t("或手动装进移动端插件所在的 profile", "Or install manually into the mobile plugin's profile"))
        if (profile == null) {
            Text(L.t("先查移动端插件装在哪个 profile（输出里 profiles/ 后面那一段就是名字）：", "First find which profile holds the mobile plugin (the segment after profiles/ is its name):"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            McCmdBox(MobileChannels.FIND_PROFILE_COMMAND)
        }
        McCmdBox(MobileChannels.manualCommand(profile))
        InfoBanner(L.t("消息通道插件要和移动端插件装在同一个 DSH profile（不一定是 web：无头移动宿主用 mobile，桌面版用 desktop）。这台手机还要有写权限才能改配置、审批。",
            "The channels plugin must be in the same DSH profile as the mobile plugin (not necessarily web: the headless mobile host uses mobile, the desktop app uses desktop). This phone also needs write permission to change settings or approve."), "info")
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRetry) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("重新检测", "Check again")) }
            OutlinedButton(onClick = { mcOpen(ctx, MobileChannels.REPO_URL + "#排错") }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("排错说明", "Troubleshooting")) }
        }
        if (detail.isNotBlank()) Text(L.t("探测结果：", "Probe: ") + detail.trim() + when (presence) {
            PluginPresence.Loaded -> L.t("；运行中插件清单里有 dsh-mobile-channels", "; dsh-mobile-channels is in the running plugin list")
            PluginPresence.Absent -> L.t("；运行中插件清单里没有 dsh-mobile-channels", "; dsh-mobile-channels is not in the running plugin list")
            PluginPresence.Failed -> L.t("；dsh-mobile-channels 加载失败", "; dsh-mobile-channels failed to load")
            PluginPresence.Unknown -> ""
        }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}

/** 命令框 + 明显的「复制」按钮（长命令时图标按钮容易被挤出屏幕）。 */
@Composable
internal fun McCmdBox(cmd: String) {
    val ctx = LocalContext.current
    Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)) {
            androidx.compose.foundation.text.selection.SelectionContainer { Text(cmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = { copyText(ctx, "command", cmd); toast(ctx, L.t("已复制命令", "Command copied")) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                    Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("复制命令", "Copy command"))
                }
            }
        }
    }
}

private fun mcOpen(ctx: Context, url: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} }

@Composable
internal fun McChannelList(list: List<ChannelSummary>, info: ChannelsInfo, busy: Set<String>, readOnly: Boolean,
                           onOpen: (ChannelSummary) -> Unit, onToggle: (ChannelSummary, Boolean) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 96.dp)) {
        if (readOnly) InfoBanner(L.t("宿主插件的管理接口比 App 新（v${info.apiVersion}），只读显示；请升级 App。", "The plugin's admin API (v${info.apiVersion}) is newer than this app — read-only; please update the app."), "warn")
        if (list.isEmpty()) {
            EmptyBox(L.t("点右下角「添加通道」，选择企业微信、飞书、微信 ClawBot 等。", "Tap \"Add channel\" to connect WeCom, Feishu, WeChat ClawBot and more."), Icons.Default.Sms, L.t("还没有通道", "No channels yet"))
            McQqRow(info)
            SectionHeader(L.t("宿主支持的类型", "Types this host supports"))
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
                info.kinds.forEachIndexed { i, k ->
                    if (i > 0) RowDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        McKindBadge(k.kind, 36); Spacer(Modifier.width(12.dp))
                        Text(McLook.label(k.kind, k.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        McLook.maturity(k.maturity)?.let { Tag(it) }
                    }
                }
            }
            return@Column
        }
        list.forEach { c -> McChannelCard(c, info.kind(c.kind), busy.contains(c.id), readOnly, { onOpen(c) }) { onToggle(c, it) } }
        McQqRow(info)
    }
}

/** QQ 走腾讯官方插件：装了（或宿主声明了 qq 类型）就在列表里放一张卡，点进 QQ 配置页（扫码 / AppID）。 */
@Composable
internal fun McQqRow(info: ChannelsInfo) {
    val q = info.raw.o("integrations").o("qqbot")
    if (q == null && info.kind("qq") == null) return
    val st = q.str("state")
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), onClick = { Nav.push(Route.QqBot) }, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            McKindBadge("qq", 44); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(L.t("QQ 机器人", "QQ bot"), style = MaterialTheme.typography.titleMedium)
                Text(L.t("腾讯官方插件", "Tencent official plugin") + (q.str("version").ifBlank { null }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // 宿主插件早于 0.2.2：QQ 页只能提示升级，这里先标出来
            if (!info.qqApi && q != null && st != "not-installed") StatusChip(L.t("需升级插件", "Upgrade plugin"), false)
            else if (st == "needs-config") StatusChip(L.t("去绑定", "Set up"), null)
            else if (st.isBlank()) StatusChip(L.t("查看", "Open"), null)
            else qqStateLabel(st).let { (t, ok) -> StatusChip(t, ok) }
        }
    }
}

@Composable
internal fun McChannelCard(c: ChannelSummary, kind: ChannelKind?, busy: Boolean, readOnly: Boolean, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BadgedBox(badge = { if (c.pendingApprovals > 0) Badge { Text("${c.pendingApprovals}") } }) { McKindBadge(c.kind, 44) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(McLook.label(c.kind, kind?.label) + " · " + c.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Switch(checked = c.enabled, onCheckedChange = onToggle, enabled = !readOnly && c.state != "external")
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val (t, ok) = McLook.state(if (!c.enabled && c.state == "stopped") "stopped" else c.state)
            StatusChip(t, ok)
            if (c.windowOpen == false) StatusChip(L.t("24h 窗口已过", "24h window closed"), false)
            Spacer(Modifier.weight(1f))
            Text("↓${c.countIn}  ↑${c.countOut}" + (if (c.countErr > 0) "  ⚠${c.countErr}" else "") + "  · " + L.t("${c.sessions} 个会话", "${c.sessions} sessions"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val note = c.error.ifBlank { c.hint }
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = if (c.error.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun McApprovalList(pending: List<ChannelApproval>, recent: List<ChannelApproval>, channels: List<ChannelSummary>, busy: Set<String>, onDecide: (ChannelApproval, Boolean) -> Unit) {
    val byId = channels.associateBy { it.id }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
        if (pending.isEmpty()) EmptyBox(L.t("IM 里的会话要执行需审批的工具时会出现在这里，也可以直接在 IM 里回复同意 / 拒绝。", "When an IM session wants to run a tool that needs approval it shows up here — you can also answer in the chat."),
            Icons.Default.VerifiedUser, L.t("没有待审批", "Nothing to approve"))
        pending.forEach { a ->
            val ch = byId[a.channelId]
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    McKindBadge(ch?.kind ?: "", 36); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.toolName.ifBlank { L.t("工具调用", "Tool call") }, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
                        Text((ch?.label ?: a.channelId) + (if (a.createdAt > 0) " · " + formatTime(a.createdAt) else ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (a.expiresAt > 0) Text(L.t("到期 ", "Expires ") + formatTime(a.expiresAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (a.reason.isNotBlank()) Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(a.reason, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    val b = busy.contains(a.id)
                    OutlinedButton(onClick = { onDecide(a, false) }, enabled = !b, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(L.t("拒绝", "Reject")) }
                    Button(onClick = { onDecide(a, true) }, enabled = !b) { Text(L.t("同意", "Approve")) }
                }
            }
        }
        if (recent.isNotEmpty()) {
            SectionHeader(L.t("最近已处理", "Recently decided"))
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
                recent.take(20).forEachIndexed { i, a ->
                    if (i > 0) RowDivider(16.dp)
                    val (t, ok) = when (a.outcome) {
                        "allowed-once" -> L.t("已同意", "Approved") to true
                        "rejected" -> L.t("已拒绝", "Rejected") to false
                        else -> L.t("已取消", "Cancelled") to null
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.toolName.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                            Text(listOfNotNull(byId[a.channelId]?.label ?: a.channelId, deciderLabel(a.decidedBy), a.createdAt.takeIf { it > 0 }?.let { formatTime(it) }).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(t, ok)
                    }
                }
            }
        }
    }
}

private fun deciderLabel(d: String): String? = when {
    d.isBlank() -> null
    d == "app" -> L.t("App", "App")
    d.startsWith("im:") -> L.t("IM 里", "in IM")
    d == "timeout" -> L.t("超时", "timed out")
    else -> d
}

@Composable
internal fun McLogList(logs: List<ChannelLog>?, channels: List<ChannelSummary>) {
    val byId = channels.associateBy { it.id }
    if (logs == null) { SkeletonList(); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
        if (logs.isEmpty()) { EmptyBox(L.t("还没有日志", "No logs yet"), Icons.AutoMirrored.Filled.Notes); return@Column }
        Text(L.t("凭据字段已由插件打码。最新在上。", "Credential fields are masked by the plugin. Newest first."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
            logs.take(300).forEachIndexed { i, l -> if (i > 0) RowDivider(16.dp); McLogRow(l, byId[l.channel]?.label) }
        }
    }
}

@Composable
internal fun McLogRow(l: ChannelLog, channelLabel: String?) {
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    val c = when (l.level) { "error" -> sem.danger; "warn" -> sem.warn; else -> MaterialTheme.colorScheme.outline }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Box(Modifier.padding(top = 6.dp).size(7.dp).background(c, androidx.compose.foundation.shape.CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l.event, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatTime(l.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val sub = listOfNotNull(channelLabel ?: l.channel.ifBlank { null }, l.detail.ifBlank { null }).joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* ───────────────────────── 添加 / 官方插件集成 ───────────────────────── */

@Composable
private fun AddChannelDialog(kinds: List<ChannelKind>, onDismiss: () -> Unit, onCreate: (ChannelKind, String) -> Unit) {
    var pick by remember { mutableStateOf<ChannelKind?>(null) }
    var label by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (pick == null) L.t("选择通道类型", "Choose a channel type") else McLook.label(pick!!.kind, pick!!.label)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                val p = pick
                if (p == null) kinds.forEach { k ->
                    ListItem(headlineContent = { Text(McLook.label(k.kind, k.label)) },
                        supportingContent = { Text(loginText(k), style = MaterialTheme.typography.labelSmall) },
                        leadingContent = { McKindBadge(k.kind, 36) },
                        trailingContent = { McLook.maturity(k.maturity)?.let { Tag(it) } },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clip12().clickableCompat { if (k.external) onCreate(k, "") else { pick = k; label = McLook.label(k.kind, k.label) } })
                } else {
                    Text(loginText(p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(label, { label = it }, label = { Text(L.t("名称", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(L.t("创建后在详情页填写凭据或扫码。", "Fill in credentials or scan the QR on the next page."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        },
        confirmButton = { if (pick != null) TextButton(enabled = !busy, onClick = { busy = true; onCreate(pick!!, label) }) { Text(L.t("创建", "Create")) } },
        dismissButton = { TextButton(enabled = !busy, onClick = { if (pick != null) pick = null else onDismiss() }) { Text(if (pick != null) L.t("上一步", "Back") else L.t("取消", "Cancel")) } })
}

private fun loginText(k: ChannelKind): String = when {
    k.external -> L.t("使用官方插件，点开看安装方法", "Uses the official plugin — tap for install steps")
    k.login == "qr" -> L.t("手机扫码绑定", "Bind by scanning a QR code")
    k.login == "both" -> L.t("扫码创建，或填写凭据", "Scan to create, or enter credentials")
    else -> L.t("填写开放平台凭据", "Enter platform credentials")
}

private fun Modifier.clip12(): Modifier = this.then(Modifier.clip(RoundedCornerShape(12.dp)))
private fun Modifier.clickableCompat(onClick: () -> Unit): Modifier = this.then(Modifier.clickable(onClick = onClick))

@Composable
private fun IntegrationDialog(mc: MobileChannelsApi, k: ChannelKind, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val id = k.externalIntegration ?: k.kind
    val loader = rememberLoader(id) { mc.integration(id) }
    AlertDialog(onDismissRequest = onDismiss, icon = { McKindBadge(k.kind, 40) }, title = { Text(McLook.label(k.kind, k.label)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                val j = loader.state.data
                when {
                    j == null && loader.state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    j == null -> Text(loader.state.cause?.let { mcErrText(it) } ?: "", color = MaterialTheme.colorScheme.error)
                    else -> {
                        val st = j.str("state")
                        StatusChip(when (st) { "active" -> L.t("已启用", "Active"); "not-installed" -> L.t("未安装", "Not installed"); "needs-config" -> L.t("待配置", "Needs config"); else -> st }, if (st == "active") true else if (st == "failed") false else null)
                        j.str("hint").ifBlank { null }?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp)) }
                        val ins = j.o("install")
                        listOf(ins.str("command"), ins.str("commandMirror"), ins.str("script")).filter { it.isNotBlank() }.forEach { cmd ->
                            Box(Modifier.padding(vertical = 2.dp)) { CompanionCmdBox(ctx, cmd) }
                        }
                        ins.str("then").ifBlank { null }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
                        ins.str("docs").ifBlank { null }?.let { url -> TextButton(onClick = { mcOpen(ctx, url) }) { Text(L.t("官方文档", "Official docs")) } }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(L.t("关闭", "Close")) } })
}

/* ───────────────────────── 详情页 ───────────────────────── */

class McDetail(val summary: ChannelSummary, val config: JsonObject, val hasSecrets: List<String>, val sessions: List<JsonObject>, val logs: List<ChannelLog>, val access: JsonObject?)

@Composable
fun MsgChannelScreen(id: String, title: String) {
    val api = AppState.api ?: return
    val mc = remember(api) { MobileChannelsApi(api) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (McCache.info == null) LaunchedEffect(Unit) { (try { mc.probe() } catch (_: Exception) { null } as? ChannelsProbe.Ready)?.let { McCache.info = it.info } }
    val loader = rememberLoader(id) {
        coroutineScope {
            val d = async { mc.channel(id) }
            val s = async { try { mc.sessions(id) } catch (_: Exception) { emptyList() } }
            val l = async { try { mc.logs(channel = id, limit = 30).sortedByDescending { it.seq } } catch (_: Exception) { emptyList() } }
            val a = async { try { mc.access(id) } catch (_: Exception) { null } }
            val j = d.await()
            McDetail(MobileChannelsApi.parseChannel(j.o("channel") ?: jsonOf()), j.o("config") ?: jsonOf(), j.strs("hasSecrets"), s.await(), l.await(), a.await())
        }
    }
    var login by remember { mutableStateOf<ChannelLogin?>(null) }
    var pairCode by remember { mutableStateOf<JsonObject?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 扫码轮询：2 秒一次，直到终止态；确认后刷新详情
    LaunchedEffect(login != null && login?.terminal == false) {
        while (login != null && login?.terminal == false) {
            delay(2000)
            try { login = mc.loginPoll(id) ?: login } catch (_: Exception) { }
            if (login?.state == "confirmed") loader.reload(silent = true)
        }
    }
    DisposableEffect(id) { onDispose { if (login != null && login?.terminal == false) scope.launch { try { mc.loginCancel(id) } catch (_: Exception) {} } } }
    val d = loader.state.data
    val kind = d?.summary?.kind?.let { McCache.info?.kind(it) }
    ScreenScaffold(d?.summary?.label ?: title, subtitle = d?.summary?.let { McLook.label(it.kind, kind?.label) + " · " + it.id },
        actions = {
            IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            IconButton(onClick = { confirmDelete = true }, enabled = d != null) { Icon(Icons.Default.DeleteOutline, L.t("删除", "Delete")) }
        }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                d == null && loader.state.loading -> SkeletonList()
                d == null -> ErrorBox(loader.state.error ?: "", loader.state.cause) { loader.reload() }
                else -> McDetailContent(d, kind, login, pairCode, busy,
                    onToggle = { on -> scope.launch { busy = true; try { mc.setEnabled(id, on); loader.reload(silent = true) } catch (e: Exception) { toast(ctx, mcErrText(e)) }; busy = false } },
                    onStartQr = { scope.launch { try { login = mc.loginStart(id) } catch (e: Exception) { toast(ctx, mcErrText(e)) } } },
                    onCancelQr = { scope.launch { try { mc.loginCancel(id) } catch (_: Exception) {}; login = null } },
                    onPin = { pin -> scope.launch { try { login = mc.loginPin(id, pin) ?: login } catch (e: Exception) { toast(ctx, mcErrText(e)) } } },
                    onSave = { label, cfg, sec -> scope.launch {
                        busy = true
                        try { mc.update(id, label, cfg, sec); toast(ctx, L.t("已保存，通道会自动重连", "Saved — the channel reconnects")); loader.reload(silent = true) } catch (e: Exception) { toast(ctx, mcErrText(e)) }
                        busy = false
                    } },
                    onAccessMode = { mode -> scope.launch {
                        try {
                            val cur = d.access ?: jsonOf()
                            val body = kotlinx.serialization.json.buildJsonObject { cur.forEach { (k, v) -> if (k != "ok") put(k, v) }; put("mode", JsonPrimitive(mode)) }
                            mc.setAccess(id, body); loader.reload(silent = true)
                        } catch (e: Exception) { toast(ctx, mcErrText(e)) }
                    } },
                    onPairCode = { scope.launch { try { pairCode = mc.pairCode(id) } catch (e: Exception) { toast(ctx, mcErrText(e)) } } },
                    onTest = { key, target, text -> scope.launch { try { mc.test(id, key, target, text); toast(ctx, L.t("已发送", "Sent")) } catch (e: Exception) { toast(ctx, mcErrText(e)) } } },
                    onOpenSession = { s -> s.str("sessionId").ifBlank { null }?.let { Nav.push(Route.Chat(it, s.str("title"))) } },
                )
            }
            if (loader.state.loading && d != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
    if (confirmDelete) ConfirmDialog(L.t("删除通道", "Delete channel"), L.t("同时删除它的凭据与会话映射（DSH 里的会话本身保留）。", "Its credentials and session mappings are removed too (the DSH sessions stay)."),
        L.t("删除", "Delete"), danger = true, onDismiss = { confirmDelete = false }) {
        confirmDelete = false
        scope.launch { try { mc.delete(id); toast(ctx, L.t("已删除", "Deleted")); Nav.pop() } catch (e: Exception) { toast(ctx, mcErrText(e)) } }
    }
}

@Composable
internal fun McDetailContent(
    d: McDetail, kind: ChannelKind?, login: ChannelLogin?, pairCode: JsonObject?, busy: Boolean,
    onToggle: (Boolean) -> Unit, onStartQr: () -> Unit, onCancelQr: () -> Unit, onPin: (String) -> Unit,
    onSave: (String?, Map<String, String>, Map<String, String>) -> Unit, onAccessMode: (String) -> Unit, onPairCode: () -> Unit,
    onTest: (String, String?, String) -> Unit, onOpenSession: (JsonObject) -> Unit,
) {
    val c = d.summary
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 32.dp)) {
        // 头部
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                McKindBadge(c.kind, 48); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.label, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        val (t, ok) = McLook.state(c.state); StatusChip(t, ok)
                        McLook.maturity(kind?.maturity ?: "")?.let { Tag(it) }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Switch(c.enabled, onToggle)
            }
            val note = c.error.ifBlank { c.hint }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = if (c.error.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            val st = c.raw.o("status")
            val extras = listOfNotNull(
                st.str("username").ifBlank { null }?.let { "@$it" },
                st.str("botId").ifBlank { null }?.let { "bot $it" },
                if (st.bool("privacyMode")) L.t("隐私模式：群里只收 @ / 命令 / 回复", "Privacy mode: in groups only @mentions / commands / replies") else null,
                st.str("proxy").ifBlank { null }?.let { L.t("代理 ", "Proxy ") + it },
            )
            if (extras.isNotEmpty()) Text(extras.joinToString(" · "), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 10.dp)) {
                StatPillMini(L.t("收到", "In"), "${c.countIn}", Modifier.weight(1f)); StatPillMini(L.t("发出", "Out"), "${c.countOut}", Modifier.weight(1f))
                StatPillMini(L.t("错误", "Errors"), "${c.countErr}", Modifier.weight(1f)); StatPillMini(L.t("会话", "Sessions"), "${c.sessions}", Modifier.weight(1f))
            }
        }
        if (c.windowOpen == false) InfoBanner(L.t("微信 24 小时窗口已过：回复和推送会失败。先在微信里给 ClawBot 发一条消息即可重新打开。", "WeChat's 24-hour window has closed: replies and pushes will fail. Send the ClawBot any message in WeChat to reopen it."), "warn")
        if (kind?.external == true) InfoBanner(L.t("这个通道由官方插件管理，请在电脑端按官方说明配置。", "This channel is managed by the official plugin; configure it on the computer."), "info")

        // 扫码
        val qrCapable = kind?.supportsQr ?: (ChannelFields.normalize(c.kind) in setOf("wechat", "wecom", "feishu"))
        if (qrCapable) {
            SectionHeader(if (ChannelFields.normalize(c.kind) == "wechat") L.t("扫码绑定微信", "Bind WeChat by QR") else L.t("扫码创建 / 绑定", "Create / bind by QR"))
            McQrCard(c.kind, login, onStartQr, onCancelQr, onPin, bound = d.hasSecrets.isNotEmpty())
        }

        // 配置
        val fields = ChannelFields.forKind(kind, c.kind)
        if (kind?.external != true && (fields.isNotEmpty() || kind?.supportsCredentials != false)) {
            SectionHeader(L.t("配置", "Configuration"))
            McConfigForm(c, fields, d.config, d.hasSecrets, busy, onSave)
        }

        // 准入
        SectionHeader(L.t("谁可以对话", "Who can talk to it"))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(14.dp)) {
            val mode = d.access?.str("mode")?.ifBlank { null } ?: c.accessMode
            val modes = listOf("pairing" to L.t("配对码", "Pair code"), "allowlist" to L.t("白名单", "Allowlist"), "open" to L.t("所有人", "Anyone"), "disabled" to L.t("关闭", "Off"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                modes.forEach { (m, t) -> FilterChip(selected = mode == m, onClick = { onAccessMode(m) }, label = { Text(t, fontSize = 13.sp) }) }
            }
            Text(L.t("主人 ${c.owners} 人 · 已放行 ${c.allowed} 人", "${c.owners} owner(s) · ${c.allowed} allowed"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            if (mode == "open") Text(L.t("任何人都能让 DSH 执行任务，不建议在群里使用。", "Anyone can make DSH run tasks — not recommended in groups."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = onPairCode) { Icon(Icons.Default.Password, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("生成配对码", "New pair code")) }
                pairCode?.let { p ->
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(p.str("code"), style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                        if (p.long("expiresAt") > 0) Text(L.t("有效至 ", "Valid until ") + formatTime(p.long("expiresAt")), style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = { copyText(ctx, "code", p.str("code")); toast(ctx, L.t("已复制", "Copied")) }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp)) }
                }
            }
            if (pairCode != null) Text(L.t("让对方在 IM 里把这 8 位数字发给机器人即可加入（一次性）。", "Have them send these 8 digits to the bot in the IM to join (one-time)."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // 会话
        if (d.sessions.isNotEmpty()) {
            SectionHeader(L.t("会话", "Sessions"))
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
                d.sessions.forEachIndexed { i, s ->
                    if (i > 0) RowDivider()
                    NavRow(Icons.Default.Forum, s.str("title").ifBlank { s.str("routeKey") }, s.long("lastAt").takeIf { it > 0 }?.let { formatTime(it) }) { onOpenSession(s) }
                }
            }
        }

        // 测试推送
        if (kind?.cap("proactive") != false && kind?.external != true) {
            SectionHeader(L.t("测试推送", "Test send"))
            McTestSend(c.kind, onTest)
        }

        // 日志
        if (d.logs.isNotEmpty()) {
            SectionHeader(L.t("最近日志", "Recent logs"))
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp)) {
                d.logs.take(30).forEachIndexed { i, l -> if (i > 0) RowDivider(16.dp); McLogRow(l, null) }
            }
        }
    }
}

@Composable
private fun StatPillMini(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 扫码卡：本地把 qrContent 渲染成二维码；微信需要时输入手机上显示的数字。 */
@Composable
internal fun McQrCard(kind: String, login: ChannelLogin?, onStart: () -> Unit, onCancel: () -> Unit, onPin: (String) -> Unit, bound: Boolean) {
    val isWx = ChannelFields.normalize(kind) == "wechat"
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(16.dp)) {
        if (login == null || login.state == "cancelled") {
            Text(if (isWx) L.t("用已开通 ClawBot 插件的微信扫码；扫码人自动成为主人，通道自动上线。", "Scan with a WeChat account that has the ClawBot plugin; the scanner becomes the owner and the channel goes online.")
                else L.t("用手机 App 扫码，自动创建机器人 / 应用并填好凭据。", "Scan with the mobile app to create the bot/app and fill in credentials automatically."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onStart, modifier = Modifier.padding(top = 10.dp)) {
                Icon(Icons.Default.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(if (bound) L.t("重新扫码", "Scan again") else L.t("开始扫码", "Show QR code"))
            }
            return@DshCard
        }
        val stateText = when (login.state) {
            "waiting" -> L.t("等待扫码", "Waiting for scan")
            "scanned" -> L.t("已扫码，请在手机上确认", "Scanned — confirm on the phone")
            "needs_pin" -> L.t("请输入手机上显示的数字", "Enter the number shown on the phone")
            "pin_submitted" -> L.t("已提交，等待确认", "Submitted, waiting")
            "confirmed" -> L.t("绑定成功", "Bound")
            "expired" -> L.t("二维码已过期", "QR code expired")
            "already_bound" -> L.t("该微信已绑定在别的宿主", "This WeChat is already bound to another host")
            "error" -> L.t("出错", "Error")
            else -> login.state
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip(stateText, when (login.state) { "confirmed" -> true; "expired", "already_bound", "error" -> false; else -> null })
            Spacer(Modifier.weight(1f))
            if (!login.terminal) TextButton(onClick = onCancel) { Text(L.t("取消", "Cancel")) }
            else if (login.state != "confirmed") TextButton(onClick = onStart) { Text(L.t("重新开始", "Restart")) }
        }
        if (login.qrContent.isNotBlank() && login.state in setOf("waiting", "scanned", "needs_pin", "pin_submitted")) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { QrImage(login.qrContent, 220) }
            if (login.refreshes > 0) Text(L.t("二维码已自动刷新 ${login.refreshes} 次", "QR refreshed ${login.refreshes} time(s)"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        val hint = login.error.ifBlank { login.hint }
        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall, color = if (login.error.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (login.needsPin) {
            var pin by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                OutlinedTextField(pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, label = { Text("PIN") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 4.sp))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onPin(pin) }, enabled = pin.length in 4..8) { Text(L.t("提交", "Submit")) }
            }
        }
    }
}

private fun targetHint(kind: String, key: String): String = when (ChannelFields.normalize(kind) to key) {
    "telegram" to "chatId" -> L.t("私聊 = 用户数字 id，群为负数", "DM = numeric user id, groups are negative")
    "dingtalk" to "userId" -> L.t("员工 userId（单聊）", "Staff userId (1:1)")
    "dingtalk" to "chatId" -> L.t("群 openConversationId（cid…）", "Group openConversationId (cid…)")
    else -> key
}

/** 本地二维码（zxing 编码 + Canvas 画格子，不依赖 Bitmap）。 */
@Composable
fun QrImage(content: String, sizeDp: Int) {
    val matrix = remember(content) {
        try {
            com.google.zxing.qrcode.QRCodeWriter().encode(content, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 0, com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M))
        } catch (_: Exception) { null }
    }
    Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
        Box(Modifier.padding(12.dp)) {
            if (matrix == null) Text(content, color = Color.Black, modifier = Modifier.size(sizeDp.dp))
            else Canvas(Modifier.size(sizeDp.dp)) {
                val n = matrix.width
                val cell = size.width / n
                for (y in 0 until n) for (x in 0 until n) if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

/** 配置表单：普通字段预填当前值；凭据字段只写（宿主只告诉我们哪些已设置）。未知类型给通用键值编辑。 */
@Composable
internal fun McConfigForm(c: ChannelSummary, fields: List<ChannelField>, config: JsonObject, hasSecrets: List<String>, busy: Boolean,
                          onSave: (String?, Map<String, String>, Map<String, String>) -> Unit) {
    var label by remember(c.id, c.label) { mutableStateOf(c.label) }
    val values = remember(c.id, config) { mutableStateMapOf<String, String>().apply { fields.filter { !it.secret }.forEach { f -> put(f.key, config.str(f.key).ifBlank { config[f.key]?.let { e -> (e as? JsonPrimitive)?.content } ?: "" }) } } }
    val secrets = remember(c.id) { mutableStateMapOf<String, String>() }
    // 通用：额外的键值（未知类型或想加字段时）
    val extra = remember(c.id) { mutableStateListOf<Triple<String, String, Boolean>>() }
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(14.dp)) {
        OutlinedTextField(label, { label = it }, label = { Text(L.t("名称", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        fields.forEach { f ->
            Spacer(Modifier.height(8.dp))
            if (f.secret) {
                val set = f.key in hasSecrets
                OutlinedTextField(secrets[f.key] ?: "", { secrets[f.key] = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(L.t(f.labelZh, f.labelEn)) }, visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text(if (set) L.t("留空不修改", "Leave blank to keep") else L.t("未设置", "Not set")) },
                    leadingIcon = { Icon(if (set) Icons.Default.Lock else Icons.Default.LockOpen, null, Modifier.size(18.dp)) },
                    supportingText = { Text(listOfNotNull(if (set) L.t("✓ 已设置 · 留空不修改", "✓ Set · leave blank to keep") else L.t("未设置", "Not set"), L.t(f.hintZh, f.hintEn).ifBlank { null }).joinToString(" · ")) })
            } else if (f.options.isNotEmpty()) {
                Text(L.t(f.labelZh, f.labelEn), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    f.options.forEach { o -> FilterChip(selected = (values[f.key] ?: "").ifBlank { f.options.first() } == o, onClick = { values[f.key] = o }, label = { Text(o) }) }
                }
                if (f.hintZh.isNotBlank()) Text(L.t(f.hintZh, f.hintEn), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedTextField(values[f.key] ?: "", { values[f.key] = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(L.t(f.labelZh, f.labelEn)) }, supportingText = L.t(f.hintZh, f.hintEn).ifBlank { null }?.let { h -> { Text(h) } })
            }
        }
        if (fields.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(L.t("这个类型 App 还不认识：可以按插件文档填写键值。", "The app doesn't know this type yet — enter keys per the plugin docs."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hasSecrets.isNotEmpty()) Text(L.t("已设置的凭据：", "Credentials set: ") + hasSecrets.joinToString(", "), style = MaterialTheme.typography.labelSmall)
            config.entries.filter { it.value is JsonPrimitive }.forEach { (k, v) -> KeyValue(k, (v as JsonPrimitive).content, mono = true) }
        }
        extra.forEachIndexed { i, (k, v, sec) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                OutlinedTextField(k, { extra[i] = Triple(it.trim(), v, sec) }, label = { Text(L.t("键", "Key")) }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                OutlinedTextField(v, { extra[i] = Triple(k, it, sec) }, label = { Text(if (sec) L.t("凭据值", "Secret") else L.t("值", "Value")) }, singleLine = true, modifier = Modifier.weight(1.4f),
                    visualTransformation = if (sec) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
                IconButton(onClick = { extra.removeAt(i) }) { Icon(Icons.Default.Close, null, Modifier.size(18.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { extra.add(Triple("", "", true)) }) { Text(L.t("+ 凭据字段", "+ Secret")) }
            TextButton(onClick = { extra.add(Triple("", "", false)) }) { Text(L.t("+ 配置项", "+ Setting")) }
            Spacer(Modifier.weight(1f))
            Button(enabled = !busy, onClick = {
                val cfg = LinkedHashMap<String, String>()
                fields.filter { !it.secret }.forEach { f -> val v = values[f.key] ?: ""; if (v != config.str(f.key)) cfg[f.key] = v }
                val sec = LinkedHashMap<String, String>()
                secrets.forEach { (k, v) -> if (v.isNotBlank()) sec[k] = v.trim() }
                extra.forEach { (k, v, s) -> if (k.isNotBlank() && v.isNotBlank()) (if (s) sec else cfg)[k] = v }
                onSave(label.takeIf { it != c.label && it.isNotBlank() }, cfg, sec)
                secrets.clear()
            }) { Text(L.t("保存", "Save")) }
        }
        Text(L.t("凭据只写不读：保存后经加密通道交给宿主，App 不保存、宿主也不会回传明文。", "Credentials are write-only: sent to the host over the encrypted channel; the app keeps no copy and the host never returns them."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun McTestSend(kind: String, onTest: (String, String?, String) -> Unit) {
    var target by remember { mutableStateOf("") }
    val keys = ChannelFields.targetKeys(kind)
    var key by remember(kind) { mutableStateOf(keys.first()) }
    var text by remember { mutableStateOf(com.qdmz.dsh.AppFlavor.pick(L.t("来自 DSH 移动端的测试消息", "Test message from DSH Mobile"), L.t("来自 DSH 桌面版的测试消息", "Test message from DSH Desktop"))) }
    val isWx = ChannelFields.normalize(kind) == "wechat"
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(14.dp)) {
        if (keys.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            keys.forEach { k -> FilterChip(selected = key == k, onClick = { key = k }, label = { Text(k, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }) }
        }
        OutlinedTextField(target, { target = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(L.t("接收人 ", "Recipient ") + key) },
            placeholder = { Text(if (isWx) L.t("留空 = 主人", "Blank = owner") else targetHint(kind, key)) })
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text(L.t("内容", "Text")) }, maxLines = 4)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            Button(onClick = { onTest(key, target, text) }, enabled = text.isNotBlank() && (isWx || target.isNotBlank())) {
                Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("发送", "Send"))
            }
        }
    }
}
