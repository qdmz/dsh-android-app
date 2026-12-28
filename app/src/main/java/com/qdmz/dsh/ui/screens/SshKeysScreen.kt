package com.qdmz.dsh.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * SSH 密钥页：Gitee / GitHub 各一把宿主机钥匙（~/.ssh/dsh_<platform>_ed25519）。
 * 私有仓克隆/推送靠它（连接器令牌在 Companion 保险库，扩展拿不到）；
 * 私钥不出宿主机，这里只显示公钥与指纹。数据走扩展 /ssh/* 路由。
 * GitHub 没有仓库列表页：克隆入口在本页底部手动填 owner/repo。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SshKeysScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }

    var platforms by remember { mutableStateOf<JsonObject?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var testResult by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notInstalled by remember { mutableStateOf(false) }
    var ghOwner by remember { mutableStateOf("") }
    var ghRepo by remember { mutableStateOf("") }
    var cloneMsg by remember { mutableStateOf<String?>(null) }

    fun open(url: String) {
        if (url.isBlank()) return
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { copyText(ctx, "url", url); toast(ctx, L.t("已复制链接", "Link copied")) }
    }
    fun failWith(e: Exception) {
        if (DevtoolsApi.isNotInstalled(e)) notInstalled = true else error = e.userText()
    }
    fun load() {
        scope.launch {
            try {
                platforms = dev.sshStatus().o("platforms")
                notInstalled = false
            } catch (e: Exception) { failWith(e) }
        }
    }
    fun generate(platform: String) {
        if (busy != null) return
        busy = "gen-$platform"; error = null
        scope.launch {
            try {
                dev.sshGenerate(platform)
                platforms = dev.sshStatus().o("platforms")
            } catch (e: Exception) { failWith(e) }
            busy = null
        }
    }
    fun test(platform: String) {
        if (busy != null) return
        busy = "test-$platform"; error = null
        scope.launch {
            try {
                val r = dev.sshTest(platform)
                val msg = if (r.bool("authorized")) {
                    L.t("已授权，克隆/推送可用", "Authorized — clone/push will work")
                } else {
                    L.t("未授权：把公钥加到平台 SSH 设置页后再测", "Not authorized — add the public key on the platform's SSH settings page, then test again")
                }
                testResult = testResult + (platform to msg)
            } catch (e: Exception) { failWith(e) }
            busy = null
        }
    }
    fun cloneGithub() {
        if (busy != null || ghOwner.isBlank() || ghRepo.isBlank()) return
        busy = "clone-github"; error = null; cloneMsg = null
        scope.launch {
            try {
                val r = dev.githubClone(ghOwner.trim(), ghRepo.trim())
                cloneMsg = L.t("已克隆到 ", "Cloned to ") + r.str("path") +
                    L.t("，去「工作区与文件」添加该目录。", ". Add it under Workspaces & files.")
            } catch (e: ApiError) {
                when {
                    e.code == "ALREADY_CLONED" -> cloneMsg =
                        L.t("已在宿主机上：", "Already on the host: ") + e.details.str("path")
                    e.code == "AUTH_FAILED" && e.details.str("publicKey").isNotBlank() -> {
                        load()
                        cloneMsg = L.t("私有仓库：把下方 GitHub 公钥加到 GitHub SSH 设置页，再点克隆。",
                            "Private repo: add the GitHub public key below on GitHub's SSH settings page, then clone again.")
                    }
                    else -> failWith(e)
                }
            } catch (e: Exception) { failWith(e) }
            busy = null
        }
    }

    LaunchedEffect(Unit) { load() }

    ScreenScaffold(
        title = L.t("SSH 密钥", "SSH keys"),
        subtitle = L.t("私有仓克隆 / 推送用", "For cloning / pushing private repos"),
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { load() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (notInstalled) {
                DevtoolsMissingBox { load() }
                return@Column
            }
            error?.let { InfoBanner(it, "error") }
            Text(
                L.t("连接器令牌存在服务器保险库里，克隆私有仓库靠宿主机的 SSH 密钥：每平台一把，私钥不出宿主机。生成后把公钥加到对应平台的 SSH 设置页，即可一键克隆和推送。",
                    "Connector tokens live in the server vault, so private-repo clone/push uses host SSH keys: one per platform, private key never leaves the host. Generate, add the public key on the platform's SSH settings page, then clone and push."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            listOf(
                Triple("gitee", "Gitee", "https://gitee.com/profile/sshkeys"),
                Triple("github", "GitHub", "https://github.com/settings/keys"),
            ).forEach { (platform, label, settingsUrl) ->
                val st = platforms.o(platform)
                DshCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, null)
                            Spacer(Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusChip(
                                if (st.bool("exists")) L.t("已生成", "Generated") else L.t("未生成", "Not generated"),
                                null,
                            )
                        }
                        if (st.bool("exists")) {
                            if (st.str("fingerprint").isNotBlank()) {
                                Text(
                                    L.t("指纹 ", "Fingerprint ") + st.str("fingerprint"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            Text(
                                st.str("publicKey"),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        testResult[platform]?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        }
                        Row(
                            Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!st.bool("exists")) {
                                Button(onClick = { generate(platform) }, enabled = busy == null) {
                                    if (busy == "gen-$platform") {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(L.t("生成密钥", "Generate key"))
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        copyText(ctx, "ssh-public-key", st.str("publicKey"))
                                        toast(ctx, L.t("已复制公钥", "Public key copied"))
                                    },
                                ) { Text(L.t("复制公钥", "Copy key")) }
                                OutlinedButton(onClick = { test(platform) }, enabled = busy == null) {
                                    if (busy == "test-$platform") {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(L.t("测试连接", "Test connection"))
                                }
                            }
                            TextButton(onClick = { open(st.str("settingsUrl").ifBlank { settingsUrl }) }) {
                                Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(L.t("打开 SSH 设置页", "Open SSH settings"))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            DshCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        L.t("克隆 GitHub 仓库", "Clone a GitHub repo"),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        L.t("GitHub 没有仓库列表页，在这里填 owner / repo 克隆到宿主机 ~/code/<repo>；Gitee 仓库在 Gitee 页列表里直接点克隆。",
                            "GitHub has no repo list page; enter owner / repo here to clone into ~/code/<repo> on the host. Gitee repos clone from the Gitee page list."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(
                        Modifier.padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = ghOwner, onValueChange = { ghOwner = it },
                            label = { Text("owner") }, singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = ghRepo, onValueChange = { ghRepo = it },
                            label = { Text("repo") }, singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    cloneMsg?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    Button(
                        onClick = { cloneGithub() },
                        enabled = busy == null && ghOwner.isNotBlank() && ghRepo.isNotBlank(),
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        if (busy == "clone-github") {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(L.t("克隆中…", "Cloning…"))
                        } else {
                            Icon(Icons.Default.Download, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(L.t("克隆到工作区", "Clone to workspace"))
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
