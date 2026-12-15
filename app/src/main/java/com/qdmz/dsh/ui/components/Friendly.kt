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
import androidx.compose.material.icons.filled.ContentCopy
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
        is java.net.SocketTimeoutException -> HostHint("等待宿主回应超时", "手机已经发出请求，但宿主在规定时间内没有回包。可能是电脑休眠、网络卡顿，或宿主正在忙。", listOf(FixStep("确认电脑上的 DSH 正在运行、网络正常，稍后点「重试」。")), hostSide = false)
        is java.net.UnknownHostException, is java.net.ConnectException -> HostHint("连不上宿主", "手机到中转 / 局域网地址的连接没建起来。", listOf(FixStep("检查手机网络；在「设备与连接」里换一条线路，或在电脑上确认 DSH 与中转已连接。")), hostSide = false)
        else -> null
    }
    val msg = e.hostMessage
    return when {
        msg.contains("settings service is absent", true) -> if (L.isEn) HostHint("The host has no settings service",
            "DSH on your computer is running without a profile context (typically started headless via node host.js / dsh-mobile-plugin). DSH then disables the settings service (dsh-settings + dsh-config-editor), the plugin manager and hot reload, so host settings, channels, default models and MCP servers cannot be read or written.",
            PROFILE_FIX_STEPS) else HostHint(
            "宿主没有启用「设置服务」",
            "电脑上的 DSH 没带 profile 上下文运行（典型情况：用 node host.js / dsh-mobile-plugin 命令以无头方式启动），DSH 会自动停用设置服务（dsh-settings + dsh-config-editor）、插件管理器和热重载。于是宿主设置、渠道增删改、默认模型、MCP 服务器都没法读写。",
            PROFILE_FIX_STEPS)
        msg.contains("credentials service is absent", true) -> HostHint(
            "宿主没有挂载凭据服务",
            "这台 DSH 的组合里没有凭据提供方（例如 @deepseek-ai/dsh-credentials-local），所以写不了 Key。",
            PROFILE_FIX_STEPS)
        e.code == "plugin-market-unavailable" && L.isEn -> HostHint("The host's plugin manager is not running",
            "The plugin manager (@deepseek-ai/dsh-plugin-manager) is disabled automatically when DSH runs without a profile context, so installing, removing, enabling or updating plugins is unavailable. The host's 'version too old' message is misleading. Running modules are listed below (read-only).",
            PROFILE_FIX_STEPS)
        e.code == "plugin-market-unavailable" -> HostHint(
            "宿主的插件管理器没有运行",
            "插件管理器（@deepseek-ai/dsh-plugin-manager）在没有 profile 上下文时会被 DSH 自动停用，所以安装、卸载、启停、更新插件都做不了。宿主自带的「版本太旧」提示并不准确，多半不是版本问题。下面先列出正在运行的模块（只读）。",
            PROFILE_FIX_STEPS)
        e.code == "plugin_update_unavailable" || e.code == "plugin_auto_unavailable" -> HostHint(
            "当前宿主不支持插件自更新",
            "移动插件不是通过 profile 安装的（没有可就地换代的外壳），装了新版也没法立即生效。",
            listOf(FixStep("在电脑上更新插件后重启 DSH：", "dsh plugin --profile web update dsh-mobile-plugin")))
        e.code == "discover-failed" -> HostHint(
            "获取模型清单失败",
            msg.ifBlank { "宿主代问模型清单时被对方拒绝。" } + "\n\n手机端契约不传 API Key：新建渠道时宿主手里没有 Key。可以在下面填 Key 让手机直接获取清单；保存后再按提示把 Key 配到电脑上。",
            hostSide = false)
        e.httpStatus == 401 || e.code == "unauthorized" || e.code == "device-revoked" || e.code == "device-expired" -> HostHint(
            "设备凭据失效", "这台手机的授权已失效或被电脑解除。", listOf(FixStep("在电脑上打开配对二维码，重新扫码配对。")), hostSide = false)
        e.httpStatus == 403 -> HostHint("这台设备没有这项权限", msg.ifBlank { "宿主拒绝了这个操作。" }, listOf(FixStep("在电脑上的移动插件面板里给这台设备开放对应权限（例如「管理」「配置」）。")))
        e.httpStatus == 404 && (e.code == "not-found" || e.code.isBlank() || e.code == "unknown-endpoint") && msg.contains("Not Found", true) -> HostHint(
            "宿主不支持这个功能", "电脑上的移动插件版本较旧，没有这个接口。", listOf(FixStep("在电脑上把 dsh-mobile-plugin 升到最新版后重启 DSH。")))
        e.httpStatus in listOf(502, 503, 504) && e.code.isBlank() -> HostHint(
            "宿主暂时连不上", "中转报告宿主不在线或回应超时（HTTP ${e.httpStatus}）。", listOf(FixStep("确认电脑上的 DSH 在运行、已连上中转，稍后重试。")), hostSide = false)
        else -> null
    }
}

/** 用户该看到的一句话：认出的问题用中文标题；宿主原话含中文就原样；否则给通用说法。 */
fun friendlyMessage(msg: String, cause: Throwable?): String {
    hostHintOf(cause)?.let { return it.title }
    val raw = (cause as? ApiError)?.hostMessage ?: msg
    return if (raw.any { it.code in 0x4E00..0x9FFF }) msg else if (cause is ApiError) "宿主返回了一个错误（${cause.chip}）" else msg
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
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.padding(top = 4.dp).fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SelectionContainer(Modifier.weight(1f).padding(8.dp)) { Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp) }
                                IconButton(onClick = { copyText(ctx, "命令", cmd); toast(ctx, "已复制命令") }) { Icon(Icons.Default.ContentCopy, "复制", Modifier.size(16.dp)) }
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
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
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
    ScrollableTabRow(selectedTabIndex = selected, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.surface,
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }) {
        titles.forEachIndexed { i, t ->
            Tab(selected = selected == i, onClick = { onSelect(i) },
                text = { Text(t, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal) })
        }
    }
}

/* ───────────────────────── 人话字段视图（替代原始 JSON 树） ───────────────────────── */

/** 常见字段名 → 中文标签。认不出的按 camelCase 拆词显示。 */
private val LABELS = mapOf(
    "supported" to "支持", "runningVersion" to "运行中的版本", "installedVersion" to "已安装版本", "version" to "版本", "source" to "来源",
    "appliedAt" to "上次应用时间", "lastApply" to "上次更新结果", "shellChanged" to "外壳有变化", "pendingUpdate" to "待确认的更新",
    "autoUpdate" to "自动更新", "autoIntervalMs" to "检查间隔", "shellApiVersion" to "外壳接口版本", "shellLegacy" to "旧外壳",
    "firstInstallPendingRestart" to "首次安装待重启", "installed" to "已安装", "skipped" to "跳过", "state" to "状态", "status" to "状态",
    "beforeVersion" to "更新前版本", "swapped" to "已换代", "retryable" to "可重试", "restartRequired" to "需要重启", "refreshRequired" to "需要刷新",
    "rolledBack" to "已回滚", "runningAfterRollback" to "回滚后版本", "failure" to "失败原因", "name" to "名称", "title" to "标题", "id" to "ID",
    "description" to "描述", "enabled" to "启用", "active" to "可用", "createdAt" to "创建时间", "updatedAt" to "更新时间", "startedAt" to "开始时间",
    "finishedAt" to "结束时间", "endedAt" to "结束时间", "nextRunAt" to "下次运行", "lastRunAt" to "上次运行", "scheduledAt" to "计划时间",
    "error" to "错误", "message" to "信息", "code" to "代码", "reason" to "原因", "result" to "结果", "output" to "输出", "prompt" to "提示词",
    "model" to "模型", "provider" to "提供方", "platform" to "平台", "os" to "系统", "osVersion" to "系统版本", "arch" to "架构",
    "appVersion" to "插件版本", "instanceId" to "实例号", "relayUrl" to "中转地址", "remoteEnabled" to "远程控制", "url" to "地址",
    "path" to "路径", "cwd" to "工作目录", "branch" to "分支", "count" to "数量", "total" to "总数", "bytes" to "大小", "size" to "大小",
    "deviceId" to "设备 ID", "deviceName" to "设备名", "lastSeenAt" to "最近在线", "expiresAt" to "到期时间", "authorizedAt" to "授权时间",
    "renewedAt" to "续期时间", "credential" to "凭据", "capabilities" to "能力", "teamAvailable" to "智能体团队", "running" to "运行中",
    "available" to "可用", "ready" to "就绪", "started" to "已启动", "detail" to "详情", "pid" to "进程号", "profile" to "资料",
    "balance" to "余额", "links" to "链接", "usageUrl" to "用量页面", "topUpUrl" to "充值页面", "wallets" to "钱包", "currency" to "币种",
    "contact" to "联系方式", "sessionId" to "会话", "parentSessionId" to "父会话", "childSessionId" to "子会话", "turns" to "轮数",
    "tokens" to "Token", "inputTokens" to "输入 Token", "outputTokens" to "输出 Token", "cost" to "费用", "duration" to "时长", "durationMs" to "耗时",
    "kind" to "类型", "type" to "类型", "mode" to "模式", "timing" to "时间规则", "target" to "目标", "repo" to "仓库", "files" to "文件",
    "summary" to "摘要", "transport" to "传输方式", "command" to "命令", "args" to "参数", "env" to "环境变量", "headers" to "请求头",
)

fun labelOf(key: String): String = LABELS[key] ?: key.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ')

/** 一个值给人看的写法（布尔 → 是/否，null → —，时间戳 → 日期，ISO 串 → 本地时间）。 */
fun humanValue(key: String?, v: JsonElement?): String = when (v) {
    null, JsonNull -> "—"
    is JsonPrimitive -> when {
        v.isString -> {
            val s = v.content
            val ms = if (s.length in 19..35 && s[4] == '-' && s.contains('T')) isoToMs(s) else 0L
            if (ms > 0) formatFullTime(ms) else s.ifEmpty { "（空）" }
        }
        v.booleanOrNull != null -> if (v.booleanOrNull == true) "是" else "否"
        else -> friendlyLeaf(key, v) ?: v.content
    }
    is JsonArray -> if (v.isEmpty()) "（无）" else if (v.all { it is JsonPrimitive }) v.joinToString("、") { humanValue(null, it) } else "${v.size} 项"
    is JsonObject -> if (v.isEmpty()) "（无）" else "${v.size} 项"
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
                    Text(if (raw) "收起原始数据" else "原始数据", style = MaterialTheme.typography.labelSmall)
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
                Text("${labelOf(k)}（${v.size}）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                v.take(30).forEach { item ->
                    if (item is JsonObject) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(10.dp)) { ReadableFields(item, hideKeys, depth + 1) }
                    } else LabeledRow("•", humanValue(null, item))
                }
                if (v.size > 30) Text("……共 ${v.size} 项，其余见原始数据", style = MaterialTheme.typography.labelSmall)
            }
            else -> {
                val b = (v as? JsonPrimitive)?.booleanOrNull
                LabeledRow(labelOf(k), if (b != null) (if (b) "是" else "否") else humanValue(k, v), ok = b)
            }
        }
    }
}

/** 彩色强调的信息条（成功 / 警告 / 提示）。 */
@Composable
fun InfoBanner(text: String, tone: String = "info", modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val (bg, fg) = when (tone) {
        "ok" -> com.qdmz.dsh.ui.theme.DshColors.addBg to com.qdmz.dsh.ui.theme.DshColors.add
        "warn" -> com.qdmz.dsh.ui.theme.DshColors.warnBg to com.qdmz.dsh.ui.theme.DshColors.warn
        "error" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> com.qdmz.dsh.ui.theme.DshColors.infoBg to MaterialTheme.colorScheme.primary
    }
    Surface(color = bg, shape = RoundedCornerShape(12.dp), modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (tone == "error") fg else MaterialTheme.colorScheme.onSurface)
            action?.invoke()
        }
    }
}

/** 统一的圆角图标块（列表行左侧）。 */
@Composable
fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Int = 40) {
    Surface(color = tint.copy(alpha = 0.14f), shape = RoundedCornerShape((size / 3.2).dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.55).dp)) }
    }
}

/** 可点的整行（图标 + 标题 + 副标题 + 尾部）。 */
@Composable
fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String? = null, tint: Color = MaterialTheme.colorScheme.primary,
           trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.invoke()
    }
}
