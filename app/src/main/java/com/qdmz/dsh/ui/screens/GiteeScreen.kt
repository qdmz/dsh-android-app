package com.qdmz.dsh.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/**
 * Gitee 页：仓库列表 → 点仓库看 PR / Issues / 流水线 tab。
 * 数据走宿主独立扩展 dsh-mobile-devtools 的 /gitee/ 路由（经 DevtoolsApi 转发），
 * token 在服务器凭据库（credentialRef=gitee），手机不碰；未连接时明确提示去「连接器」页配置。
 * 流水线（Gitee Go）无公开 OpenAPI：tab 里是状态占位 + 跳转 Gitee 网页链接，不编造状态。
 * 抽屉挂载由协调者在 Nav/Root 集成，本文件只提供 GiteeScreen()。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiteeScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }

    var connected by remember { mutableStateOf<Boolean?>(null) }
    var account by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var tab by remember { mutableStateOf(0) } // 0 PR / 1 Issues / 2 流水线
    var pullState by remember { mutableStateOf("open") }
    var issueState by remember { mutableStateOf("open") }
    var pulls by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var issues by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var pipelines by remember { mutableStateOf<JsonObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notInstalled by remember { mutableStateOf(false) }
    var cloningFor by remember { mutableStateOf<String?>(null) }
    var cloneDonePath by remember { mutableStateOf<String?>(null) }
    var cloneAuthKey by remember { mutableStateOf<Pair<String, String>?>(null) } // publicKey to settingsUrl

    fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun open(url: String) {
        if (url.isBlank()) return
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { copyText(ctx, "url", url); toast(ctx, L.t("已复制链接", "Link copied")) }
    }
    fun failWith(e: Exception) {
        if (DevtoolsApi.isNotInstalled(e)) notInstalled = true else error = e.userText()
    }

    fun loadRepos() {
        loading = true; error = null; notInstalled = false
        scope.launch {
            try {
                val s = dev.call("GET", "gitee/status")
                connected = s.bool("connected")
                account = s.str("account")
                repos = if (connected == true) dev.call("GET", "gitee/repos?perPage=50").devtoolsList("repos") else emptyList()
            } catch (e: Exception) { failWith(e) }
            loading = false
        }
    }

    fun loadTab(repo: JsonObject, which: Int) {
        val owner = repo.str("owner").ifBlank { repo.str("fullName").substringBefore('/') }
        val name = repo.str("name").ifBlank { repo.str("fullName").substringAfter('/') }
        if (owner.isBlank() || name.isBlank()) return
        loading = true; error = null
        scope.launch {
            try {
                when (which) {
                    0 -> pulls = dev.call("GET", "gitee/pulls?owner=${enc(owner)}&repo=${enc(name)}&state=$pullState&perPage=50").devtoolsList("pulls")
                    1 -> issues = dev.call("GET", "gitee/issues?owner=${enc(owner)}&repo=${enc(name)}&state=$issueState&perPage=50").devtoolsList("issues")
                    else -> pipelines = dev.call("GET", "gitee/pipelines?owner=${enc(owner)}&repo=${enc(name)}")
                }
            } catch (e: Exception) { failWith(e) }
            loading = false
        }
    }

    fun cloneRepo(repo: JsonObject) {
        val owner = repo.str("owner").ifBlank { repo.str("fullName").substringBefore('/') }
        val name = repo.str("name").ifBlank { repo.str("fullName").substringAfter('/') }
        if (owner.isBlank() || name.isBlank() || cloningFor != null) return
        cloningFor = repo.str("fullName")
        scope.launch {
            try {
                val r = dev.giteeClone(owner, name)
                cloneDonePath = r.str("path")
            } catch (e: ApiError) {
                when {
                    e.code == "ALREADY_CLONED" -> cloneDonePath = e.details.str("path")
                    e.code == "AUTH_FAILED" && e.details.str("publicKey").isNotBlank() ->
                        cloneAuthKey = e.details.str("publicKey") to e.details.str("settingsUrl")
                            .ifBlank { "https://gitee.com/profile/sshkeys" }
                    else -> failWith(e)
                }
            } catch (e: Exception) { failWith(e) }
            cloningFor = null
        }
    }

    LaunchedEffect(Unit) { loadRepos() }

    val sel = selected
    ScreenScaffold(
        title = "Gitee",
        subtitle = when {
            sel != null -> sel.str("fullName")
            connected == true -> L.t("已连接 ", "Connected ") + account
            else -> L.t("仓库 / PR / Issues / 流水线", "Repos / PRs / Issues / Pipelines")
        },
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { if (sel == null) loadRepos() else loadTab(sel, tab) }) {
                Icon(Icons.Default.Refresh, L.t("刷新", "Refresh"))
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                notInstalled -> DevtoolsMissingBox { loadRepos() }
                connected == false -> EmptyBox(
                    L.t("还没有连接 Gitee：去「连接器」页，用 Gitee 私人令牌（设置 → 安全设置 → 私人令牌，scope 勾 user_info/projects/pull_requests/issues/notes）连接后，再回来这里看仓库、PR 和 Issues。",
                        "Gitee isn't connected yet: go to the Connectors page and connect with a Gitee personal access token (Settings → Security → Personal access tokens; scopes user_info/projects/pull_requests/issues/notes), then come back for repos, PRs and Issues."),
                    Icons.Default.AccountTree,
                )
                sel == null -> {
                    error?.let { InfoBanner(it, "error") }
                    if (repos.isEmpty() && !loading && error == null && connected == true) {
                        EmptyBox(L.t("这个账号下没有可见仓库。", "No visible repositories under this account."), Icons.Default.AccountTree)
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        itemsIndexed(repos, key = { i, it -> "r-$i-${it.str("fullName")}" }) { _, r ->
                            DshCard(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                                onClick = {
                                    selected = r; tab = 0; pulls = emptyList(); issues = emptyList(); pipelines = null
                                    loadTab(r, 0)
                                },
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.AccountTree, null)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(r.str("fullName"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (r.str("description").isNotBlank()) {
                                                Text(r.str("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        if (r.bool("private")) StatusChip(L.t("私有", "Private"), null)
                                        Icon(Icons.Default.ChevronRight, null)
                                    }
                                    val meta = listOf(
                                        r.str("language"),
                                        r.str("defaultBranch").takeIf { it.isNotBlank() }?.let { L.t("默认分支 $it", "default $it") } ?: "",
                                        "★ ${r.int("stars")}",
                                        L.t("未关 Issue ${r.int("openIssues")}", "${r.int("openIssues")} open issues"),
                                    ).filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = { cloneRepo(r) },
                                            enabled = cloningFor == null,
                                        ) {
                                            if (cloningFor == r.str("fullName")) {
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
                            }
                        }
                    }
                }
                else -> {
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { selected = null }) {
                            Icon(Icons.Default.ArrowBack, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(L.t("返回仓库列表", "Back to repos"))
                        }
                        Spacer(Modifier.weight(1f))
                        if (sel.str("htmlUrl").isNotBlank()) {
                            TextButton(onClick = { open(sel.str("htmlUrl")) }) {
                                Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(L.t("在 Gitee 打开", "Open on Gitee"))
                            }
                        }
                    }
                    TabRow(selectedTabIndex = tab) {
                        Tab(tab == 0, { tab = 0; loadTab(sel, 0) }, text = { Text("Pull Requests") })
                        Tab(tab == 1, { tab = 1; loadTab(sel, 1) }, text = { Text("Issues") })
                        Tab(tab == 2, { tab = 2; loadTab(sel, 2) }, text = { Text(L.t("流水线", "Pipelines")) })
                    }
                    error?.let { InfoBanner(it, "error") }
                    when (tab) {
                        0 -> {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("open" to L.t("打开", "Open"), "merged" to L.t("已合并", "Merged"), "closed" to L.t("已关闭", "Closed"), "all" to L.t("全部", "All")).forEach { (v, label) ->
                                    FilterChip(pullState == v, { pullState = v; loadTab(sel, 0) }, label = { Text(label) })
                                }
                            }
                            GiteeItemList(pulls, loading, L.t("没有符合条件的 Pull Request。", "No pull requests match.")) { p ->
                                GiteeRow(
                                    title = "#${p.int("number")} ${p.str("title")}",
                                    meta = listOf(
                                        p.str("state"), p.str("user"),
                                        listOf(p.str("head"), p.str("base")).filter { it.isNotBlank() }.joinToString(" → "),
                                        if (p.bool("draft")) L.t("草稿", "draft") else "",
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    onClick = { open(p.str("htmlUrl")) },
                                )
                            }
                        }
                        1 -> {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("open" to L.t("打开", "Open"), "progressing" to L.t("进行中", "In progress"), "closed" to L.t("已关闭", "Closed"), "all" to L.t("全部", "All")).forEach { (v, label) ->
                                    FilterChip(issueState == v, { issueState = v; loadTab(sel, 1) }, label = { Text(label) })
                                }
                            }
                            GiteeItemList(issues, loading, L.t("没有符合条件的 Issue。", "No issues match.")) { i ->
                                GiteeRow(
                                    title = "#${i.int("number")} ${i.str("title")}",
                                    meta = listOf(i.str("state"), i.str("user"), i.strs("labels").joinToString(", "))
                                        .filter { it.isNotBlank() }.joinToString(" · "),
                                    onClick = { open(i.str("htmlUrl")) },
                                )
                            }
                        }
                        else -> {
                            val p = pipelines
                            Column(Modifier.padding(16.dp)) {
                                InfoBanner(
                                    L.t("流水线（Gitee Go）无公开 OpenAPI，这里暂时查不到运行状态（状态占位）。点下面链接去 Gitee 网页看该仓库的流水线与构建历史。",
                                        "Pipelines (Gitee Go) have no public OpenAPI, so run status can't be shown here yet (placeholder). Open the link below to see this repo's pipelines and build history on Gitee."),
                                    "info",
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { open(p.str("url").ifBlank { sel.str("htmlUrl") }) }) {
                                    Icon(Icons.Default.OpenInNew, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(L.t("去 Gitee 看流水线", "View pipelines on Gitee"))
                                }
                                if (p.str("note").isNotBlank()) {
                                    Text(p.str("note"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                                }
                                if (p.str("url").isNotBlank()) {
                                    Text(p.str("url"), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    cloneDonePath?.let { path ->
        AlertDialog(
            onDismissRequest = { cloneDonePath = null },
            title = { Text(L.t("已在宿主机上", "On the host")) },
            text = {
                Column {
                    Text(L.t("仓库目录：", "Repository directory:"))
                    Text(path, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    Text(
                        L.t("去「工作区与文件」把这个目录添加为工作区，就能改代码、提交、推送了。",
                            "Add this directory as a workspace under Workspaces & files to edit, commit and push."),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { copyText(ctx, "path", path); toast(ctx, L.t("已复制路径", "Path copied")) }) {
                    Text(L.t("复制路径", "Copy path"))
                }
            },
            dismissButton = {
                TextButton(onClick = { cloneDonePath = null }) { Text(L.t("知道了", "OK")) }
            },
        )
    }

    cloneAuthKey?.let { (publicKey, settingsUrl) ->
        AlertDialog(
            onDismissRequest = { cloneAuthKey = null },
            title = { Text(L.t("私有仓库需要 SSH 公钥", "Private repo needs an SSH key")) },
            text = {
                Column {
                    Text(L.t("已在宿主机生成 SSH 密钥。把下面这把公钥加到 Gitee 的 SSH 设置页，再点一次「克隆到工作区」。",
                        "An SSH key was generated on the host. Add this public key on Gitee's SSH settings page, then tap Clone again."))
                    Text(publicKey, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = { copyText(ctx, "ssh-public-key", publicKey); toast(ctx, L.t("已复制公钥", "Public key copied")) }) {
                    Text(L.t("复制公钥", "Copy key"))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { open(settingsUrl) }) { Text(L.t("打开 Gitee SSH 设置", "Open Gitee SSH settings")) }
                    TextButton(onClick = { cloneAuthKey = null }) { Text(L.t("关闭", "Close")) }
                }
            },
        )
    }
}

@Composable
private fun GiteeItemList(
    items: List<JsonObject>,
    loading: Boolean,
    emptyText: String,
    row: @Composable (JsonObject) -> Unit,
) {
    if (items.isEmpty() && !loading) {
        EmptyBox(emptyText, Icons.Default.Inbox)
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        itemsIndexed(items, key = { i, it -> "n-$i-${it.int("number")}" }) { _, item -> row(item) }
    }
}

@Composable
private fun GiteeRow(title: String, meta: String, onClick: () -> Unit) {
    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
