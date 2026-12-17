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
    var status by mutableStateOf<DshCompanion.Status?>(null)
    var client: DshCompanion.Client? = null
    var proxy: PreviewProxy? = null
    var version by mutableIntStateOf(0)

    suspend fun connect(api: DshApi, instanceId: String) {
        phase = CompPhase.Connecting; error = ""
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
            val st = withContext(Dispatchers.IO) { c.status() }
            status = st
            if (!st.installed) { phase = CompPhase.NotInstalled; error = st.error; return }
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
            error = (e as? ApiError)?.let { "${it.code}: ${it.hostMessage}" } ?: (e.message ?: e.javaClass.simpleName)
            phase = CompPhase.Failed
        }
    }

    suspend fun refreshStatus() { client?.let { c -> status = withContext(Dispatchers.IO) { c.status() } } }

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
    when (h.phase) {
        CompPhase.Ready -> return false
        CompPhase.Connecting -> Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text(h.step, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp))
        }
        CompPhase.NotInstalled -> Column(modifier.fillMaxSize().verticalScrollCompat()) {
            InfoBanner(L.t("「$feature」需要在 DSH 所在服务器上安装扩展包 DSH Mobile Companion。只装 DSH 和移动端插件时，会话、文件、插件、模型、MCP、定时任务、内置浏览器等核心功能照常可用。",
                "\"$feature\" needs the DSH Mobile Companion server package on the DSH host. With only DSH + the mobile plugin, the core features (sessions, files, plugins, models, MCP, schedules, built-in browser) work as usual."), "info")
            CompanionInstallGuide(ctx, modules)
            if (h.error.isNotBlank()) Text(L.t("探测结果：", "Probe: ") + h.error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            Button(onClick = onRetry, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { Text(L.t("装好了，重新检测", "Installed — check again")) }
        }
        CompPhase.NeedsPairing -> Column(modifier.fillMaxSize().verticalScrollCompat()) {
            InfoBanner(L.t("这台服务器的扩展包已经和另一台手机（或这台手机重装前）配对。为安全起见，需要在服务器上清除配对后再连接：",
                "The companion on this server is already paired with another phone (or this phone before a reinstall). For safety, clear the pairing on the server, then reconnect:"), "warn")
            CompanionCmdBox(ctx, "sudo dsh-companion reset-pairing")
            Text(L.t("插件形态 / 非 root 安装：dsh-companion reset-pairing（不加 sudo）", "Plugin form / non-root install: dsh-companion reset-pairing (no sudo)"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onRetry, modifier = Modifier.padding(12.dp)) { Text(L.t("已清除，重新连接", "Cleared — reconnect")) }
        }
        CompPhase.Failed -> Column(modifier.fillMaxSize().verticalScrollCompat()) {
            InfoBanner(L.t("连不上宿主的扩展包：", "Couldn't reach the host's companion: ") + h.error, "error")
            Row(Modifier.padding(horizontal = 12.dp)) {
                Button(onClick = onRetry) { Text(L.t("重试", "Retry")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { copyText(ctx, "diagnostics", "companion ${DshCompanion.HUB_PORT}: ${h.error}"); toast(ctx, L.t("已复制诊断", "Diagnostics copied")) }) { Text(L.t("复制诊断", "Copy diagnostics")) }
            }
            SectionHeader(L.t("还没安装？", "Not installed yet?"))
            CompanionInstallGuide(ctx, modules)
        }
    }
    return true
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.verticalScroll(androidx.compose.foundation.rememberScrollState())

@Composable
fun CompanionCmdBox(ctx: Context, cmd: String) {
    Surface(color = com.qdmz.dsh.ui.theme.DshColors.semantic.codeBg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            SelectionContainer(Modifier.weight(1f).padding(vertical = 8.dp)) { Text(cmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            IconButton(onClick = { copyText(ctx, "command", cmd); toast(ctx, L.t("已复制命令", "Command copied")) }) { Icon(Icons.Default.ContentCopy, L.t("复制", "Copy"), Modifier.size(18.dp)) }
        }
    }
}

@Composable
fun CompanionInstallGuide(ctx: Context, modules: List<String>) {
    SectionHeader(L.t("在 DSH 所在服务器上执行", "Run on the DSH server"))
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
