package com.qdmz.dsh.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.ApiError
import com.qdmz.dsh.ui.L
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/* ───────────────────────── 宿主侧问题的人话解释 ───────────────────────── */

/** 一条可以照做的修复步骤；command 非空时卡片上给「复制」。 */
class FixStep(val text: String, val command: String? = null)

/** 一类已知错误的中文说明：标题 + 原因 + 修复步骤。 */
class HostHint(val title: String, val explain: String, val steps: List<FixStep> = emptyList(), val hostSide: Boolean = true)

/** 宿主没有 profile 上下文（无头 host.js 启动、或 profile 补丁把这些行禁掉）时的统一修复步骤。 */
val PROFILE_FIX_STEPS: List<FixStep> get() = listOf(
    FixStep(L.t("在运行 DSH 的电脑 / 服务器上，先停掉当前的 DSH 进程（如果你用的是 node host.js 或 dsh-mobile-plugin 命令启动，就是它）。",
        "On the computer/server running DSH, stop the current DSH process (the one started with node host.js or the dsh-mobile-plugin command).")),
    FixStep(L.t("确认装了 DSH 启动器（版本与插件同一代，例如 0.2.3-alpha.3）：", "Make sure the DSH launcher is installed (same generation as the plugin, e.g. 0.2.3-alpha.3):"), "npm i -g @deepseek-ai/dsh"),
    FixStep(L.t("把移动插件装进 web 这个 profile（已装过可跳过）：", "Install the mobile plugin into the web profile (skip if already installed):"), "dsh plugin --profile web add dsh-mobile-plugin"),
    FixStep(L.t("改用 profile 方式启动（DSH_HOME 保持原来那个目录，配对与会话都在里面，不用重新配对）：",
        "Start DSH with a profile instead (keep the same DSH_HOME — pairing and sessions live there, no re-pairing needed):"),
        "dsh web --no-open --port 3080 --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.patch.yml --patch ~/.dsh/profiles/web/node_modules/dsh-mobile-plugin/cordis.mobile-host.yml"),
    FixStep(L.t("如果本来就是 dsh web 启动的：打开 ~/.dsh/profiles/<profile>/cordis.patch.yml，删掉把 settings、config-editor、plugin-manager 设成 disabled: true 的行，然后重启 DSH。",
        "If DSH already runs via dsh web: open ~/.dsh/profiles/<profile>/cordis.patch.yml, remove rows that set settings, config-editor or plugin-manager to disabled: true, then restart DSH.")),
    FixStep(L.t("重启后回到这里点「重试」。手机端无法远程替你开启这些宿主模块（契约没有对应接口）。",
        "After restarting, come back and tap Retry. The phone cannot enable these host modules remotely (the mobile contract has no endpoint for it).")),
)

/** 按宿主 code / 原文识别已知问题；认不出返回 null。 */
fun hostHintOf(cause: Throwable?): HostHint? {
    val e = cause as? ApiError ?: return when (cause) {
        is java.net.SocketTimeoutException -> HostHint(L.t("等待宿主回应超时", "Timed out waiting for the host"), L.t("手机已经发出请求，但宿主在规定时间内没有回包。可能是电脑休眠、网络卡顿，或宿主正在忙。", "The phone sent the request but the host didn't reply in time. The computer may be asleep, the network congested, or the host busy."), listOf(FixStep(L.t("确认电脑上的 DSH 正在运行、网络正常，稍后点「重试」。", "Make sure DSH is running on the computer and the network is fine, then tap Retry."))), hostSide = false)
        is java.net.UnknownHostException, is java.net.ConnectException -> HostHint(L.t("连不上宿主", "Can't reach the host"), L.t("手机到中转 / 局域网地址的连接没建起来。", "The connection from the phone to the relay / LAN address could not be established."), listOf(FixStep(L.t("检查手机网络；在「设备与连接」里换一条线路，或在电脑上确认 DSH 与中转已连接。", "Check the phone's network; switch route under Devices & connection, or confirm on the computer that DSH is connected to the relay."))), hostSide = false)
        else -> null
    }
    val msg = e.hostMessage
    return when {
        msg.contains("settings service is absent", true) -> if (L.isEn) HostHint("The host has no settings service",
            "DSH on your computer is running without a profile context (typically started headless via node host.js / dsh-mobile-plugin). DSH then disables the settings service (dsh-settings + dsh-config-editor), the plugin manager and hot reload, so host settings, channels, default models and MCP servers cannot be read or written.",
            PROFILE_FIX_STEPS) else HostHint(
            L.t("宿主没有启用「设置服务」", "The host has no settings service enabled"),
            L.t("电脑上的 DSH 没带 profile 上下文运行（典型情况：用 node host.js / dsh-mobile-plugin 命令以无头方式启动），DSH 会自动停用设置服务（dsh-settings + dsh-config-editor）、插件管理器和热重载。于是宿主设置、渠道增删改、默认模型、MCP 服务器都没法读写。", "DSH on the computer is running without a profile context (typically started headless via node host.js / the dsh-mobile-plugin command), so DSH disables the settings service (dsh-settings + dsh-config-editor), the plugin manager and hot reload. Host settings, channel edits, the default model and MCP servers can't be read or written."),
            PROFILE_FIX_STEPS)
        msg.contains("credentials service is absent", true) -> HostHint(
            L.t("宿主没有挂载凭据服务", "The host has no credentials service"),
            L.t("这台 DSH 的组合里没有凭据提供方（例如 @deepseek-ai/dsh-credentials-local），所以写不了 Key。", "This DSH setup has no credentials provider (e.g. @deepseek-ai/dsh-credentials-local), so keys can't be written."),
            PROFILE_FIX_STEPS)
        e.code == "plugin-market-unavailable" && L.isEn -> HostHint("The host's plugin manager is not running",
            "The plugin manager (@deepseek-ai/dsh-plugin-manager) is disabled automatically when DSH runs without a profile context, so installing, removing, enabling or updating plugins is unavailable. The host's 'version too old' message is misleading. Running modules are listed below (read-only).",
            PROFILE_FIX_STEPS)
        e.code == "plugin-market-unavailable" -> HostHint(
            L.t("宿主的插件管理器没有运行", "The host's plugin manager is not running"),
            L.t("插件管理器（@deepseek-ai/dsh-plugin-manager）在没有 profile 上下文时会被 DSH 自动停用，所以安装、卸载、启停、更新插件都做不了。宿主自带的「版本太旧」提示并不准确，多半不是版本问题。下面先列出正在运行的模块（只读）。", "The plugin manager (@deepseek-ai/dsh-plugin-manager) is disabled by DSH without a profile context, so plugins can't be installed, removed, toggled or updated. The host's \"version too old\" message is misleading; it's usually not a version problem. Running modules are listed below (read-only)."),
            PROFILE_FIX_STEPS)
        e.code == "plugin_update_unavailable" || e.code == "plugin_auto_unavailable" -> HostHint(
            L.t("当前宿主不支持插件自更新", "This host doesn't support plugin self-update"),
            L.t("移动插件不是通过 profile 安装的（没有可就地换代的外壳），装了新版也没法立即生效。", "The mobile plugin wasn't installed through a profile (no shell that can hot-swap), so a new version can't take effect immediately."),
            listOf(FixStep(L.t("在电脑上更新插件后重启 DSH：", "Update the plugin on the computer, then restart DSH:"), "dsh plugin --profile web update dsh-mobile-plugin")))
        e.code == "discover-failed" -> HostHint(
            L.t("获取模型清单失败", "Failed to fetch the model list"),
            msg.ifBlank { L.t("宿主代问模型清单时被对方拒绝。", "The provider refused when the host asked for the model list.") } + L.t("\n\n手机端契约不传 API Key：新建渠道时宿主手里没有 Key。可以在下面填 Key 让手机直接获取清单；保存后再按提示把 Key 配到电脑上。", "\n\nThe mobile contract doesn't pass API keys: the host has no key for a new channel. Enter a key below to fetch the list directly from the phone; after saving, configure the key on the computer as instructed."),
            hostSide = false)
        e.httpStatus == 401 || e.code == "unauthorized" || e.code == "device-revoked" || e.code == "device-expired" -> HostHint(
            L.t("设备凭据失效", "Device credential invalid"), L.t("这台手机的授权已失效或被电脑解除。", "This phone's authorization has expired or was revoked on the computer."), listOf(FixStep(L.t("在电脑上打开配对二维码，重新扫码配对。", "Open the pairing QR code on the computer and pair again."))), hostSide = false)
        e.httpStatus == 403 -> HostHint(L.t("这台设备没有这项权限", "This device lacks this permission"), msg.ifBlank { L.t("宿主拒绝了这个操作。", "The host refused this action.") }, listOf(FixStep(L.t("在电脑上的移动插件面板里给这台设备开放对应权限（例如「管理」「配置」）。", "Grant this device the needed permission (e.g. Manage, Configure) in the mobile plugin panel on the computer."))))
        e.isOldHostFeature -> HostHint(
            L.t("宿主版本过旧", "Host version too old"), L.t("电脑上的移动插件还没有快照 / Git 拉取接口，这项功能暂时用不了，其它功能不受影响。", "The mobile plugin on the computer doesn't have the snapshot / Git pull endpoints yet, so this feature is unavailable for now; everything else still works."), listOf(FixStep(L.t("在电脑上把 dsh-mobile-plugin 升到最新版后重启 DSH，再回来重试。", "Upgrade dsh-mobile-plugin to the latest version on the computer and restart DSH, then retry."))))
        e.httpStatus == 404 && (e.code == "not-found" || e.code.isBlank() || e.code == "unknown-endpoint") && msg.contains("Not Found", true) -> HostHint(
            L.t("宿主不支持这个功能", "The host doesn't support this feature"), L.t("电脑上的移动插件版本较旧，没有这个接口。", "The mobile plugin on the computer is outdated and lacks this endpoint."), listOf(FixStep(L.t("在电脑上把 dsh-mobile-plugin 升到最新版后重启 DSH。", "Upgrade dsh-mobile-plugin to the latest version on the computer and restart DSH."))))
        e.httpStatus in listOf(502, 503, 504) && e.code.isBlank() -> HostHint(
            L.t("宿主暂时连不上", "Host temporarily unreachable"), L.t("中转报告宿主不在线或回应超时（HTTP ${e.httpStatus}）。", "The relay reports the host offline or timing out (HTTP ${e.httpStatus})."), listOf(FixStep(L.t("确认电脑上的 DSH 在运行、已连上中转，稍后重试。", "Make sure DSH is running on the computer and connected to the relay, then retry."))), hostSide = false)
        else -> null
    }
}

/** 用户该看到的一句话：认出的问题用中文标题；宿主原话含中文就原样；否则给通用说法。 */
fun friendlyMessage(msg: String, cause: Throwable?): String {
    hostHintOf(cause)?.let { return it.title }
    val raw = (cause as? ApiError)?.hostMessage ?: msg
    return if (raw.any { it.code in 0x4E00..0x9FFF }) msg else if (cause is ApiError) L.t("宿主返回了一个错误（${cause.chip}）", "The host returned an error (${cause.chip})") else msg
}

/** 修复步骤列表（带复制按钮），用在错误卡片里。 */
@Composable
fun FixStepsView(hint: HostHint) {
    val ctx = LocalContext.current
    Text(hint.explain, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    if (hint.steps.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(if (hint.hostSide) L.t("在电脑上这样修复", "Fix it on the computer") else L.t("可以这样处理", "What you can do"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        hint.steps.forEachIndexed { i, s ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(20.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text("${i + 1}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.text, style = MaterialTheme.typography.bodySmall)
                    s.command?.let { cmd ->
                        Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SelectionContainer(Modifier.weight(1f).padding(8.dp)) { Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp) }
                                IconButton(onClick = { copyText(ctx, L.t("命令", "Command"), cmd); toast(ctx, L.t("已复制命令", "Command copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy"), Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ───────────────────────── 骨架屏 ───────────────────────── */

@Composable
fun shimmerBrush(): Brush {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(0f, 1000f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "x")
    return Brush.linearGradient(listOf(base.copy(alpha = 0.55f), base.copy(alpha = 0.25f), base.copy(alpha = 0.55f)),
        start = androidx.compose.ui.geometry.Offset(x - 300f, 0f), end = androidx.compose.ui.geometry.Offset(x, 300f))
}

@Composable
fun SkeletonList(rows: Int = 6, modifier: Modifier = Modifier) {
    val brush = shimmerBrush()
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        repeat(rows) {
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(brush))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(0.9f).height(10.dp).clip(RoundedCornerShape(6.dp)).background(brush))
                    }
                }
            }
        }
    }
}

/* ───────────────────────── 不换行的可滚动标签栏 ───────────────────────── */

@Composable
fun DshTabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    ScrollableTabRow(selectedTabIndex = selected, edgePadding = 12.dp, containerColor = androidx.compose.ui.graphics.Color.Transparent,
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }) {
        titles.forEachIndexed { i, t ->
            Tab(selected = selected == i, onClick = { onSelect(i) },
                text = { Text(t, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal) })
        }
    }
}

/* ───────────────────────── 人话字段视图（替代原始 JSON 树） ───────────────────────── */

/** 常见字段名 → 中文标签。认不出的按 camelCase 拆词显示。 */
private val LABELS get() = mapOf(
    "supported" to L.t("支持", "Supported"), "runningVersion" to L.t("运行中的版本", "Running version"), "installedVersion" to L.t("已安装版本", "Installed version"), "version" to L.t("版本", "Version"), "source" to L.t("来源", "Source"),
    "appliedAt" to L.t("上次应用时间", "Last applied"), "lastApply" to L.t("上次更新结果", "Last update result"), "shellChanged" to L.t("外壳有变化", "Shell changed"), "pendingUpdate" to L.t("待确认的更新", "Pending update"),
    "autoUpdate" to L.t("自动更新", "Auto update"), "autoIntervalMs" to L.t("检查间隔", "Check interval"), "shellApiVersion" to L.t("外壳接口版本", "Shell API version"), "shellLegacy" to L.t("旧外壳", "Old shell"),
    "firstInstallPendingRestart" to L.t("首次安装待重启", "Installed, restart pending"), "installed" to L.t("已安装", "Installed"), "skipped" to L.t("跳过", "Skip"), "state" to L.t("状态", "Status"), "status" to L.t("状态", "Status"),
    "beforeVersion" to L.t("更新前版本", "Previous version"), "swapped" to L.t("已换代", "Swapped"), "retryable" to L.t("可重试", "Retryable"), "restartRequired" to L.t("需要重启", "Restart required"), "refreshRequired" to L.t("需要刷新", "Refresh required"),
    "rolledBack" to L.t("已回滚", "Rolled back"), "runningAfterRollback" to L.t("回滚后版本", "Version after rollback"), "failure" to L.t("失败原因", "Failure reason"), "name" to L.t("名称", "Name"), "title" to L.t("标题", "Title"), "id" to "ID",
    "description" to L.t("描述", "Description"), "enabled" to L.t("启用", "Enabled"), "active" to L.t("可用", "Available"), "createdAt" to L.t("创建时间", "Created"), "updatedAt" to L.t("更新时间", "Updated"), "startedAt" to L.t("开始时间", "Started"),
    "finishedAt" to L.t("结束时间", "Ended"), "endedAt" to L.t("结束时间", "Ended"), "nextRunAt" to L.t("下次运行", "Next run"), "lastRunAt" to L.t("上次运行", "Last run"), "scheduledAt" to L.t("计划时间", "Scheduled"),
    "error" to L.t("错误", "Error"), "message" to L.t("信息", "Info"), "code" to L.t("代码", "Code"), "reason" to L.t("原因", "Reason"), "result" to L.t("结果", "Result"), "output" to L.t("输出", "Output"), "prompt" to L.t("提示词", "Prompt"),
    "model" to L.t("模型", "Model"), "provider" to L.t("提供方", "Provider"), "platform" to L.t("平台", "Platform"), "os" to L.t("系统", "System"), "osVersion" to L.t("系统版本", "OS version"), "arch" to L.t("架构", "Architecture"),
    "appVersion" to L.t("插件版本", "Plugin version"), "instanceId" to L.t("实例号", "Instance ID"), "relayUrl" to L.t("中转地址", "Relay URL"), "remoteEnabled" to L.t("远程控制", "Remote control"), "url" to L.t("地址", "Address"),
    "path" to L.t("路径", "Path"), "cwd" to L.t("工作目录", "Working directory"), "branch" to L.t("分支", "Branch"), "count" to L.t("数量", "Count"), "total" to L.t("总数", "Total"), "bytes" to L.t("大小", "Size"), "size" to L.t("大小", "Size"),
    "deviceId" to L.t("设备 ID", "Device ID"), "deviceName" to L.t("设备名", "Device name"), "lastSeenAt" to L.t("最近在线", "Last seen"), "expiresAt" to L.t("到期时间", "Expires"), "authorizedAt" to L.t("授权时间", "Authorized"),
    "renewedAt" to L.t("续期时间", "Renewed"), "credential" to L.t("凭据", "Credential"), "capabilities" to L.t("能力", "Capabilities"), "teamAvailable" to L.t("智能体团队", "Agent team"), "running" to L.t("运行中", "Running"),
    "available" to L.t("可用", "Available"), "ready" to L.t("就绪", "Ready"), "started" to L.t("已启动", "Started"), "detail" to L.t("详情", "Details"), "pid" to L.t("进程号", "PID"), "profile" to L.t("资料", "Profile"),
    "balance" to L.t("余额", "Balance"), "links" to L.t("链接", "Link"), "usageUrl" to L.t("用量页面", "Usage page"), "topUpUrl" to L.t("充值页面", "Top-up page"), "wallets" to L.t("钱包", "Wallet"), "currency" to L.t("币种", "Currency"),
    "contact" to L.t("联系方式", "Contact"), "sessionId" to L.t("会话", "Sessions"), "parentSessionId" to L.t("父会话", "Parent session"), "childSessionId" to L.t("子会话", "Child session"), "turns" to L.t("轮数", "Turns"),
    "tokens" to "Token", "inputTokens" to L.t("输入 Token", "Input tokens"), "outputTokens" to L.t("输出 Token", "Output tokens"), "cost" to L.t("费用", "Cost"), "duration" to L.t("时长", "Duration"), "durationMs" to L.t("耗时", "Elapsed"),
    "kind" to L.t("类型", "Type"), "type" to L.t("类型", "Type"), "mode" to L.t("模式", "Mode"), "timing" to L.t("时间规则", "Schedule rule"), "target" to L.t("目标", "Target"), "repo" to L.t("仓库", "Repository"), "files" to L.t("文件", "Files"),
    "summary" to L.t("摘要", "Summary"), "transport" to L.t("传输方式", "Transport"), "command" to L.t("命令", "Command"), "args" to L.t("参数", "Arguments"), "env" to L.t("环境变量", "Environment"), "headers" to L.t("请求头", "Headers"),
)

fun labelOf(key: String): String = LABELS[key] ?: key.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ')

/** 一个值给人看的写法（布尔 → 是/否，null → —，时间戳 → 日期，ISO 串 → 本地时间）。 */
fun humanValue(key: String?, v: JsonElement?): String = when (v) {
    null, JsonNull -> "—"
    is JsonPrimitive -> when {
        v.isString -> {
            val s = v.content
            val ms = if (s.length in 19..35 && s[4] == '-' && s.contains('T')) isoToMs(s) else 0L
            if (ms > 0) formatFullTime(ms) else s.ifEmpty { L.t("（空）", "(empty)") }
        }
        v.booleanOrNull != null -> if (v.booleanOrNull == true) L.t("是", "Yes") else L.t("否", "No")
        else -> friendlyLeaf(key, v) ?: v.content
    }
    is JsonArray -> if (v.isEmpty()) L.t("（无）", "(none)") else if (v.all { it is JsonPrimitive }) v.joinToString(L.t("、", ", ")) { humanValue(null, it) } else L.t("${v.size} 项", "${v.size} items")
    is JsonObject -> if (v.isEmpty()) L.t("（无）", "(none)") else L.t("${v.size} 项", "${v.size} items")
}

/** 一行标签 + 值；值为布尔时用状态药丸。 */
@Composable
fun LabeledRow(label: String, value: String, ok: Boolean? = null, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(0.38f).padding(end = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (ok != null) Box(Modifier.weight(0.62f)) { StatusChip(value, ok = if (ok) true else null) }
        else SelectionContainer(Modifier.weight(0.62f)) {
            Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = if (mono) FontFamily.Monospace else null)
        }
    }
}

/**
 * 把一个 JSON 对象画成带中文标签的字段卡片：嵌套对象画成小节，对象数组画成子卡片（最多 30 个），
 * 底部一个小小的「原始数据」开关，需要时才看 JSON。
 */
@Composable
fun ReadableData(obj: JsonObject?, modifier: Modifier = Modifier, title: String? = null, hideKeys: Set<String> = emptySet(), showRawToggle: Boolean = true) {
    if (obj == null) return
    var raw by remember { mutableStateOf(false) }
    Card(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp)) }
            if (raw) JsonCodeView(obj) else ReadableFields(obj, hideKeys, 0)
            if (showRawToggle) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { raw = !raw }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(if (raw) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp))
                    Text(if (raw) L.t("收起原始数据", "Hide raw data") else L.t("原始数据", "Raw data"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ReadableFields(obj: JsonObject, hideKeys: Set<String>, depth: Int) {
    obj.forEach { (k, v) ->
        if (k in hideKeys) return@forEach
        when {
            v is JsonObject && v.isNotEmpty() && depth < 3 -> {
                Text(labelOf(k), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                Column(Modifier.padding(start = 10.dp)) { ReadableFields(v, hideKeys, depth + 1) }
            }
            v is JsonArray && v.isNotEmpty() && v.any { it is JsonObject } && depth < 3 -> {
                Text(L.t("${labelOf(k)}（${v.size}）", "${labelOf(k)} (${v.size})"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                v.take(30).forEach { item ->
                    if (item is JsonObject) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(10.dp)) { ReadableFields(item, hideKeys, depth + 1) }
                    } else LabeledRow("•", humanValue(null, item))
                }
                if (v.size > 30) Text(L.t("……共 ${v.size} 项，其余见原始数据", "…${v.size} items in total, see raw data for the rest"), style = MaterialTheme.typography.labelSmall)
            }
            else -> {
                val b = (v as? JsonPrimitive)?.booleanOrNull
                LabeledRow(labelOf(k), if (b != null) (if (b) L.t("是", "Yes") else L.t("否", "No")) else humanValue(k, v), ok = b)
            }
        }
    }
}

/** 彩色强调的信息条（info / ok / warn / error）：语义色容器 + 左侧图标 + 文字 + 可选操作。 */
@Composable
fun InfoBanner(text: String, tone: String = "info", modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    val (bg, fg, accent) = when (tone) {
        "ok" -> Triple(sem.okContainer, sem.onOkContainer, sem.ok)
        "warn" -> Triple(sem.warnContainer, sem.onWarnContainer, sem.warn)
        "error" -> Triple(sem.dangerContainer, sem.onDangerContainer, sem.danger)
        else -> Triple(sem.infoContainer, sem.onInfoContainer, sem.info)
    }
    val icon = when (tone) {
        "ok" -> Icons.Default.CheckCircle
        "warn" -> Icons.Default.WarningAmber
        "error" -> Icons.Default.ErrorOutline
        else -> Icons.Default.Info
    }
    Surface(color = bg, shape = RoundedCornerShape(12.dp), modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Row(Modifier.padding(start = 12.dp, end = if (action != null) 4.dp else 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = fg)
            action?.invoke()
        }
    }
}

/** 统一的圆角图标块（列表行左侧）。 */
@Composable
fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Int = 40) {
    Surface(color = tint.copy(alpha = 0.12f), shape = RoundedCornerShape((size * 0.3).dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.52).dp)) }
    }
}

/** 可点的整行（图标 + 标题 + 副标题 + 尾部；可点且无尾部时显示 ›）。 */
@Composable
fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String? = null, tint: Color = MaterialTheme.colorScheme.primary,
           trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, 40)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        if (trailing != null) trailing()
        else if (onClick != null) Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}
