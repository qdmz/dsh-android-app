package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.LocalVault
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 凭据安全卡：每条凭据可选「只存手机 / 服务器自用 / 两者并存」。
 * 手机端：EncryptedSharedPreferences；进入页面、查看/编辑密码需生物识别或设备锁。
 * 服务器端：扩展包凭据库（AES-256-GCM，密钥只在服务器本地），agent 用 dsh-credentials MCP 的 fill_login 经 CDP 填表，密码不进 agent 上下文。
 * 「只存手机」的凭据：服务器发起请求 → 这里弹窗 → 批准后经加密预览管道一次性下发，服务器不落盘。
 */
private enum class CredTab { List, Requests, Audit }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CredentialsScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = rememberDeviceAuth()
    var unlocked by remember { mutableStateOf(false) }
    val h = rememberCompanion()
    val host by AppState.host.collectAsState()
    val local by LocalVault.creds.collectAsState()
    var server by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var audit by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var tab by remember { mutableStateOf(CredTab.List) }
    var edit by remember { mutableStateOf<LocalVault.Cred?>(null) }
    var creating by remember { mutableStateOf(false) }
    var mcpAdded by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun reload() {
        val c = h.client ?: return
        scope.launch {
            try {
                server = withContext(Dispatchers.IO) { c.credentials() }
                audit = withContext(Dispatchers.IO) { c.audit() }
                mcpAdded = try { DshCompanion.mcpAdded(api.hostSettings(), "credentials") } catch (_: Exception) { null }
            } catch (e: Exception) { toast(ctx, e.userText()) }
        }
    }
    LaunchedEffect(Unit) { auth.require(L.t("打开凭据安全卡", "Open the credential vault"), onFail = { toast(ctx, it); com.qdmz.dsh.ui.Nav.pop() }) { unlocked = true } }
    LaunchedEffect(h.version) { if (h.phase == CompPhase.Ready) reload() }

    fun save(c: LocalVault.Cred, password: String?, totp: String?) {
        busy = true
        scope.launch {
            try {
                val full = c.copy(password = password ?: c.password, totp = totp ?: c.totp)
                val iid = host?.instanceId
                // 手机侧：phone / both 存全部；server 只留元数据
                LocalVault.upsert(if (full.mode == "server") full.copy(password = "", totp = "", hosts = listOfNotNull(iid)) else full.copy(hosts = if (full.mode == "both") listOfNotNull(iid) else emptyList()))
                h.client?.let { cl ->
                    withContext(Dispatchers.IO) { cl.saveCredential(full.id, full.site, full.username, if (full.mode == "phone") null else full.password, if (full.mode == "phone") null else full.totp, full.note, full.mode) }
                }
                if (h.client == null && full.mode != "phone") toast(ctx, L.t("已存到手机；扩展包未连接，服务器端稍后再同步", "Saved on the phone; companion not connected, sync to the server later"))
                else toast(ctx, L.t("已保存", "Saved"))
                reload()
            } catch (e: Exception) { toast(ctx, e.userText()) } finally { busy = false; edit = null; creating = false }
        }
    }

    fun delete(id: String) {
        scope.launch {
            LocalVault.remove(id)
            try { h.client?.let { withContext(Dispatchers.IO) { it.deleteCredential(id) } } } catch (e: Exception) { toast(ctx, e.userText()) }
            reload()
        }
    }

    ScreenScaffold(L.t("凭据", "Credentials"), subtitle = com.qdmz.dsh.AppFlavor.pick(L.t("密码不经过 AI · 生物识别保护", "Passwords never reach the AI · biometric-protected"), L.t("密码不经过 AI · 本机验证保护", "Passwords never reach the AI · protected by local verification")), navigationIcon = { DrawerButton() },
        actions = { IconButton(onClick = { reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } },
        fab = { if (unlocked && tab == CredTab.List) ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("添加凭据", "Add credential")) }) }) { pad ->
        if (!unlocked) {
            Column(Modifier.padding(pad).fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyBox(com.qdmz.dsh.AppFlavor.pick(L.t("凭据受系统锁屏 / 生物识别保护，验证后才能查看。", "Credentials are protected by your screen lock / biometrics."),
                    L.t("凭据受本机验证保护（Windows Hello 或桌面版保护密码），验证后才能查看。", "Credentials are protected by local verification (Windows Hello or the desktop app's protection password).")), Icons.Default.Lock, L.t("凭据已锁定", "Vault locked"))
                Button(onClick = { auth.require(L.t("打开凭据安全卡", "Open the credential vault")) { unlocked = true } }) { Text(L.t("验证后查看", "Verify to open")) }
            }
            return@ScreenScaffold
        }
        Column(Modifier.padding(pad)) {
            TabRow(selectedTabIndex = tab.ordinal) {
                Tab(tab == CredTab.List, { tab = CredTab.List }, text = { Text(L.t("凭据", "Credentials")) })
                Tab(tab == CredTab.Requests, { tab = CredTab.Requests }, text = { Text(L.t("审批", "Approvals")) })
                Tab(tab == CredTab.Audit, { tab = CredTab.Audit }, text = { Text(L.t("审计", "Audit")) })
            }
            when (tab) {
                CredTab.List -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item {
                        when (h.phase) {
                            CompPhase.Ready -> {
                                if (mcpAdded == true) InfoBanner(L.t("凭据 MCP 已加到 DSH（服务器名 credentials）：agent 用 list_sites 查看站点、fill_login 在服务器浏览器里登录，看不到密码。",
                                    "The credentials MCP is in DSH (server name credentials): the agent uses list_sites and fill_login in the server browser, without ever seeing passwords."), "ok")
                                else InfoBanner(L.t("把凭据 MCP 加到 DSH 后，agent 才能用这些凭据自动登录（需要服务器浏览器模块）。", "Add the credentials MCP to DSH so the agent can sign in with these (needs the server browser module)."), "warn") {
                                    TextButton(onClick = { scope.act(ctx, L.t("已加到 DSH，新会话里可用", "Added to DSH; available in new sessions"), { reload() }) { DshCompanion.addMcp(api, "credentials")?.let { throw IllegalStateException(it) } } }) { Text(L.t("加到 DSH", "Add to DSH")) }
                                }
                                if (h.status?.browserCdp == false) InfoBanner(L.t("服务器浏览器没有运行：fill_login 需要它（扩展包 --browser 模块）。凭据仍可保存。", "The server browser isn't running: fill_login needs it (companion --browser module). You can still save credentials."), "warn")
                            }
                            CompPhase.Connecting -> InfoBanner(h.step, "info")
                            CompPhase.NotInstalled -> InfoBanner(L.t("服务器上还没有扩展包：现在可以「只存手机」，agent 暂时用不到这些凭据。装上扩展包后可存到服务器（安装命令在下方）。", "No companion on the server yet: phone-only storage works; the agent can't use these until the companion is installed (commands below)."), "info")
                            else -> InfoBanner(L.t("暂时连不上服务器扩展包：现在只能「只存手机」。原因见下方。", "Can't reach the server companion right now: only phone-only storage works. Details below."), "warn")
                        }
                    }
                    val serverOnly = server.filter { s -> local.none { it.id == s.str("id") } }
                    if (local.isEmpty() && serverOnly.isEmpty()) item { EmptyBox(L.t("还没有凭据。点「添加凭据」，选保存位置：只存手机 / 服务器自用 / 两者并存。", "No credentials yet. Tap \"Add credential\" and pick where to keep it: phone only / server / both.")) }
                    items(local.sortedBy { it.site }, key = { "l:" + it.id }) { c ->
                        val onServer = server.any { it.str("id") == c.id }
                        CredRow(c.site, c.username, c.mode, c.totp.isNotBlank() || server.firstOrNull { it.str("id") == c.id }?.bool("hasTotp") == true,
                            if (c.mode != "phone" && !onServer && h.phase == CompPhase.Ready) L.t("未同步到服务器", "Not synced to server") else c.note) {
                            auth.require(L.t("查看或编辑 ${c.site} 的凭据", "View or edit ${c.site}")) { edit = c }
                        }
                    }
                    if (serverOnly.isNotEmpty()) item { SectionHeader(L.t("只在服务器上（别的手机添加或本机重装前）", "Only on the server (added elsewhere / before reinstall)")) }
                    items(serverOnly, key = { "s:" + it.str("id") }) { s ->
                        CredRow(s.str("site"), s.str("username"), s.str("mode"), s.bool("hasTotp"), s.str("note")) {
                            auth.require(L.t("编辑 ${s.str("site")}", "Edit ${s.str("site")}")) { edit = LocalVault.Cred(s.str("id"), s.str("site"), s.str("username"), note = s.str("note"), mode = s.str("mode")) }
                        }
                    }
                    if (h.phase == CompPhase.NotInstalled) item {
                        CollapsibleSection(L.t("扩展包安装命令", "Companion install commands")) { CompanionInstallGuide(ctx, listOf("credentials", "browser"), header = false) }
                        TextButton(onClick = { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(L.t("装好了，重新检测", "Installed — check again")) }
                    }
                    if (com.qdmz.dsh.AppFlavor.isDesktop && h.phase == CompPhase.Ready) item { CompanionDevicesCard(h) }
                    if (h.phase == CompPhase.Failed || h.phase == CompPhase.NeedsPairing) item {
                        CompanionGate(h, L.t("凭据（服务器端）", "Credentials (server side)"), listOf("credentials", "browser"), Modifier.heightIn(max = 2000.dp)) { scope.launch { h.close(); host?.let { h.connect(api, it.instanceId) } } }
                    }
                }
                CredTab.Requests -> ApprovalsPanel(h)
                CredTab.Audit -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                    item { InfoBanner(L.t("审计只记录时间、站点、用途和结果，不含密码。", "The audit log keeps time, site, purpose and result only, never passwords."), "info") }
                    val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
                    if (audit.isNotEmpty()) item { SectionHeader(L.t("服务器", "Server")) }
                    items(audit) { a ->
                        ListItem(headlineContent = { Text("${a.str("kind")} · ${a.str("site").ifBlank { a.str("connector").ifBlank { a.str("device") } }}", maxLines = 1) },
                            supportingContent = { Text(listOf(a.str("result").ifBlank { a.str("action") }, a.str("via"), a.str("purpose"), a.str("detail")).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { Text(fmt.format(Date(a.long("at"))), style = MaterialTheme.typography.labelSmall) })
                    }
                    val la = LocalVault.audit()
                    if (la.isNotEmpty()) item { SectionHeader(L.t("本机（手机批准记录）", "This phone (approvals)")) }
                    items(la) { a ->
                        ListItem(headlineContent = { Text(a.site) }, supportingContent = { Text(listOf(a.result, a.purpose).filter { it.isNotBlank() }.joinToString(" · ")) }, trailingContent = { Text(fmt.format(Date(a.at)), style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
        }
    }

    if (creating || edit != null) CredDialog(edit, serverReady = h.phase == CompPhase.Ready, busy = busy, onDismiss = { creating = false; edit = null },
        onDelete = edit?.let { e -> { delete(e.id); edit = null } }, onSave = ::save)
}

@Composable
internal fun CredRow(site: String, user: String, mode: String, totp: Boolean, note: String, onClick: () -> Unit) {
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), onClick = onClick) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(when (mode) { "phone" -> Icons.Default.PhoneAndroid; "server" -> Icons.Default.Dns; else -> Icons.Default.Key }, MaterialTheme.colorScheme.primary, 40)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(site, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(user.ifBlank { "—" } + if (note.isNotBlank()) " · $note" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (totp) { Tag("2FA", MaterialTheme.colorScheme.tertiaryContainer); Spacer(Modifier.width(4.dp)) }
            Tag(modeLabel(mode))
        }
    }
}

fun modeLabel(m: String) = when (m) { "phone" -> L.t("只存手机", "Phone only"); "server" -> L.t("服务器自用", "Server"); else -> L.t("两者并存", "Both") }

@Composable
private fun CredDialog(init: LocalVault.Cred?, serverReady: Boolean, busy: Boolean, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (LocalVault.Cred, String?, String?) -> Unit) {
    var site by remember { mutableStateOf(init?.site ?: "") }
    var user by remember { mutableStateOf(init?.username ?: "") }
    var pass by remember { mutableStateOf(init?.password ?: "") }
    var totp by remember { mutableStateOf(init?.totp ?: "") }
    var note by remember { mutableStateOf(init?.note ?: "") }
    var mode by remember { mutableStateOf(init?.mode ?: "both") }
    var show by remember { mutableStateOf(false) }
    var confirmDel by remember { mutableStateOf(false) }
    val passKnown = init == null || init.password.isNotBlank() || init.mode != "server"
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (init == null) L.t("添加凭据", "Add credential") else init.site) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(site, { site = it }, label = { Text(L.t("站点域名（如 github.com）", "Site domain (e.g. github.com)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text(L.t("用户名 / 邮箱", "Username / email")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pass, { pass = it }, label = { Text(if (passKnown) L.t("密码", "Password") else L.t("密码（服务器上已有，留空不改）", "Password (kept on the server; leave blank to keep)")) }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(totp, { totp = it.trim() }, label = { Text(L.t("TOTP 密钥（可选，Base32 或 otpauth://）", "TOTP secret (optional, Base32 or otpauth://)")) }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), isError = totp.isNotBlank() && !Totp.valid(totp),
                    supportingText = { if (totp.isNotBlank() && Totp.valid(totp)) Text(L.t("当前验证码 ", "Current code ") + Totp.code(totp), fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text(L.t("备注", "Note")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(L.t("保存位置", "Where to keep it"), style = MaterialTheme.typography.labelLarge)
                listOf(
                    "phone" to L.t("只存手机：agent 需要时你在手机上批准，一次性下发，服务器不落盘", "Phone only: you approve on the phone each time; sent once, never stored on the server"),
                    "server" to L.t("服务器自用：加密存服务器，agent 可自动用；手机只留站点和用户名", "Server: encrypted on the server for automatic use; the phone keeps only site & username"),
                    "both" to L.t("两者并存：两边都有，默认服务器自动用", "Both: kept in both places; the server copy is used automatically"),
                ).forEach { (m, desc) ->
                    Row(Modifier.fillMaxWidth().clickable { mode = m }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(mode == m, { mode = m }); Text(desc, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!serverReady && mode != "phone") Text(L.t("扩展包未连接：服务器端暂时无法保存。", "Companion not connected: can't save on the server right now."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                if (onDelete != null) TextButton(onClick = { confirmDel = true }) { Icon(Icons.Default.Delete, null); Text(L.t("删除这条凭据（手机和服务器）", "Delete (phone and server)")) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && normSite(site).isNotBlank() && (totp.isBlank() || Totp.valid(totp)) && (serverReady || mode == "phone"), onClick = {
                val id = init?.id ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16)
                onSave(LocalVault.Cred(id, normSite(site), user.trim(), note = note.trim(), mode = mode), pass.ifBlank { if (passKnown) "" else null }, totp.ifBlank { if (init?.totp.isNullOrBlank() && !passKnown) null else "" })
            }) { Text(if (busy) L.t("保存中…", "Saving…") else L.t("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
    if (confirmDel && onDelete != null) AlertDialog(onDismissRequest = { confirmDel = false }, title = { Text(L.t("删除凭据？", "Delete credential?")) },
        confirmButton = { TextButton(onClick = { confirmDel = false; onDelete() }) { Text(L.t("删除", "Delete")) } }, dismissButton = { TextButton(onClick = { confirmDel = false }) { Text(L.t("取消", "Cancel")) } })
}

/** 审批列表（也被全局轮询弹窗复用）。 */
@Composable
private fun ApprovalsPanel(h: CompanionHandle) {
    var items by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    LaunchedEffect(h.version, h.phase) {
        while (h.phase == CompPhase.Ready) {
            items = try { withContext(Dispatchers.IO) { h.client?.requests() ?: emptyList() } } catch (_: Exception) { items }
            delay(3000)
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        item { InfoBanner(L.t("agent 调用 fill_login 用到「只存手机」的凭据时，请求出现在这里（App 打开时任何页面也会弹窗）。批准后密码经端到端加密管道一次性下发，服务器不保存。", "When the agent's fill_login needs a phone-only credential, the request shows here (and pops up on any screen while the app is open). Approving sends it once over the end-to-end encrypted channel; the server doesn't keep it."), "info") }
        if (h.phase != CompPhase.Ready) item { EmptyBox(L.t("扩展包未连接", "Companion not connected")) }
        else if (items.isEmpty()) item { EmptyBox(L.t("没有待批准的请求", "No pending requests")) }
        items(items, key = { it.str("id") }) { r -> ApprovalCard(h, r) { items = items.filter { it.str("id") != r.str("id") } } }
    }
}

@Composable
fun ApprovalCard(h: CompanionHandle, r: JsonObject, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = rememberDeviceAuth()
    val host by AppState.host.collectAsState()
    val cred = LocalVault.findFor(r.str("site"), r.str("username"))
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(L.t("agent 请求登录 ", "Agent wants to sign in to ") + r.str("site"), style = MaterialTheme.typography.titleSmall)
            if (r.str("username").isNotBlank()) Text(L.t("账号：", "Account: ") + r.str("username"), style = MaterialTheme.typography.bodySmall)
            Text(L.t("用途：", "Purpose: ") + r.str("purpose").ifBlank { L.t("（未说明）", "(not given)") }, style = MaterialTheme.typography.bodySmall)
            if (cred == null) Text(L.t("这台手机上没有这个站点的凭据", "No credential for this site on this phone"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            Row(Modifier.padding(top = 8.dp)) {
                Button(enabled = cred != null, onClick = {
                    auth.require(L.t("批准把 ${r.str("site")} 的密码发给服务器浏览器", "Approve sending ${r.str("site")}'s password to the server browser")) {
                        scope.launch {
                            try {
                                val code = cred!!.totp.takeIf { it.isNotBlank() }?.let { Totp.code(it) }
                                withContext(Dispatchers.IO) { h.client!!.respond(r.str("id"), true, cred.username, cred.password, code) }
                                LocalVault.addAudit(LocalVault.AuditEntry(System.currentTimeMillis(), r.str("site"), r.str("purpose"), "approved", host?.instanceId ?: ""))
                                toast(ctx, L.t("已批准", "Approved")); onDone()
                            } catch (e: Exception) { toast(ctx, e.userText()) }
                        }
                    }
                }) { Text(L.t("批准", "Approve")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    scope.launch {
                        try { withContext(Dispatchers.IO) { h.client!!.respond(r.str("id"), false) } } catch (_: Exception) {}
                        LocalVault.addAudit(LocalVault.AuditEntry(System.currentTimeMillis(), r.str("site"), r.str("purpose"), "denied", host?.instanceId ?: ""))
                        onDone()
                    }
                }) { Text(L.t("拒绝", "Deny")) }
            }
        }
    }
}

/** 全局：App 在前台且这台宿主已和扩展包配对时，每 5 秒看一次有没有待批准的请求，有就弹窗。 */
@Composable
fun GlobalApprovalWatcher() {
    val host by AppState.host.collectAsState()
    val iid = host?.instanceId ?: return
    if (LocalVault.token(iid) == null) return
    val h = remember(iid) { CompanionHandle() }
    var pending by remember { mutableStateOf<JsonObject?>(null) }
    var groupPending by remember { mutableStateOf<JsonObject?>(null) }
    val groupSeen = remember { mutableStateListOf<String>() }
    val api = AppState.api ?: return
    LaunchedEffect(h) {
        while (true) {
            if (AppState.appInForeground && com.qdmz.dsh.ui.Nav.top != com.qdmz.dsh.ui.Route.Credentials) {
                if (h.phase != CompPhase.Ready) try { h.connect(api, iid, allowWake = false) } catch (_: Exception) {}
                if (h.phase == CompPhase.Ready) {
                    val list = try { withContext(Dispatchers.IO) { h.client?.requests() } } catch (_: Exception) { null }
                    if (pending == null) pending = list?.firstOrNull()
                    else if (list != null && list.none { it.str("id") == pending!!.str("id") }) pending = null
                    // 协作群里等审批的成员（不在该群进度页时提醒一下）
                    if (h.status?.hasAgents == true) {
                        val gs = try { withContext(Dispatchers.IO) { h.client?.groups() } } catch (_: Exception) { null }
                        val top = com.qdmz.dsh.ui.Nav.top
                        val waiting = gs?.firstOrNull { it.int("pendingApprovals") > 0 && !(top is com.qdmz.dsh.ui.Route.Group && top.id == it.str("id")) && it.str("id") !in groupSeen }
                        groupPending = waiting
                    }
                }
            }
            delay(if (h.phase == CompPhase.Ready) 5000 else 60000)
        }
    }
    DisposableEffect(h) { onDispose { h.close() } }
    pending?.let { r ->
        AlertDialog(onDismissRequest = {}, title = { Text(L.t("凭据审批", "Credential approval")) },
            text = { ApprovalCard(h, r) { pending = null } },
            confirmButton = { TextButton(onClick = { pending = null }) { Text(L.t("稍后", "Later")) } })
    }
    if (pending == null) groupPending?.let { g ->
        AlertDialog(onDismissRequest = { groupSeen.add(g.str("id")); groupPending = null },
            icon = { Icon(Icons.Default.Groups, null) },
            title = { Text(L.t("协作群等你审批", "A group needs your approval")) },
            text = { Text(L.t("「${g.str("goal").take(60)}」里有成员想改文件 / 执行命令，需要你允许。", "A member of \"${g.str("goal").take(60)}\" wants to change files / run commands.")) },
            confirmButton = { TextButton(onClick = { groupSeen.add(g.str("id")); groupPending = null; com.qdmz.dsh.ui.Nav.push(com.qdmz.dsh.ui.Route.Group(g.str("id"), g.str("goal").take(30))) }) { Text(L.t("去看看", "Open")) } },
            dismissButton = { TextButton(onClick = { groupSeen.add(g.str("id")); groupPending = null }) { Text(L.t("稍后", "Later")) } })
    }
}
