package com.qdmz.dsh.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * 连接器（服务器侧运行，App 管理）：GitHub（token）、Gitee（私人令牌）、Gmail / Google Drive（OAuth，自建客户端）、阿里云盘（开放平台扫码）。
 * 秘密存扩展包凭据库；每个连接器是一个 MCP（127.0.0.1:8932/mcp/<id>），一键加到 DSH。
 */
@Composable
fun ConnectorsScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val h = rememberCompanion()
    val host by AppState.host.collectAsState()
    var rows by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var settings by remember { mutableStateOf<JsonObject?>(null) }
    var dialog by remember { mutableStateOf<JsonObject?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }

    fun reload() {
        val c = h.client ?: return
        scope.launch {
            try {
                rows = withContext(Dispatchers.IO) { c.connectors() }
                settings = try { api.hostSettings() } catch (_: Exception) { null }
            } catch (e: Exception) { toast(ctx, e.userText()) }
        }
    }
    LaunchedEffect(h.version) { if (h.phase == CompPhase.Ready) reload() }

    fun action(id: String, act: String, ok: String? = null, body: Map<String, Any?> = emptyMap(), then: (JsonObject) -> Unit = {}) {
        val c = h.client ?: return
        busyId = id
        scope.launch {
            try { val r = withContext(Dispatchers.IO) { c.connector(id, act, body) }; ok?.let { toast(ctx, it) }; then(r); reload() }
            catch (e: Exception) { toast(ctx, e.userText()) } finally { busyId = null }
        }
    }

    ScreenScaffold(L.t("连接器", "Connectors"), subtitle = L.t("在服务器上运行 · 给 DSH agent 用的 MCP", "Run on the server · MCP tools for the DSH agent"), navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        if (CompanionGate(h, L.t("连接器", "Connectors"), listOf("connectors"), Modifier.padding(pad)) { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }) return@ScreenScaffold
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { InfoBanner(L.t("token / refresh token 只存在服务器的扩展包凭据库里（加密、仅本机），不在手机上、也不会出现在 agent 的对话里。连上后点「加到 DSH」，新会话里 agent 就有 mcp__<名称>__* 工具。",
                "Tokens live only in the companion vault on the server (encrypted, local only), not on the phone or in the agent's chat. Once connected, tap \"Add to DSH\" and new sessions get mcp__<name>__* tools."), "info") }
            // 列表来自宿主 Companion：旧版 Companion 不含 gitee 时真机上整行消失、
            // 无从知道要更新。缺 gitee 就补一张占位卡说明需更新宿主 Companion
            // （2026-12-26 真机反馈：连接器页没有 Gitee）
            val shownRows = if (rows.isNotEmpty() && rows.none { it.str("id") == "gitee" })
                rows + jsonOf(
                    "id" to "gitee", "name" to "Gitee", "connected" to false, "hostTooOld" to true,
                    "error" to L.t("宿主 Companion 版本过旧，未包含 Gitee 连接器：把服务器上的 Companion 更新到 1.0.10+（重新运行安装命令）后刷新本页",
                        "The host Companion is too old and has no Gitee connector: update it on the server to 1.0.10+ (re-run the installer), then refresh"),
                ) else rows
            itemsIndexed(shownRows, key = { index, r -> "c-$index-${r.str("id")}" }) { _, r ->
                val id = r.str("id")
                val connected = r.bool("connected")
                val added = DshCompanion.mcpAdded(settings, r.str("mcpName").ifBlank { id })
                DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(when (id) { "github" -> Icons.Default.Code; "gitee" -> Icons.Default.AccountTree; "gmail" -> Icons.Default.Email; "gdrive" -> Icons.Default.Cloud; else -> Icons.Default.CloudQueue }, null)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.str("name"), style = MaterialTheme.typography.titleSmall)
                                Text(if (connected) L.t("已连接 ", "Connected ") + r.str("account") else if (r.str("error").isNotBlank()) r.str("error") else L.t("未连接", "Not connected"),
                                    style = MaterialTheme.typography.bodySmall, color = if (r.str("error").isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusChip(if (connected) L.t("已连接", "Connected") else if (r.str("error").isNotBlank()) L.t("错误", "Error") else L.t("未连接", "Off"), if (connected) true else if (r.str("error").isNotBlank()) false else null)
                        }
                        if (busyId == id) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (r.bool("hostTooOld")) AssistChip(onClick = {}, label = { Text(L.t("需更新 Companion", "Update Companion")) })
                            else if (!connected) Button(onClick = { dialog = r }) { Text(L.t("连接", "Connect")) }
                            else {
                                OutlinedButton(onClick = { action(id, "test") { t -> toast(ctx, L.t("测试通过 ", "Test passed ") + t.str("account")) } }) { Text(L.t("测试", "Test")) }
                                OutlinedButton(onClick = { action(id, "disconnect", L.t("已断开", "Disconnected")) }) { Text(L.t("断开", "Disconnect")) }
                            }
                            if (added) AssistChip(onClick = {}, label = { Text(L.t("已在 DSH", "In DSH")) }, leadingIcon = { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) })
                            else if (connected) TextButton(onClick = { scope.act(ctx, L.t("已加到 DSH，新会话里可用", "Added to DSH; available in new sessions"), { reload() }) { DshCompanion.addMcp(api, r.str("mcpName").ifBlank { id }, r.str("mcpUrl").ifBlank { DshCompanion.mcpUrl(id) })?.let { throw IllegalStateException(it) } } }) { Text(L.t("加到 DSH", "Add to DSH")) }
                        }
                    }
                }
            }
            item {
                SectionHeader(L.t("百度网盘", "Baidu Netdisk"))
                InfoBanner(L.t("本版不做。可行性：百度网盘开放平台（pan.baidu.com/union）支持个人开发者，OAuth 授权码 / 设备码流程，refresh token 有效期 10 年，文件列表、搜索、分片上传、下载（需 UA pan.baidu.com）都有官方接口；分享链接接口不对普通应用开放。计划下一版按阿里云盘同样方式接入。",
                    "Not in this release. Feasibility: Baidu Netdisk Open Platform allows individual developers, OAuth code / device-code flow, 10-year refresh tokens, official list/search/chunked upload/download APIs (download needs UA pan.baidu.com); share-link API isn't open to regular apps. Planned next, same approach as Aliyun Drive."), "info")
            }
        }
    }

    dialog?.let { r -> ConnectDialog(r, h, onDismiss = { dialog = null; reload() }) }
}

@Composable
private fun ConnectDialog(r: JsonObject, h: CompanionHandle, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = r.str("id")
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var c by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(if (id == "gmail" || id == "gdrive") (if (r.bool("needsClient")) "client" else "auth") else if (id == "aliyundrive") (if (r.bool("needsClient")) "client" else "auth") else "token") }
    var authUrl by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf("") }
    var pollStatus by remember { mutableStateOf("") }
    val client = h.client

    fun run(act: String, body: Map<String, Any?>, then: (JsonObject) -> Unit) {
        busy = true
        scope.launch {
            try { val res = withContext(Dispatchers.IO) { client!!.connector(id, act, body) }; then(res) }
            catch (e: Exception) { toast(ctx, e.userText()) } finally { busy = false }
        }
    }
    fun open(url: String) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { copyText(ctx, "url", url); toast(ctx, L.t("已复制链接", "Link copied")) } }

    if (id == "aliyundrive" && qr.isNotBlank()) LaunchedEffect(qr) {
        while (true) {
            delay(2500)
            val res = try { withContext(Dispatchers.IO) { client!!.connector(id, "auth/poll") } } catch (e: Exception) { pollStatus = e.userText(); break }
            pollStatus = res.str("status")
            if (res.bool("connected")) { toast(ctx, L.t("阿里云盘已连接", "Aliyun Drive connected")); onDismiss(); break }
            if (pollStatus == "QRCodeExpired") break
        }
    }

    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("连接 ", "Connect ") + r.str("name")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    id == "github" -> {
                        Text(L.t("在 GitHub → Settings → Developer settings → Personal access tokens 创建一个 token（建议 Fine-grained，只勾需要的仓库与权限：Contents / Issues / Pull requests 读或读写）。", "Create a token at GitHub → Settings → Developer settings → Personal access tokens (fine-grained recommended; pick only the repos and permissions you need: Contents / Issues / Pull requests)."), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { open("https://github.com/settings/personal-access-tokens/new") }) { Text(L.t("打开 GitHub 创建 token", "Create a token on GitHub")) }
                        OutlinedTextField(a, { a = it.trim() }, label = { Text("Personal access token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    }
                    id == "gitee" -> {
                        Text(L.t("在 Gitee → 设置 → 安全设置 → 私人令牌 生成一个私人令牌，scope 勾选 user_info、projects、pull_requests、issues、notes（只读查看够用；notes 为评论/备注相关）。令牌只显示一次，生成后复制粘贴到下面。", "Create a personal access token at Gitee → Settings → Security → Personal access tokens, with scopes user_info, projects, pull_requests, issues and notes (enough for read-only browsing; notes covers comments). The token is shown only once — copy it and paste it below."), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { open("https://gitee.com/profile/personal_access_tokens") }) { Text(L.t("打开 Gitee 创建私人令牌", "Create a token on Gitee")) }
                        OutlinedTextField(a, { a = it.trim() }, label = { Text(L.t("私人令牌", "Personal access token")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    }
                    stage == "client" && (id == "gmail" || id == "gdrive") -> {
                        Text(L.t("Gmail 和 Google Drive 共用一个你自己的 Google Cloud OAuth 客户端（类型选「桌面应用」）。步骤见 README「连接器 → Google」：建项目 → 启用 Gmail API / Drive API → OAuth 同意屏幕（测试用户加你自己）→ 凭据 → 创建 OAuth 客户端 ID（桌面应用）。",
                            "Gmail and Drive share your own Google Cloud OAuth client (type \"Desktop app\"). Steps in the README (Connectors → Google): create a project → enable Gmail API / Drive API → OAuth consent screen (add yourself as a test user) → Credentials → OAuth client ID (Desktop app)."), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { open("https://console.cloud.google.com/apis/credentials") }) { Text(L.t("打开 Google Cloud 控制台", "Open Google Cloud console")) }
                        OutlinedTextField(a, { a = it.trim() }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(b, { b = it.trim() }, label = { Text("Client secret") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    }
                    id == "gmail" || id == "gdrive" -> {
                        Text(L.t("选一种方式授权：", "Pick how to authorize:"), style = MaterialTheme.typography.bodySmall)
                        Text(L.t("① 在服务器浏览器里授权（推荐）：授权页在服务器的 Chromium 打开，授权后自动回到扩展包，无需复制。", "① In the server browser (recommended): the consent page opens in the server's Chromium and returns to the companion automatically."), style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !busy, onClick = { run("auth/start", mapOf("openInServerBrowser" to true)) { res ->
                            if (res.bool("openedInServerBrowser")) { toast(ctx, L.t("已在服务器浏览器打开授权页", "Opened in the server browser")); Nav.push(Route.ServerBrowser); onDismiss() }
                            else { authUrl = res.str("authUrl"); toast(ctx, L.t("服务器浏览器不可用，请用方式②", "Server browser unavailable; use option ②")) }
                        } }) { Text(L.t("在服务器浏览器授权", "Authorize in server browser")) }
                        Spacer(Modifier.height(6.dp))
                        Text(L.t("② 在手机浏览器授权：授权完成后浏览器会跳到 http://127.0.0.1:${DshCompanion.HUB_PORT}/… 并显示「无法访问」，把那一页的完整地址复制回这里。", "② In the phone browser: after consent the browser lands on http://127.0.0.1:${DshCompanion.HUB_PORT}/… showing \"can't reach\"; copy that page's full address back here."), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(enabled = !busy, onClick = { run("auth/start", emptyMap()) { res -> authUrl = res.str("authUrl"); open(authUrl) } }) { Text(L.t("在手机浏览器打开授权页", "Open consent page on phone")) }
                        if (authUrl.isNotBlank()) OutlinedTextField(c, { c = it.trim() }, label = { Text(L.t("粘贴跳转后的地址", "Paste the redirected address")) }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { stage = "client" }) { Text(L.t("更换 OAuth 客户端", "Change OAuth client")) }
                    }
                    id == "aliyundrive" && stage == "client" -> {
                        Text(L.t("需要阿里云盘开放平台应用（www.alipan.com/developer 申请，个人开发者可用）。回调地址随意填（扫码授权不用它），权限勾选 user:base、file:all:read、file:all:write（分享还要 file:share:write）。只填 App ID 时用 PKCE 扫码；也可同时填 App Secret。",
                            "Needs an Aliyun Drive Open Platform app (apply at www.alipan.com/developer; individuals allowed). Any callback URL (QR login doesn't use it); scopes user:base, file:all:read, file:all:write (+ file:share:write for sharing). With only the App ID, PKCE QR login is used; you may also fill the App Secret."), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(a, { a = it.trim() }, label = { Text("App ID (client_id)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(b, { b = it.trim() }, label = { Text(L.t("App Secret（可选）", "App Secret (optional)")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(c, { c = it.trim() }, label = { Text(L.t("或直接粘贴 refresh token（可选）", "Or paste a refresh token (optional)")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    }
                    id == "aliyundrive" -> {
                        if (qr.isBlank()) {
                            Text(L.t("生成授权二维码后，用阿里云盘 App 扫码确认（可在另一台设备上打开二维码链接，或在手机上直接打开链接）。", "Generate the QR code, then scan and confirm with the Aliyun Drive app (open the link on another device, or open it directly on the phone)."), style = MaterialTheme.typography.bodySmall)
                            Button(enabled = !busy, onClick = { run("auth/start", emptyMap()) { res -> qr = res.str("qrCodeUrl") } }) { Text(L.t("生成授权二维码", "Generate QR code")) }
                        } else {
                            Text(L.t("二维码链接：", "QR link: "), style = MaterialTheme.typography.labelSmall)
                            Text(qr, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                            Row { TextButton(onClick = { open(qr) }) { Text(L.t("打开", "Open")) }; TextButton(onClick = { copyText(ctx, "qr", qr); toast(ctx, L.t("已复制", "Copied")) }) { Text(L.t("复制", "Copy")) } }
                            Text(L.t("状态：", "Status: ") + when (pollStatus) { "WaitLogin" -> L.t("等待扫码", "Waiting for scan"); "ScanSuccess" -> L.t("已扫码，等待确认", "Scanned, waiting for confirmation"); "QRCodeExpired" -> L.t("二维码已过期，请重新生成", "Expired; generate again"); "" -> "…"; else -> pollStatus }, style = MaterialTheme.typography.bodySmall)
                            if (pollStatus == "QRCodeExpired") TextButton(onClick = { qr = ""; pollStatus = "" }) { Text(L.t("重新生成", "Regenerate")) }
                        }
                        TextButton(onClick = { stage = "client" }) { Text(L.t("更换开放平台应用 / 粘贴 refresh token", "Change app / paste refresh token")) }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        },
        confirmButton = {
            when {
                id == "github" || id == "gitee" -> TextButton(enabled = !busy && a.isNotBlank(), onClick = { run("configure", mapOf("token" to a)) { res -> toast(ctx, L.t("已连接 ", "Connected ") + res.o("connector").str("account")); onDismiss() } }) { Text(L.t("连接", "Connect")) }
                stage == "client" && (id == "gmail" || id == "gdrive") -> TextButton(enabled = !busy && a.isNotBlank(), onClick = { run("configure", mapOf("clientId" to a, "clientSecret" to b)) { stage = "auth" } }) { Text(L.t("下一步", "Next")) }
                (id == "gmail" || id == "gdrive") && authUrl.isNotBlank() -> TextButton(enabled = !busy && c.contains("code="), onClick = { run("auth/finish", mapOf("redirectUrl" to c)) { res -> toast(ctx, L.t("已授权 ", "Authorized ") + res.str("account")); onDismiss() } }) { Text(L.t("完成授权", "Finish")) }
                id == "aliyundrive" && stage == "client" -> TextButton(enabled = !busy && a.isNotBlank(), onClick = { run("configure", buildMap { put("clientId", a); if (b.isNotBlank()) put("clientSecret", b); if (c.isNotBlank()) put("refreshToken", c) }) { res -> if (res.bool("ok")) { toast(ctx, L.t("阿里云盘已连接", "Aliyun Drive connected")); onDismiss() } else stage = "auth" } }) { Text(L.t("下一步", "Next")) }
                else -> TextButton(onClick = onDismiss) { Text(L.t("关闭", "Close")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}
