package com.qdmz.dsh.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.LocalVault
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 扩展包（DSH Mobile Companion）连接：能力探测 + 自动配对。
 * 纯 DSH（只装了移动端插件）时 8932 上没有服务 → NotInstalled，页面显示安装说明而不是报错。
 */
enum class CompPhase { Connecting, NotInstalled, NeedsPairing, Failed, Ready }

class CompanionHandle {
    var phase by mutableStateOf(CompPhase.Connecting)
    var step by mutableStateOf("")
    var error by mutableStateOf("")
    /**
     * Failed / NotInstalled 的细分（v1.1.3）：
     *  - "absent"     确定未安装：唤醒器确认宿主上既没有一键安装包、插件形态也没跑（v1.1.8 起；NotInstalled）
     *  - "notrunning" 装过（这台手机认领过 / 唤醒器看到了安装配置），唤醒 + 重试后仍不回应（v1.1.8，NotInstalled 画面，不说「未安装」）
     *  - "uncertain"  8932 没回 HTTP，且当前线路连对照端口的失败页也送不回来（NotInstalled，但说明无法确认）
     *  - "pipe"       加密预览管道本身没建立（中转/网络故障，Failed）
     *  - "noanswer"   线路正常，8932 上有进程却不回 HTTP（扩展包卡住，Failed）
     *  - "foreign"    8932 上是别的服务（Failed）
     *  - "error"      其它（Failed）
     */
    var kind by mutableStateOf("")
    var status by mutableStateOf<DshCompanion.Status?>(null)
    var client: DshCompanion.Client? = null
    var proxy: PreviewProxy? = null
    var version by mutableIntStateOf(0)
    /** 正在唤醒 / 退避重试（Connecting 画面显示「不等了」）。 */
    var waking by mutableStateOf(false)
    /** 用户点了「不等了」。 */
    var skipWait by mutableStateOf(false)
    /** 最近一次唤醒器的结果（诊断用）。 */
    var wake: CompanionWake.Result? = null
    var retries = 0

    /**
     * 扩展包没回应时：调唤醒器（有的话）+ 按 CompanionWake.BACKOFF_MS 退避重读状态，约 13 秒（v1.1.8）。
     * 返回成功读到的状态，或最后一次失败的状态。
     */
    private suspend fun wakeAndRetry(api: DshApi, c: DshCompanion.Client, first: DshCompanion.Status): DshCompanion.Status {
        waking = true; skipWait = false; retries = 0
        step = L.t("扩展包没有回应，正在唤醒服务…", "The companion isn't answering — waking it up…")
        var last = first
        try {
            return kotlinx.coroutines.coroutineScope {
                var got: CompanionWake.Result? = null
                val w = async(Dispatchers.IO) { CompanionWake.wake(api).also { got = it } }
                val ok = CompanionWake.retry(cancelled = { skipWait }, onWait = { n, _ ->
                    retries = n
                    step = L.t("正在唤醒服务…（第 $n 次重试，最多约 ${CompanionWake.BUDGET_MS / 1000} 秒；socket 激活 / 冷启动需要一点时间）",
                        "Waking the service… (retry $n, up to ~${CompanionWake.BUDGET_MS / 1000}s; socket activation / cold start takes a moment)")
                }) { i ->
                    if (i == 0) null else withContext(Dispatchers.IO) { c.status() }.let { s -> if (s.installed) s else { last = s; null } }
                }
                if (ok != null) { w.cancel(); wake = got ?: wake; return@coroutineScope ok }
                // 唤醒器可能还在等 dsh-companion up（最多约 15 秒）：没点「不等了」就再等它一会儿，然后最后读一次
                val wr = if (skipWait) { w.cancel(); got } else (kotlinx.coroutines.withTimeoutOrNull(12_000) { w.await() } ?: got)
                wake = wr
                if (wr?.available == true && !skipWait) {
                    step = L.t("唤醒器已执行，正在确认…", "Wake-up done, checking…")
                    val s = withContext(Dispatchers.IO) { c.status() }
                    if (s.installed) return@coroutineScope s
                    last = s
                }
                last
            }
        } finally { waking = false }
    }

    suspend fun connect(api: DshApi, instanceId: String, allowWake: Boolean = true, forceWake: Boolean = false) {
        phase = CompPhase.Connecting; error = ""; kind = ""; retries = 0
        if (forceWake) close()

        step = L.t("正在经加密预览管道连接宿主 localhost:${DshCompanion.HUB_PORT}…", "Connecting to host localhost:${DshCompanion.HUB_PORT} over the encrypted preview channel…")
        try {
            val p = proxy ?: withContext(Dispatchers.IO) {
                val np = api.previewProxy(DshCompanion.HUB_PORT, preferredLocalPort = 0)
                np.probe()?.let { np.close(); throw it }
                np
            }
            proxy = p
            val c = client ?: DshCompanion.Client("http://127.0.0.1:${p.localPort}", LocalVault.token(instanceId)).also { client = it }
            step = L.t("正在读取扩展包状态…", "Reading companion status…")
            var st = withContext(Dispatchers.IO) { c.status() }
            // v1.1.8：没回应先唤醒 + 退避重试（「可能没运行」的几种），仍不行才进说明页
            if (!st.installed && allowWake && (forceWake || CompanionWake.retryable(st.reason))) st = wakeAndRetry(api, c, st)
            status = st
            if (!st.installed) {
                error = st.error
                // 装过（这台手机认领过令牌）或唤醒器看到了安装配置 / 插件形态 → 「没在运行」；唤醒器确认没装 → 「未安装」；其它 → 「可能未安装或未运行」
                val seen = c.token != null || wake?.standaloneInstalled == true || wake?.role == "plugin"
                val notRunning = if (CompanionWake.confirmsNotInstalled(wake)) "absent" else if (seen) "notrunning" else "uncertain"
                when (st.reason) {
                    "absent" -> { kind = notRunning; phase = CompPhase.NotInstalled }
                    "eof" -> {
                        // 管道通了但 8932 没回任何 HTTP：用对照端口判断是线路截断还是 8932 上的进程不回话
                        step = L.t("正在核对线路…", "Checking the route…")
                        kind = DshCompanion.eofKind(withContext(Dispatchers.IO) { DshCompanion.diagnoseEof(api) })
                        if (kind == "uncertain") kind = notRunning
                        phase = if (kind == "uncertain" || kind == "notrunning" || kind == "absent") CompPhase.NotInstalled else CompPhase.Failed
                    }
                    "pipe" -> { kind = "pipe"; phase = CompPhase.Failed }
                    "foreign" -> { kind = "foreign"; phase = CompPhase.Failed }
                    else -> { kind = "error"; phase = CompPhase.Failed }
                }
                // 失败的代理不复用：下次重试重新握手
                if (phase == CompPhase.Failed) close()
                return
            }
            if (c.token == null) {
                if (st.claimed) { phase = CompPhase.NeedsPairing; return }
                val dev = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                val t = withContext(Dispatchers.IO) { c.claim(dev) }
                LocalVault.setToken(instanceId, t); c.token = t
            }
            // 验证令牌（另一台手机已配对 / 服务器 reset-pairing 后旧令牌失效）
            try { withContext(Dispatchers.IO) { c.call("GET", "/api/credentials") } }
            catch (e: DshCompanion.HttpError) {
                if (e.code == 401) {
                    LocalVault.setToken(instanceId, null); c.token = null
                    val st2 = withContext(Dispatchers.IO) { c.status() }
                    if (!st2.claimed) return connect(api, instanceId)
                    phase = CompPhase.NeedsPairing; return
                } else throw e
            }
            phase = CompPhase.Ready; version++
        } catch (e: Exception) {
            val ae = e as? ApiError
            error = ae?.let { "${it.code}: ${it.hostMessage}" } ?: (e.message ?: e.javaClass.simpleName)
            // 握手阶段的失败（preview-*）一律是管道/中转问题，不是「没装」
            kind = when {
                ae != null && ae.code.startsWith("preview-") -> "pipe"
                e is DshCompanion.HttpError && e.kind != "http" -> e.kind
                else -> "error"
            }
            if (kind == "absent") phase = CompPhase.NotInstalled else { phase = CompPhase.Failed; close() }
        }
    }

    /** 给「复制诊断」的一段纯文本。 */
    fun diagnostics(): String = buildString {
        appendLine("DSH Mobile Companion ${DshCompanion.HUB_PORT}")
        appendLine("phase=$phase kind=$kind retries=$retries")
        wake?.let { appendLine(it.summary()) }
        appendLine("error=$error")
        status?.let { appendLine("status installed=${it.installed} reason=${it.reason} version=${it.version}") }
        proxy?.let { append(it.diagnostics()) }
        AppState.api?.let { api -> runCatching { appendLine("route=" + (api.client.activeCandidate()?.let { "${it.kind} ${it.url}" } ?: "-")) } }
    }

    suspend fun refreshStatus() { client?.let { c -> status = withContext(Dispatchers.IO) { c.status() } } }

    /** 凭一次性设备码加入已被别的设备认领的扩展包（扩展包 1.0.11+，桌面版用），成功后重新连接。 */
    suspend fun joinWithCode(api: DshApi, instanceId: String, code: String) {
        val c = client ?: throw IllegalStateException(L.t("扩展包未连接，请先重试连接", "Companion not connected; retry first"))
        val dev = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val t = withContext(Dispatchers.IO) { c.claimWithCode(dev, code.trim()) }
        LocalVault.setToken(instanceId, t); c.token = t
        connect(api, instanceId, allowWake = false)
    }

    fun close() { proxy?.let { p -> Thread { p.close() }.start() }; proxy = null; client = null }
}

@Composable
fun rememberCompanion(): CompanionHandle {
    val api = AppState.api
    val host by AppState.host.collectAsState()
    val h = remember(host?.instanceId) { CompanionHandle() }
    LaunchedEffect(h) { if (api != null && host != null) h.connect(api, host!!.instanceId) }
    DisposableEffect(h) { onDispose { h.close() } }
    return h
}

/** 连接中 / 未安装 / 需重新配对 / 失败 的统一画面。Ready 时返回 false 让调用方画自己的内容。 */
@Composable
fun CompanionGate(h: CompanionHandle, feature: String, modules: List<String>, modifier: Modifier = Modifier, onRetry: () -> Unit): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // v1.1.8「尝试拉起」：重新建通道 → 调唤醒器 + 退避重试
    val onWake: () -> Unit = { val api = AppState.api; val host = AppState.host.value; if (api != null && host != null) scope.launch { h.connect(api, host.instanceId, forceWake = true) } }
    when (h.phase) {
        CompPhase.Ready -> return false
        CompPhase.Connecting -> Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text(h.step, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp))
            if (h.waking) TextButton(onClick = { h.skipWait = true }, enabled = !h.skipWait) { Text(L.t("不等了", "Stop waiting")) }
        }
        // v1.1.3：未安装是正常状态（纯 DSH），用中性说明 + 可折叠安装命令，不再满屏红错
        // v1.1.6：零字节关闭且对照无法证明线路有问题 → 「可能未安装或未运行」优先：主安装命令 → 已安装查状态 → 最后才提中转截断
        // v1.1.8：notrunning = 装过但唤醒 + 重试后仍不回应；uncertain = 判断不了装没装。两者都给「尝试拉起」与服务器上的拉起命令
        CompPhase.NotInstalled -> if (h.kind == "notrunning" || h.kind == "uncertain") Column(modifier.fillMaxSize().verticalScrollCompat()) {
            val waited = if (h.retries > 0) L.t("已尝试唤醒并重试 ${h.retries} 次。", "Tried to wake it and retried ${h.retries} times. ") else ""
            if (h.kind == "notrunning") EmptyBox(waited + L.t("这台服务器装过扩展包（dsh-mobile-companion），但它的服务现在没有回应（没启动、被停或挂起）。会话、文件、插件、模型等核心功能照常可用。",
                "The extension (dsh-mobile-companion) has been installed on this server, but its service isn't answering now (not started, stopped or hung). Sessions, files, plugins, models and other core features keep working."),
                icon = Icons.Default.Extension, title = L.t("服务器扩展包没有在运行", "The server extension isn't running"))
            else EmptyBox(waited + L.t("宿主去连电脑上的 localhost:${DshCompanion.HUB_PORT} 时没有拿到任何回应：扩展包（dsh-mobile-companion）可能还没装，也可能装了但服务没在运行。会话、文件、插件、模型等核心功能照常可用。",
                "The host got no response from localhost:${DshCompanion.HUB_PORT}: the extension (dsh-mobile-companion) may not be installed yet, or it's installed but its service isn't running. Sessions, files, plugins, models and other core features keep working."),
                icon = Icons.Default.Extension, title = L.t("服务器扩展包可能未安装或未运行", "The server extension may not be installed or running"))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Button(onClick = onWake) { Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("尝试拉起", "Try to start it")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { copyText(ctx, "diagnostics", h.diagnostics()); toast(ctx, L.t("已复制诊断", "Diagnostics copied")) }) { Text(L.t("复制诊断", "Copy diagnostics")) }
            }
            CompanionStartCommands(ctx)
            if (h.kind == "uncertain") {
                Text(L.t("还没装？在 DSH 所在服务器上执行：", "Not installed yet? Run on the DSH server:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("all")))
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { OutlinedButton(onClick = onRetry) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("装好了，重新检测", "Installed — check again")) } }
            }
            Text(L.t("服务确认在运行却仍然这样，才可能是中转截断了加密通道里的数据——点「复制诊断」把原文发给我们。", "Only if the service is definitely running and this persists might the relay be truncating data in the encrypted pipe — tap Copy diagnostics and send us the text."),
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            CollapsibleSection(L.t("更多安装方式（GitHub 源 / 无 root / 插件形态）", "More install options (GitHub / no root / plugin form)"), initiallyExpanded = false) { CompanionInstallGuide(ctx, modules, header = false) }
        } else Column(modifier.fillMaxSize().verticalScrollCompat()) {
            EmptyBox(L.t("「$feature」需要服务器扩展包 DSH Mobile Companion。只装 DSH 和移动端插件时，会话、文件、插件、模型、MCP、定时任务、内置浏览器等核心功能照常可用。",
                "\"$feature\" needs the DSH Mobile Companion server package. With only DSH + the mobile plugin, the core features (sessions, files, plugins, models, MCP, schedules, built-in browser) work as usual."),
                icon = Icons.Default.Extension, title = L.t("服务器上还没有扩展包", "Companion not installed on the server"))
            CollapsibleSection(L.t("安装命令", "Install commands"), initiallyExpanded = false) { CompanionInstallGuide(ctx, modules, header = false) }
            Box(Modifier.fillMaxWidth().padding(16.dp)) { OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("装好了，重新检测", "Installed — check again")) } }
        }
        CompPhase.NeedsPairing -> Column(modifier.fillMaxSize().verticalScrollCompat()) {
            if (com.qdmz.dsh.AppFlavor.isDesktop) CompanionJoinWithCode(h)
            InfoBanner(L.t("这台服务器的扩展包已经和另一台手机（或这台手机重装前）配对。为安全起见，需要在服务器上清除配对后再连接：",
                "The companion on this server is already paired with another phone (or this phone before a reinstall). For safety, clear the pairing on the server, then reconnect:"), "warn")
            CompanionCmdBox(ctx, "sudo dsh-companion reset-pairing")
            Text(L.t("插件形态 / 非 root 安装：dsh-companion reset-pairing（不加 sudo）", "Plugin form / non-root install: dsh-companion reset-pairing (no sudo)"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onRetry, modifier = Modifier.padding(12.dp)) { Text(L.t("已清除，重新连接", "Cleared — reconnect")) }
        }
        CompPhase.Failed -> Column(modifier.fillMaxSize().verticalScrollCompat()) {
            val (title, hint) = when (h.kind) {
                "pipe" -> L.t("加密预览管道没有建立", "The encrypted preview pipe didn't open") to
                    L.t("手机到宿主的加密通道没打通：扩展包页、终端、服务器浏览器都经宿主插件的 /preview（WebSocket）访问。走中转时请确认中转放行 WebSocket 升级（nginx 需 proxy_http_version 1.1 + Upgrade/Connection 头），或电脑是否在线。会话、文件等普通功能不受影响。",
                        "The encrypted pipe from the phone to the host didn't open: companion pages, the terminal and the server browser go through the host plugin's /preview (WebSocket). On a relay, make sure it forwards WebSocket upgrades (nginx: proxy_http_version 1.1 + Upgrade/Connection headers), and that the computer is online. Sessions, files etc. are unaffected.")
                "noanswer" -> L.t("扩展包没有响应", "The companion isn't responding") to
                    L.t("对照检测显示线路正常：${DshCompanion.HUB_PORT} 端口接受了连接却一个字节都没回。在服务器上运行 systemctl status dsh-companion 查看，必要时 sudo systemctl restart dsh-companion。",
                        "A control check shows the line is fine: port ${DshCompanion.HUB_PORT} accepted the connection but sent nothing back. Run systemctl status dsh-companion on the server, and sudo systemctl restart dsh-companion if needed.")
                "foreign" -> L.t("${DshCompanion.HUB_PORT} 端口被别的服务占用", "Port ${DshCompanion.HUB_PORT} is used by another service") to
                    L.t("扩展包固定使用 127.0.0.1:${DshCompanion.HUB_PORT}，请停掉占用它的程序后重新安装扩展包。", "The companion always uses 127.0.0.1:${DshCompanion.HUB_PORT}; stop whatever uses it and reinstall the companion.")
                else -> L.t("连不上宿主的扩展包", "Couldn't reach the host's companion") to ""
            }
            InfoBanner(title + if (hint.isNotBlank()) "\n" + hint else "", if (h.kind == "pipe") "warn" else "error")
            Text(h.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (h.kind == "noanswer") { Button(onClick = onWake) { Text(L.t("尝试拉起", "Try to start it")) }; Spacer(Modifier.width(8.dp)) }
                Button(onClick = onRetry) { Text(L.t("重试", "Retry")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { copyText(ctx, "diagnostics", h.diagnostics()); toast(ctx, L.t("已复制诊断", "Diagnostics copied")) }) { Text(L.t("复制诊断", "Copy diagnostics")) }
            }
            CollapsibleSection(L.t("还没安装扩展包？", "Companion not installed yet?"), initiallyExpanded = false) { CompanionInstallGuide(ctx, modules, header = false) }
        }
    }
    return true
}

/** 服务器上拉起扩展包的命令（v1.1.8）。 */
@Composable
fun CompanionStartCommands(ctx: Context) {
    Text(L.t("在服务器上拉起（不用 root；1.0.9+ 的扩展包也会在 App 连接时自动拉起）：", "Start it on the server (no root needed; companion 1.0.9+ also starts automatically when the app connects):"),
        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, CompanionWake.UP_COMMAND)
    Text(L.t("或用 systemd（root 安装）：", "Or with systemd (root install):"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, CompanionWake.SYSTEMD_START)
    Text(L.t("查原因：", "Find out why:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, CompanionWake.DOCTOR_COMMAND)
    Text(L.t("升级到会自动拉起的扩展包 1.0.9+（重新运行安装命令，保留已装模块、数据与手机配对）：", "Upgrade to companion 1.0.9+ which starts itself (re-run the installer; modules, data and phone pairing are kept):"),
        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, CompanionWake.upgradeCommand())
}

/** 可折叠段落（v1.1.3：安装命令默认收起）。 */
@Composable
fun CollapsibleSection(title: String, initiallyExpanded: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        Surface(onClick = { open = !open }, color = androidx.compose.ui.graphics.Color.Transparent, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) L.t("收起", "Collapse") else L.t("展开", "Expand"), tint = MaterialTheme.colorScheme.primary)
            }
        }
        androidx.compose.animation.AnimatedVisibility(open) { Column { content() } }
    }
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.verticalScroll(androidx.compose.foundation.rememberScrollState())

@Composable
fun CompanionCmdBox(ctx: Context, cmd: String) {
    Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            // weight 放在外层 Box：SelectionContainer 不一定把 RowScope 的 weight 传给内部布局，长命令会把复制按钮挤出卡片（v1.1.4）
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) { SelectionContainer { Text(cmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) } }
            IconButton(onClick = { copyText(ctx, "command", cmd); toast(ctx, L.t("已复制命令", "Command copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy"), Modifier.size(18.dp)) }
        }
    }
}

@Composable
fun CompanionInstallGuide(ctx: Context, modules: List<String>, header: Boolean = true) {
    if (header) SectionHeader(L.t("在 DSH 所在服务器上执行", "Run on the DSH server"))
    else Text(L.t("在 DSH 所在服务器上执行：", "Run on the DSH server:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, DshCompanion.installCommand(modules))
    Text(L.t("jsDelivr 不通时改用 GitHub：", "If jsDelivr is unreachable, use GitHub:"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, DshCompanion.installCommand(modules, github = true))
    Text(L.t("没有 root（只装纯 Node 模块，以当前用户运行）：", "Without root (pure-Node modules only, runs as your user):"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, DshCompanion.installCommand(modules.filter { it != "browser" }, sudo = false))
    Text(L.t("全部模块（凭据、连接器、终端、服务器浏览器）：", "All modules (credentials, connectors, terminal, server browser):"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    CompanionCmdBox(ctx, DshCompanion.installCommand(listOf("all")))
    InfoBanner(L.t("也可以在 DSH 网页版「插件」页按 spec 安装插件形态（不需要 root，但凭据库与 agent 同一系统用户，隔离较弱）：${DshCompanion.PLUGIN_SPEC}",
        "Or install the plugin form from DSH web's Plugins page by spec (no root; the vault shares the agent's OS user, weaker isolation): ${DshCompanion.PLUGIN_SPEC}"), "info")
    TextButton(onClick = { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DshCompanion.DOCS_URL))) } catch (_: Exception) {} }, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("完整说明（GitHub）", "Full guide (GitHub)"))
    }
}

/**
 * 桌面版：扩展包已和手机配对时，凭一次性设备码加入（扩展包 1.0.11+），不用清除手机的配对。
 * 设备码在服务器上 `sudo dsh-companion add-device` 生成，或在已配对的桌面版「扩展包设备」里生成。
 */
@Composable
fun CompanionJoinWithCode(h: CompanionHandle) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    val st = h.status
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), padding = PaddingValues(16.dp)) {
        Text(L.t("用设备码加入（保留手机的配对）", "Join with a device code (keeps the phone's pairing)"), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        if (st != null && !st.multiDevice) {
            Text(L.t("服务器上的扩展包是 ${st.version.ifBlank { "旧版" }}，需要升级到 1.0.11+ 才支持多台设备（重新运行安装命令即可，保留模块、数据与手机配对）：",
                "The server's companion is ${st.version.ifBlank { "old" }}; multiple devices need 1.0.11+ (re-run the installer; modules, data and the phone pairing are kept):"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CompanionCmdBox(ctx, CompanionWake.upgradeCommand())
            return@DshCard
        }
        Text(L.t("在 DSH 所在服务器上运行下面的命令（非 root / 插件形态去掉 sudo），把打印出的设备码填进来。设备码 10 分钟内有效、只能用一次。",
            "Run this on the DSH server (drop sudo for non-root / plugin installs) and enter the printed code. Codes are valid for 10 minutes, single use."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CompanionCmdBox(ctx, DshCompanion.ADD_DEVICE_COMMAND)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(code, { code = it.uppercase().take(12); err = "" }, singleLine = true, label = { Text(L.t("设备码", "Device code")) }, placeholder = { Text("ABCD-EFGH") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Button(enabled = !busy && code.count { it.isLetterOrDigit() } == 8, onClick = {
                val api = AppState.api; val host = AppState.host.value
                if (api != null && host != null) { busy = true; err = ""; scope.launch {
                    try { h.joinWithCode(api, host.instanceId, code) }
                    catch (e: Exception) { err = (e as? DshCompanion.HttpError)?.message ?: e.userText() }
                    busy = false
                } }
            }) { Text(L.t("加入", "Join")) }
        }
        if (busy) { Spacer(Modifier.height(6.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (err.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    Text(L.t("或者清除所有设备的配对，重新认领（手机需要重新连接）：", "Or clear every device's pairing and claim again (the phone will need to reconnect):"),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

/**
 * 桌面版「扩展包设备」：列出已配对的设备、生成设备码给另一台设备、移除设备（扩展包 1.0.11+）。
 */
@Composable
fun CompanionDevicesCard(h: CompanionHandle) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<kotlinx.serialization.json.JsonObject>>(emptyList()) }
    var invite by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var err by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<kotlinx.serialization.json.JsonObject?>(null) }
    val st = h.status
    fun reload() { val c = h.client ?: return; scope.launch { try { items = withContext(Dispatchers.IO) { c.devices() }; err = "" } catch (e: Exception) { err = e.message ?: e.userText() } } }
    LaunchedEffect(h.version) { if (h.phase == CompPhase.Ready && st?.multiDevice == true) reload() }
    if (h.phase != CompPhase.Ready) return
    SectionHeader(L.t("扩展包设备", "Companion devices"))
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(16.dp)) {
        if (st?.multiDevice != true) {
            Text(L.t("扩展包 ${st?.version ?: ""} 只认一台设备。升级到 1.0.11+ 后，手机和桌面版可以同时使用（重新运行安装命令即可）：",
                "Companion ${st?.version ?: ""} trusts one device only. With 1.0.11+ the phone and the desktop app can both use it (re-run the installer):"), style = MaterialTheme.typography.bodySmall)
            CompanionCmdBox(ctx, CompanionWake.upgradeCommand())
            return@DshCard
        }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        items.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Devices, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.str("device").ifBlank { L.t("未命名设备", "Unnamed device") } + if (d.bool("current")) L.t("（本机）", " (this device)") else "", style = MaterialTheme.typography.bodyMedium)
                    if (d.long("at") > 0) Text(L.t("配对于 ", "Paired ") + fmt.format(java.util.Date(d.long("at"))), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!d.bool("current")) TextButton(onClick = { confirm = d }) { Text(L.t("移除", "Remove")) }
            }
        }
        Spacer(Modifier.height(6.dp))
        val inv = invite
        if (inv != null && inv.second > System.currentTimeMillis()) {
            Text(L.t("在另一台设备的扩展包页面输入这个设备码（10 分钟内、只能用一次）：", "Enter this code on the other device's companion screen (within 10 minutes, single use):"), style = MaterialTheme.typography.bodySmall)
            CompanionCmdBox(ctx, inv.first)
        }
        Row {
            OutlinedButton(onClick = {
                val c = h.client ?: return@OutlinedButton
                scope.launch { try { val r = withContext(Dispatchers.IO) { c.inviteDevice() }; invite = r.str("code") to r.long("expiresAt"); err = "" } catch (e: Exception) { err = e.message ?: e.userText() } }
            }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.t("添加设备（生成设备码）", "Add a device (get a code)")) }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { reload() }) { Text(L.t("刷新", "Refresh")) }
        }
        if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    confirm?.let { d ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(L.t("移除设备", "Remove device")) },
            text = { Text(L.t("「${d.str("device")}」将不能再管理这个扩展包（凭据、连接器、终端、Agent），要再用需重新输入设备码。", "\"${d.str("device")}\" will no longer manage this companion (credentials, connectors, terminal, agents) until it enters a new device code.")) },
            confirmButton = { TextButton(onClick = {
                val c = h.client; confirm = null
                if (c != null) scope.launch { try { withContext(Dispatchers.IO) { c.removeDevice(d.str("id")) }; reload() } catch (e: Exception) { err = e.message ?: e.userText() } }
            }) { Text(L.t("移除", "Remove")) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(L.t("取消", "Cancel")) } })
    }
}
