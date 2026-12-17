package com.qdmz.dsh.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * QQ 机器人（腾讯官方插件 @tencent-connect/dsh-qqbot）配置页（v1.0.11，需消息通道插件 0.2.2+）。
 * 走消息通道插件的 /v1/integrations/qqbot/ 下的接口，它再调官方插件自己的配置 RPC：
 *   扫码绑定（官方插件生成二维码，手机本地渲染，手机 QQ 扫码自动创建并绑定机器人）、
 *   手动填 AppID / AppSecret（只写）、解绑、群聊需 @、流式、访问模式、配对码。
 * 保存后官方插件自动热重载，不用重启 DSH。
 */

@Composable
fun QqBotScreen() {
    val api = AppState.api ?: return
    val mc = remember(api) { MobileChannelsApi(api) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader(api) { mc.qqView() }
    var busy by remember { mutableStateOf(false) }
    var pair by remember { mutableStateOf<JsonObject?>(null) }
    var confirmUnbind by remember { mutableStateOf(false) }
    /** 最近一次「生成二维码」失败的原文（不再只弹 toast，就地显示 + 重试）。 */
    var qrError by remember { mutableStateOf<String?>(null) }
    val view = loader.state.data
    val st = (view as? QqView.Ready)?.status
    // 扫码申请中 / 等待扫码 / 保存中：3 秒轮询一次，直到绑定或失败
    val polling = st != null && st.configurable && st.bindPhase in setOf("starting", "waiting", "saving")
    LaunchedEffect(polling) { while (polling) { delay(3000); loader.reload(silent = true) } }
    fun act(okMsg: String?, onError: ((String) -> Unit)? = null, block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block(); okMsg?.let { toast(ctx, it) } } catch (e: Exception) { val t = qqErrText(e); if (onError != null) onError(t) else toast(ctx, t) }
            busy = false
            delay(1200); loader.reload(silent = true)
        }
    }
    val sub = when (view) {
        is QqView.Ready -> view.status.version
        is QqView.PluginTooOld -> view.status?.version.orEmpty()
        null -> ""
    }
    ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + (sub.ifBlank { null }?.let { " · $it" } ?: ""),
        actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        Box(Modifier.padding(pad)) {
            LoadView(loader) { v ->
                QqBotContent(v, pair, busy, qrError,
                    onRefreshQr = { qrError = null; act(null, onError = { qrError = it }) { mc.qqRefreshQr() } },
                    onSaveCreds = { id, sec -> act(L.t("已保存，官方插件正在重载", "Saved; the plugin is reloading")) { mc.qqCredentials(id, sec) } },
                    onUnbind = { confirmUnbind = true },
                    onConfig = { patch -> act(L.t("已保存，官方插件正在重载", "Saved; the plugin is reloading")) { mc.qqConfig(patch) } },
                    onPair = { purpose -> act(null) { pair = mc.qqPairIssue(purpose) } },
                    onOpen = { url -> try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} },
                    onReload = { loader.reload() })
            }
        }
    }
    if (confirmUnbind) ConfirmDialog(L.t("解绑 QQ 机器人", "Unbind QQ bot"), L.t("删除官方插件保存的 AppID / AppSecret，插件重载后回到扫码绑定。", "Removes the saved AppID / AppSecret; after reloading the plugin returns to QR binding."),
        L.t("解绑", "Unbind"), danger = true, onDismiss = { confirmUnbind = false }) {
        confirmUnbind = false
        act(L.t("已解绑", "Unbound")) { mc.qqUnbind() }
    }
}

private fun qqErrText(e: Throwable): String {
    val a = e as? ApiError ?: return mcErrText(e)
    return when (a.code) {
        "qqbot/not-loaded" -> L.t("当前 DSH 没加载官方 QQ 插件（或版本太旧，没有配置接口），请升级插件后重启 DSH", "This DSH hasn't loaded the official QQ plugin (or it's too old to have a config API); upgrade it and restart DSH")
        "config/conflict", "config/account-changed" -> L.t("配置在别处被改过，已刷新，请重新保存", "The config changed elsewhere; refreshed — please save again")
        "bind/invalid-credentials" -> L.t("AppID 和 AppSecret 都要填", "Both AppID and AppSecret are required")
        "not-found" -> L.t("服务器上的消息通道插件太旧（没有这个接口），请升级到 ${MobileChannels.QQ_MIN_VERSION}+ 后重启 DSH", "The server's channels plugin is too old (no such endpoint); upgrade to ${MobileChannels.QQ_MIN_VERSION}+ and restart DSH")
        else -> mcErrText(e)
    }
}

/** 页面头：图标 + 标题 + 状态药丸 + profile。 */
@Composable
private fun QqHeader(chip: Pair<String, Boolean?>, profile: String, busy: Boolean, extra: @Composable ColumnScope.() -> Unit = {}) {
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            McKindBadge("qq", 48); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(L.t("QQ 机器人", "QQ bot"), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    StatusChip(chip.first, chip.second)
                    if (profile.isNotBlank()) Tag("profile $profile")
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        extra()
    }
}

@Composable
internal fun QqBotContent(
    view: QqView, pair: JsonObject?, busy: Boolean, qrError: String?,
    onRefreshQr: () -> Unit, onSaveCreds: (String, String) -> Unit, onUnbind: () -> Unit,
    onConfig: (JsonObject) -> Unit, onPair: (String) -> Unit, onOpen: (String) -> Unit, onReload: () -> Unit,
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 32.dp)) {
        when (view) {
            is QqView.PluginTooOld -> QqUpgradeContent(view, onOpen)
            is QqView.Ready -> QqReadyContent(view.status, pair, busy, qrError, onRefreshQr, onSaveCreds, onUnbind, onConfig, onPair, onOpen, onReload)
        }
    }
}

/** 宿主的消息通道插件早于 0.2.2：没有 QQ 配置接口。给升级命令（可复制），表单显示但禁用，说明升级后可用。 */
@Composable
private fun ColumnScope.QqUpgradeContent(v: QqView.PluginTooOld, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val s = v.status
    QqHeader(L.t("需升级服务器插件", "Server plugin upgrade needed") to false, s?.profile.orEmpty(), false) {
        if (s != null && s.loaded) Text(L.t("官方 QQ 插件已加载（${s.version.ifBlank { "?" }}），但还没绑定。", "The official QQ plugin is loaded (${s.version.ifBlank { "?" }}) but not bound yet."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
    val ver = v.pluginVersion.ifBlank { L.t("旧版", "an old version") }
    InfoBanner(L.t("服务器插件需升级到 ${MobileChannels.QQ_MIN_VERSION}+：当前消息通道插件是 $ver，还没有 QQ 扫码绑定和 AppID / AppSecret 填写接口。",
        "The server plugin needs ${MobileChannels.QQ_MIN_VERSION}+: the channels plugin is $ver, which has no QQ QR-binding or AppID / AppSecret API."), "warn")
    SectionHeader(L.t("在 DSH 所在电脑上执行（运行 DSH 的用户）", "Run on the DSH computer (as the user running DSH)"))
    CompanionCmdBox(ctx, MobileChannels.UPGRADE_COMMAND)
    Text(L.t("脚本会保留已有通道和配置。升级后重启 DSH（移动宿主服务例如 sudo systemctl restart dsh-host），再点右上角刷新。移动端插件放在 profile 外（如 /opt/dsh-mobile）时，脚本会读服务的 DSH_MOBILE_PROFILE_NODE_MODULES 装进对应 profile。",
        "The script keeps your channels and settings. Restart DSH afterwards (for a mobile host service e.g. sudo systemctl restart dsh-host), then tap refresh. If the mobile plugin lives outside a profile (e.g. /opt/dsh-mobile), the script reads the service's DSH_MOBILE_PROFILE_NODE_MODULES and installs into that profile."),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    if (s != null && !s.installed) {
        SectionHeader(L.t("还需要安装官方 QQ 插件", "The official QQ plugin is also needed"))
        s.installCommands.forEach { CompanionCmdBox(ctx, it) }
    }
    QqSectionTitle(L.t("扫码绑定（推荐）", "Bind by QR (recommended)"))
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
        Text(L.t("升级服务器插件后，这里会显示二维码，用手机 QQ 扫码即可创建并绑定机器人。", "After upgrading the server plugin a QR code appears here; scan it with mobile QQ to create and bind a bot."), style = MaterialTheme.typography.bodySmall)
        Button(onClick = {}, enabled = false, modifier = Modifier.padding(top = 8.dp)) { Text(L.t("生成二维码", "Generate QR code")) }
    }
    QqCredsForm(bound = false, busy = false, enabled = false, onSave = { _, _ -> }, onUnbind = {})
    QqLinks(s?.platform ?: "https://q.qq.com", s?.setupDocs ?: "https://bot.q.qq.com/wiki/", s?.docs.orEmpty(), onOpen)
}

@Composable
private fun ColumnScope.QqReadyContent(
    s: QqStatus, pair: JsonObject?, busy: Boolean, qrError: String?,
    onRefreshQr: () -> Unit, onSaveCreds: (String, String) -> Unit, onUnbind: () -> Unit,
    onConfig: (JsonObject) -> Unit, onPair: (String) -> Unit, onOpen: (String) -> Unit, onReload: () -> Unit,
) {
    val ctx = LocalContext.current
    QqHeader(qqStateChip(s), s.profile, busy) {
        if (s.bound && s.appId.isNotBlank()) Text("AppID: ${s.appId}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 8.dp))
        val reason = s.connReason.ifBlank { if (s.bindPhase == "failed") "" else s.bindReason }
        if (reason.isNotBlank()) Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
    }

    if (!s.loaded) {
        // 没装 / 装了没加载 / 禁用 / 失败：这时才显示官方插件的安装命令
        InfoBanner(s.restartHint.ifBlank { s.hint.ifBlank { L.t("官方 QQ 插件当前不可配置", "The official QQ plugin can't be configured right now") } }, "warn")
        if (!s.installed || s.state == "installed-not-loaded") {
            SectionHeader(L.t("在 DSH 所在电脑上执行", "Run on the DSH computer"))
            s.installCommands.forEach { CompanionCmdBox(ctx, it) }
            if (s.installThen.isNotBlank()) Text(s.installThen, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        QqLinks(s.platform, s.setupDocs, s.docs, onOpen)
        return
    }

    if (!s.configurable) {
        // 官方插件已加载，但它的配置接口这次没响应：如实显示原因 + 重试；表单仍然给出（保存时会再报具体错误）。
        InfoBanner(L.t("官方插件的配置接口暂时不可用：", "The official plugin's config API isn't responding: ") + s.error.ifBlank { L.t("未知原因", "unknown reason") }, "error") {
            TextButton(onClick = onReload) { Text(L.t("重试", "Retry")) }
        }
    }

    if (!s.bound) {
        // ① 扫码绑定（官方插件提供）
        QqSectionTitle(L.t("扫码绑定（推荐）", "Bind by QR (recommended)"))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
            when {
                s.bindPhase == "waiting" && s.qrUrl.isNotBlank() -> {
                    Text(L.t("用手机 QQ 扫码，按提示确认后会自动创建并绑定机器人，凭据由官方插件保存。", "Scan with mobile QQ and confirm; a bot is created and bound automatically, and the plugin saves the credentials."), style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { QrImage(s.qrUrl, 220) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRefreshQr, enabled = !busy) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("换一张", "New code")) }
                        OutlinedButton(onClick = { onOpen(s.qrUrl) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("用 QQ 打开", "Open in QQ")) }
                    }
                }
                s.bindPhase == "saving" -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(L.t("已扫码，正在保存凭据…", "Scanned; saving credentials…")) }
                s.bindPhase == "failed" -> {
                    Text(L.t("扫码流程失败：", "QR flow failed: ") + s.bindReason.ifBlank { L.t("未知原因", "unknown reason") }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRefreshQr, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text(L.t("重新生成二维码", "Generate a new code")) }
                }
                s.bindPhase == "starting" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(L.t("正在向 QQ 申请二维码…", "Requesting a QR code from QQ…")) }
                    TextButton(onClick = onRefreshQr, enabled = !busy) { Text(L.t("重新生成", "Regenerate")) }
                }
                else -> {
                    Text(L.t("点下面的按钮，由官方插件向 QQ 申请绑定二维码，手机 QQ 扫码确认即可创建并绑定机器人。", "Tap below to have the official plugin request a binding QR code from QQ; scan it with mobile QQ to create and bind a bot."), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRefreshQr, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Icon(Icons.Default.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("生成二维码", "Generate QR code")) }
                }
            }
            if (!qrError.isNullOrBlank()) {
                Text(L.t("生成二维码失败：", "Couldn't get a QR code: ") + qrError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                OutlinedButton(onClick = onRefreshQr, enabled = !busy, modifier = Modifier.padding(top = 4.dp)) { Text(L.t("重试", "Retry")) }
            }
        }
    }

    // ② 手动填写：官方插件已加载就一直显示（未绑定时展开；已绑定时折叠为「更换凭据」）
    QqCredsForm(bound = s.bound, busy = busy, enabled = true, onSave = onSaveCreds, onUnbind = onUnbind)

    if (s.bound) {
        s.config?.let { QqSettings(it, busy, onConfig) }
        // 配对码：在 QQ 里把配对码发给机器人，即可把自己加为主人 / 私聊白名单 / 群白名单
        SectionHeader(L.t("配对码", "Pair codes"))
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
            Text(L.t("生成一个配对码，在 QQ 里发给机器人，就能把对方加为主人或白名单成员。", "Generate a code and send it to the bot in QQ to add that person as owner or allowlisted."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilledTonalButton(onClick = { onPair("owner") }, enabled = !busy) { Text(L.t("主人", "Owner")) }
                FilledTonalButton(onClick = { onPair("allow-c2c") }, enabled = !busy) { Text(L.t("私聊", "DM")) }
                FilledTonalButton(onClick = { onPair("allow-group") }, enabled = !busy) { Text(L.t("群", "Group")) }
            }
            pair?.let { p ->
                val codes = (p["challenges"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject } ?: listOfNotNull(p.takeIf { it.str("code").isNotBlank() })
                codes.lastOrNull()?.let { c ->
                    Text(c.str("code"), style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 10.dp))
                    Text(c.str("purpose"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    QqLinks(s.platform, s.setupDocs, s.docs, onOpen)
}

@Composable
private fun QqSectionTitle(text: String) = SectionHeader(text)

/** AppID / AppSecret 表单（AppSecret 只写）。enabled=false 时整体禁用（服务器插件太旧）。 */
@Composable
private fun QqCredsForm(bound: Boolean, busy: Boolean, enabled: Boolean, onSave: (String, String) -> Unit, onUnbind: () -> Unit) {
    var showForm by remember(bound) { mutableStateOf(!bound) }
    SectionHeader(if (bound) L.t("凭据", "Credentials") else L.t("或手动填写 AppID / AppSecret", "Or enter AppID / AppSecret"))
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
        if (!showForm) {
            Text(L.t("AppSecret 已由官方插件保存（不会回传到手机）。", "The AppSecret is stored by the plugin (never sent back to the phone)."), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { showForm = true }) { Text(L.t("更换凭据", "Replace")) }
                OutlinedButton(onClick = onUnbind, enabled = !busy, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(L.t("解绑", "Unbind")) }
            }
        } else {
            var appId by remember { mutableStateOf("") }
            var secret by remember { mutableStateOf("") }
            Text(if (enabled) L.t("在 QQ 开放平台（q.qq.com）创建机器人后，在「开发设置」里复制 AppID 和 AppSecret。AppSecret 只写，保存后不会显示。", "Create a bot on the QQ open platform (q.qq.com), then copy the AppID and AppSecret from Development settings. The AppSecret is write-only.")
                else L.t("升级服务器插件后可用。", "Available after upgrading the server plugin."), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(appId, { appId = it.trim() }, label = { Text("AppID") }, singleLine = true, enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            OutlinedTextField(secret, { secret = it.trim() }, label = { Text("AppSecret") }, singleLine = true, enabled = enabled, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = { onSave(appId, secret); secret = "" }, enabled = enabled && !busy && appId.isNotBlank() && secret.isNotBlank()) { Text(L.t("保存并连接", "Save & connect")) }
                if (bound) TextButton(onClick = { showForm = false }) { Text(L.t("取消", "Cancel")) }
            }
        }
    }
}

@Composable
private fun QqSettings(cfg: JsonObject, busy: Boolean, onConfig: (JsonObject) -> Unit) {
    val access = cfg.o("access")
    var requireMention by remember(cfg) { mutableStateOf(cfg.boolOrNull("requireMention") ?: true) }
    var streaming by remember(cfg) { mutableStateOf(cfg.boolOrNull("streaming") ?: true) }
    var showTools by remember(cfg) { mutableStateOf(cfg.boolOrNull("showToolResults") ?: false) }
    var handling by remember(cfg) { mutableStateOf(cfg.str("messageHandlingMode").ifBlank { "queue" }) }
    var c2c by remember(cfg) { mutableStateOf(access.str("c2cMode").ifBlank { "open" }) }
    var group by remember(cfg) { mutableStateOf(access.str("groupMode").ifBlank { "open" }) }
    var cmd by remember(cfg) { mutableStateOf(access.str("commandMode").ifBlank { "open" }) }
    SectionHeader(L.t("设置", "Settings"))
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
        @Composable fun sw(label: String, v: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Switch(v, set)
        }
        sw(L.t("群聊需要 @机器人", "Require @mention in groups"), requireMention) { requireMention = it }
        sw(L.t("私聊流式输出", "Stream replies in DMs"), streaming) { streaming = it }
        sw(L.t("显示工具调用结果", "Show tool results"), showTools) { showTools = it }
        QqChoice(L.t("忙时新消息", "New messages while busy"), handling, listOf("queue" to L.t("排队", "Queue"), "interrupt" to L.t("插话", "Interrupt"))) { handling = it }
        val modes = listOf("open" to L.t("所有人", "Anyone"), "allowlist" to L.t("白名单", "Allowlist"), "disabled" to L.t("关闭", "Off"))
        QqChoice(L.t("私聊", "Direct messages"), c2c, modes) { c2c = it }
        QqChoice(L.t("群聊", "Groups"), group, modes) { group = it }
        QqChoice(L.t("斜杠命令", "Slash commands"), cmd, modes) { cmd = it }
        Button(enabled = !busy, modifier = Modifier.padding(top = 8.dp), onClick = {
            onConfig(buildJsonObject {
                put("requireMention", requireMention); put("streaming", streaming); put("showToolResults", showTools); put("messageHandlingMode", handling)
                put("access", buildJsonObject { put("c2cMode", c2c); put("groupMode", group); put("commandMode", cmd) })
            })
        }) { Text(L.t("保存设置", "Save settings")) }
        Text(L.t("保存后官方插件自动重载，进行中的机器人会话会重置。", "The plugin reloads after saving; ongoing bot sessions reset."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QqChoice(label: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (k, t) -> FilterChip(selected = value == k, onClick = { onPick(k) }, label = { Text(t) }) }
    }
}

@Composable
private fun QqLinks(platform: String, setupDocs: String, docs: String, onOpen: (String) -> Unit) {
    SectionHeader(L.t("帮助", "Help"))
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(L.t("手动方式：登录 QQ 开放平台 q.qq.com → 创建机器人 → 「开发设置」复制 AppID / AppSecret → 在「沙箱配置」里把自己的 QQ 或测试群加进去（上线前机器人只能和沙箱成员对话）→ 回到这里保存。", "Manual: sign in to the QQ open platform q.qq.com → create a bot → copy AppID / AppSecret from Development settings → add your QQ account or a test group under Sandbox (before going live the bot only talks to sandbox members) → save here."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { onOpen(platform) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("QQ 开放平台", "QQ open platform")) }
            OutlinedButton(onClick = { onOpen(setupDocs) }) { Text(L.t("机器人文档", "Bot docs")) }
        }
        TextButton(onClick = { onOpen(docs.ifBlank { "https://github.com/tencent-connect/dsh-qqbot" }) }) { Text(L.t("官方插件说明", "Official plugin docs")) }
    }
}

internal fun qqStateChip(s: QqStatus): Pair<String, Boolean?> = when {
    s.bound && s.connState == "online" -> L.t("在线", "Online") to true
    s.bound && s.connState.isNotBlank() -> (if (s.connState == "failed" || s.connState == "error") L.t("连接失败", "Connection failed") else L.t("连接中", "Connecting")) to (if (s.connState == "failed" || s.connState == "error") false else null)
    s.bound -> L.t("已绑定", "Bound") to true
    s.loaded && s.bindPhase == "waiting" -> L.t("待扫码", "Waiting for scan") to null
    s.loaded && s.bindPhase == "saving" -> L.t("保存中", "Saving") to null
    s.loaded && s.bindPhase == "failed" -> L.t("绑定失败", "Binding failed") to false
    else -> qqStateLabel(s.state)
}

/** 宿主回的原始状态词 → 本地化文字（未知的原样显示）。 */
internal fun qqStateLabel(state: String): Pair<String, Boolean?> = when (state) {
    "needs-config" -> L.t("待配置", "Needs setup") to null
    "active" -> L.t("运行中", "Running") to true
    "not-installed" -> L.t("未安装", "Not installed") to null
    "installed-not-loaded" -> L.t("未加载", "Not loaded") to null
    "failed" -> L.t("加载失败", "Failed") to false
    "disabled" -> L.t("已禁用", "Disabled") to null
    "pending", "loading" -> L.t("加载中", "Loading") to null
    "unloading" -> L.t("卸载中", "Unloading") to null
    "", "unknown" -> L.t("未知", "Unknown") to null
    else -> state to null
}
