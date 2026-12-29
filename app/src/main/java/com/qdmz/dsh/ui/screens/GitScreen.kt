package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitScreen(r: Route.Git) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws = r.workspaceId
    var repo by remember { mutableStateOf(r.repo) }
    val repoInfo = rememberLoader(repo) { api.gitRepo(ws, repo) }
    var tab by remember { mutableIntStateOf(1) }
    var repoMenu by remember { mutableStateOf(false) }
    val info = repoInfo.state.data
    ScreenScaffold(
        title = r.title,
        subtitle = info?.let { L.t("⎇ ${it.str("branch").ifBlank { if (it.bool("detached")) "游离 HEAD" else "?" }}", "⎇ ${it.str("branch").ifBlank { if (it.bool("detached")) "detached HEAD" else "?" }}") +
            (it.strOrNull("upstream")?.let { u -> " → $u" } ?: "") +
            (it.longOrNull("ahead")?.takeIf { a -> a > 0 }?.let { a -> " ↑$a" } ?: "") +
            (it.longOrNull("behind")?.takeIf { b -> b > 0 }?.let { b -> " ↓$b" } ?: "") },
        actions = {
            val repos = info?.objs("repos") ?: emptyList()
            if (repos.size > 1) Box {
                IconButton(onClick = { repoMenu = true }) { Icon(Icons.Default.SwapHoriz, L.t("切换仓库", "Switch repository")) }
                DropdownMenu(repoMenu, { repoMenu = false }) {
                    repos.forEach { rp -> DropdownMenuItem(text = { Text(rp.str("name").ifBlank { rp.str("relative").ifBlank { rp.str("root") } }) }, onClick = { repoMenu = false; repo = rp.str("root") }) }
                }
            }
            IconButton(onClick = { repoInfo.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            repoInfo.state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            TabRow(tab) {
                listOf(L.t("概览", "Overview"), L.t("变更", "Changes"), L.t("历史", "History"), L.t("分支", "Branches"), "PR").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> GitOverview(api, ws, repo)
                1 -> GitChanges(api, ws, repo) { repoInfo.reload(true) }
                2 -> GitHistory(api, ws, repo)
                3 -> GitBranches(api, ws, repo) { repoInfo.reload(true) }
                4 -> GitPrs(api, ws, repo)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitChanges(api: DshApi, ws: String, repo: String?, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status = rememberLoader(repo) { api.gitStatus(ws, repo) }
    var diffFor by remember { mutableStateOf<Pair<JsonObject, Boolean>?>(null) }
    var message by remember { mutableStateOf("") }
    var aiWritten by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pickModel by remember { mutableStateOf(false) }
    var pushPreview by remember { mutableStateOf<JsonObject?>(null) }

    fun applyStatus(j: JsonObject) { status.set(j.o("status") ?: j) }

    fun genMessage(sel: String) {
        val (p, m) = sel.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        busy = true
        scope.launch {
            try { message = api.gitCommitMessage(ws, repo, p, m).str("message"); aiWritten = true }
            catch (e: Exception) { toast(ctx, e.userText()) }
            busy = false
        }
    }

    LoadView(status) { st ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        OutlinedTextField(message, { message = it; aiWritten = false }, Modifier.fillMaxWidth(), label = { Text(L.t("提交信息", "Commit message")) }, minLines = 2, maxLines = 6)
                        if (aiWritten) Row(Modifier.padding(top = 4.dp)) { AiLabel(); Spacer(Modifier.width(4.dp)); Text(L.t("由模型根据改动生成，请检查后提交", "Generated by the model from your changes; review before committing"), style = MaterialTheme.typography.labelSmall) }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { val saved = AppState.store.commitModel; if (saved.isNotEmpty()) genMessage(saved) else pickModel = true }, enabled = !busy) {
                                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("AI 写信息", "AI message"))
                            }
                            IconButton(onClick = { pickModel = true }) { Icon(Icons.Default.Tune, L.t("选模型", "Pick model")) }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = {
                                busy = true
                                scope.launch {
                                    try { val h = api.gitCommit(ws, repo, message.trim()); toast(ctx, L.t("已提交 ${h.str("shortHash").ifBlank { h.str("hash").take(7) }}", "Committed ${h.str("shortHash").ifBlank { h.str("hash").take(7) }}")); message = ""; aiWritten = false; status.reload(true); onChanged() }
                                    catch (e: Exception) { toast(ctx, e.userText()) }
                                    busy = false
                                }
                            }, enabled = !busy && message.isNotBlank() && st.objs("staged").isNotEmpty()) { Text(L.t("提交", "Commit")) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { scope.act(ctx, onDone = onChanged) { applyStatus(api.gitStage(ws, repo, emptyList(), false)) } }) { Text(L.t("全部暂存", "Stage all")) }
                            TextButton(onClick = { scope.act(ctx, onDone = onChanged) { applyStatus(api.gitStage(ws, repo, emptyList(), true)) } }) { Text(L.t("全部取消暂存", "Unstage all")) }
                            // 推送永不强推：先拉一份仓库预览（分支/上游/领先数），二次确认后才推。
                            TextButton(onClick = {
                                busy = true
                                scope.launch {
                                    try { pushPreview = api.gitRepo(ws, repo) } catch (e: Exception) { toast(ctx, e.userText()) }
                                    busy = false
                                }
                            }, enabled = !busy) { Icon(Icons.Default.CloudUpload, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("推送", "Push")) }
                            // 拉取只做 fast-forward：脏/无上游/分叉/认证失败由宿主回 code，userText 给中文提示，绝不自动合并。
                            TextButton(onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val p = com.qdmz.dsh.data.SnapshotsClient(api).gitPull(ws, repo)
                                        toast(ctx, if (p.int("changedFiles") == 0 || p.str("before") == p.str("after"))
                                            L.t("已是最新（${p.str("branch")}）", "Already up to date (${p.str("branch")})")
                                        else L.t("已拉取 ${p.str("branch")}：${p.int("changedFiles")} 个文件更新到 ${p.str("after").take(7)}", "Pulled ${p.str("branch")}: ${p.int("changedFiles")} files updated to ${p.str("after").take(7)}"))
                                        status.reload(true); onChanged()
                                    } catch (e: Exception) { toast(ctx, e.userText()) }
                                    busy = false
                                }
                            }, enabled = !busy) { Icon(Icons.Default.CloudDownload, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.t("拉取", "Pull")) }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            listOf("conflicted" to L.t("冲突", "Conflicts"), "staged" to L.t("已暂存", "Staged"), "unstaged" to L.t("未暂存", "Unstaged"), "untracked" to L.t("未跟踪", "Untracked")).forEach { (key, label) ->
                val files = st.objs(key)
                if (files.isNotEmpty()) {
                    item { SectionHeader(L.t("$label（${files.size}）", "$label (${files.size})")) }
                    items(files, key = { key + it.str("path") }) { f ->
                        ListItem(
                            modifier = Modifier.clickable { diffFor = f to (key == "staged") },
                            leadingContent = { Text(f.str("status").take(1).uppercase().ifBlank { "?" }, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                                color = when (f.str("status").take(1).uppercase()) { "A", "?" -> DshColors.add; "D" -> DshColors.del; else -> DshColors.warn }) },
                            headlineContent = { Text(f.str("path").substringAfterLast('/'), maxLines = 1) },
                            supportingContent = { Text(f.str("path") + if (f.bool("binary")) L.t(" · 二进制", " · binary") else " · +${f.int("additions")} −${f.int("deletions")}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) },
                            trailingContent = {
                                if (key != "conflicted") IconButton(onClick = {
                                    scope.act(ctx, onDone = onChanged) { applyStatus(api.gitStage(ws, repo, listOf(f.str("path")), key == "staged")) }
                                }) { Icon(if (key == "staged") Icons.Default.Remove else Icons.Default.Add, if (key == "staged") L.t("取消暂存", "Unstage") else L.t("暂存", "Stage")) }
                            },
                        )
                    }
                }
            }
            if (listOf("conflicted", "staged", "unstaged", "untracked").all { st.objs(it).isEmpty() }) item { EmptyBox(L.t("工作区干净，没有改动", "Working tree clean, no changes")) }
        }
    }
    pushPreview?.let { info ->
        val branch = info.str("branch")
        val upstream = info.strOrNull("upstream")
        val ahead = info.longOrNull("ahead") ?: 0
        val behind = info.longOrNull("behind") ?: 0
        val dirty = info.longOrNull("dirtyCount") ?: 0
        val blocked = when {
            info.bool("detached") || branch.isBlank() -> L.t("现在不在任何分支上（游离 HEAD），没法推送：回电脑上切回一条分支。", "Not on any branch (detached HEAD), so pushing isn't possible: switch back to a branch on the computer.")
            upstream == null -> L.t("分支 $branch 还没有上游分支：先在电脑上推送一次建立跟踪。", "Branch $branch has no upstream yet: push once from the computer to set up tracking.")
            else -> null
        }
        ConfirmDialog(
            L.t("推送", "Push"),
            blocked ?: L.t(
                "把分支 $branch 推送到 $upstream？\n领先 $ahead 个提交" +
                    (if (behind > 0) "\n落后远端 $behind 个提交：推送会被拒绝，先拉取再推" else "") +
                    (if (dirty > 0) "\n注意：$dirty 个未提交改动不会被推上去" else "") +
                    "\n永不强推，不会自动合并。",
                "Push branch $branch to $upstream?\nAhead by $ahead commit(s)" +
                    (if (behind > 0) "\nBehind the remote by $behind commit(s): the push will be refused — pull first" else "") +
                    (if (dirty > 0) "\nNote: $dirty uncommitted change(s) will not be pushed" else "") +
                    "\nNever force-pushes, never auto-merges."),
            if (blocked == null) L.t("推送", "Push") else L.t("知道了", "OK"),
            onDismiss = { pushPreview = null },
        ) {
            if (blocked == null) {
                busy = true
                scope.launch {
                    try {
                        val p = api.gitPush(ws, repo)
                        val n = p.longOrNull("pushedCommits")
                        toast(ctx, when {
                            n == 0L -> L.t("没有可推送的提交，已是最新（${p.str("branch")}）", "Nothing to push, already up to date (${p.str("branch")})")
                            n != null -> L.t("已推送 $n 个提交（${p.str("branch")} → ${p.strOrNull("upstream") ?: upstream}）", "Pushed $n commit(s) (${p.str("branch")} → ${p.strOrNull("upstream") ?: upstream})")
                            else -> L.t("已推送 ${p.str("branch")}", "Pushed ${p.str("branch")}")
                        })
                        status.reload(true); onChanged()
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                    busy = false
                }
            }
        }
    }
    diffFor?.let { (f, staged) -> GitDiffSheet(api, ws, repo, f.str("path"), staged, null) { diffFor = null } }
    if (pickModel) LlmModelPicker(onDismiss = { pickModel = false }) { sel -> AppState.store.commitModel = sel; genMessage(sel) }
}

/** 宿主模型目录（/llm/models）里挑一个 provider|model，用于 AI 提交信息。 */
@Composable
fun LlmModelPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val api = AppState.api ?: return
    val loader = rememberLoader { api.llmModels() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(L.t("选择写提交信息的模型", "Choose a model for the commit message")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                loader.state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (loader.state.loading) CircularProgressIndicator()
                loader.state.data?.objs("groups")?.forEach { g ->
                    val provider = g.str("provider").ifBlank { g.str("id") }
                    Text(g.str("displayName").ifBlank { g.str("name").ifBlank { provider } }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                    g.objs("models").forEach { m ->
                        val sel = "$provider|${m.str("id")}"
                        Row(Modifier.fillMaxWidth().clickable { onDismiss(); onPick(sel) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(AppState.store.commitModel == sel, null); Text(m.str("name").ifBlank { m.str("id") })
                        }
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitDiffSheet(api: DshApi, ws: String, repo: String?, path: String, staged: Boolean, commit: String?, onDismiss: () -> Unit) {
    val loader = rememberLoader(path, staged, commit) { api.gitDiff(ws, repo, path, staged, commit) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 680.dp).padding(horizontal = 8.dp)) {
            Text(path, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(8.dp))
            val d = loader.state.data
            when {
                d == null && loader.state.loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                d == null -> Text(loader.state.error ?: "", color = MaterialTheme.colorScheme.error)
                d.bool("binary") -> Text(L.t("二进制文件，无法显示差异", "Binary file, no diff to show"), Modifier.padding(16.dp))
                else -> {
                    val lines = remember(d) {
                        d.objs("hunks").flatMap { h ->
                            listOf(DiffLine('@', h.str("header"))) + h.objs("lines").map { l ->
                                DiffLine(when (l.str("kind")) { "add" -> '+'; "del" -> '-'; else -> ' ' }, l.str("text"))
                            }
                        }
                    }
                    Text("+${d.int("additions")} −${d.int("deletions")}" + if (d.bool("truncated")) L.t(" · 已截断", " · truncated") else "", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp))
                    Column(Modifier.verticalScroll(rememberScrollState())) { DiffLines(lines) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitHistory(api: DshApi, ws: String, repo: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var commits by remember(repo) { mutableStateOf<List<JsonObject>>(emptyList()) }
    var hasMore by remember(repo) { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var showFor by remember { mutableStateOf<String?>(null) }
    fun more() {
        if (loading) return
        loading = true
        scope.launch {
            try { val p = api.gitLog(ws, repo, commits.size, 40); commits = commits + p.objs("commits"); hasMore = p.bool("hasMore") } catch (e: Exception) { toast(ctx, e.userText()); hasMore = false }
            loading = false
        }
    }
    LaunchedEffect(repo) { more() }
    LazyColumn {
        items(commits, key = { it.str("hash") }) { c ->
            ListItem(modifier = Modifier.clickable { showFor = c.str("hash") },
                headlineContent = { Text(c.str("subject"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text("${c.str("shortHash")} · ${c.str("author")} · ${formatTime(isoToMs(c.str("time")))}", style = MaterialTheme.typography.labelSmall) })
        }
        if (hasMore) item { TextButton(onClick = { more() }, Modifier.fillMaxWidth()) { Text(if (loading) L.t("加载中…", "Loading…") else L.t("加载更多", "Load more")) } }
    }
    showFor?.let { h ->
        val loader = rememberLoader(h) { api.gitShow(ws, repo, h).o("commit")!! }
        var diffPath by remember { mutableStateOf<String?>(null) }
        ModalBottomSheet(onDismissRequest = { showFor = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                val c = loader.state.data
                if (c == null) { if (loader.state.loading) CircularProgressIndicator() else Text(loader.state.error ?: "") }
                else {
                    Text(c.str("subject"), style = MaterialTheme.typography.titleMedium)
                    Text("${c.str("hash")}\n${c.str("author")} · ${c.str("time")}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    if (c.str("message").isNotBlank()) Text(c.str("message"), Modifier.padding(vertical = 8.dp))
                    Text(L.t("${c.int("filesChanged")} 个文件 · +${c.int("additions")} −${c.int("deletions")}", "${c.int("filesChanged")} files · +${c.int("additions")} −${c.int("deletions")}"), style = MaterialTheme.typography.labelMedium)
                    c.objs("files").forEach { f ->
                        Text("${f.str("status")}  ${f.str("path")}", Modifier.fillMaxWidth().clickable { diffPath = f.str("path") }.padding(vertical = 6.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        diffPath?.let { p -> GitDiffSheet(api, ws, repo, p, false, h) { diffPath = null } }
    }
}

@Composable
private fun GitBranches(api: DshApi, ws: String, repo: String?, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader(repo) { api.gitBranches(ws, repo) }
    var creating by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    LoadView(loader) { b ->
        LazyColumn {
            item {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(L.t("当前：", "Current: ") + (b.strOrNull("current") ?: if (b.bool("detached")) L.t("游离 HEAD", "Detached HEAD") else "—"), Modifier.weight(1f))
                    OutlinedButton(onClick = { creating = true }) { Text(L.t("新建分支", "New branch")) }
                }
            }
            val (local, remote) = b.objs("branches").partition { !it.bool("remote") }
            item { SectionHeader(L.t("本地（${local.size}）", "Local (${local.size})")) }
            items(local, key = { "l" + it.str("name") }) { br -> BranchRow(br) { if (!br.bool("current")) confirm = br.str("name") } }
            if (remote.isNotEmpty()) {
                item { SectionHeader(L.t("远端（${remote.size}，只读）", "Remote (${remote.size}, read-only)")) }
                items(remote, key = { "r" + it.str("name") }) { br -> BranchRow(br) {} }
            }
        }
    }
    if (creating) InputDialog(L.t("新建并切换到分支", "Create and switch to branch"), label = L.t("分支名", "Branch name"), onDismiss = { creating = false }) { n ->
        if (n.isNotBlank()) scope.act(ctx, L.t("已切换到 $n", "Switched to $n"), { loader.reload(); onChanged() }) { api.gitCheckout(ws, repo, n.trim(), true) }
    }
    confirm?.let { n -> ConfirmDialog(L.t("切换分支", "Switch branch"), L.t("切换到 $n？有未提交改动时宿主会拒绝。", "Switch to $n? The host refuses if there are uncommitted changes."), L.t("切换", "Switch"), onDismiss = { confirm = null }) {
        scope.act(ctx, L.t("已切换到 $n", "Switched to $n"), { loader.reload(); onChanged() }) { api.gitCheckout(ws, repo, n, false) }
    } }
}

@Composable
private fun BranchRow(br: JsonObject, onClick: () -> Unit) {
    ListItem(modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(if (br.bool("current")) Icons.Default.CheckCircle else Icons.Default.CallSplit, null) },
        headlineContent = { Text(br.str("name"), fontWeight = if (br.bool("current")) FontWeight.Bold else null) },
        supportingContent = {
            Text(listOfNotNull(br.strOrNull("upstream")?.let { "→ $it" }, br.longOrNull("ahead")?.takeIf { it > 0 }?.let { "↑$it" },
                br.longOrNull("behind")?.takeIf { it > 0 }?.let { "↓$it" }, br.strOrNull("lastCommitShort"),
                br.strOrNull("lastCommitTime")?.let { formatTime(isoToMs(it)) }).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
        })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitPrs(api: DshApi, ws: String, repo: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf("open") }
    val loader = rememberLoader(repo, state) { api.gitPrs(ws, repo, state) }
    var detail by remember { mutableStateOf<JsonObject?>(null) }
    Column {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("open" to L.t("进行中", "Open"), "closed" to L.t("已关闭", "Closed"), "merged" to L.t("已合并", "Merged"), "all" to L.t("全部", "All")).forEach { (k, l) -> FilterChip(state == k, { state = k }, label = { Text(l) }) }
        }
        LoadView(loader) { d ->
            LazyColumn {
                if (d.bool("notGithub")) item { EmptyBox(L.t("这个仓库的远端不是 GitHub，PR 功能不可用", "This repository's remote isn't GitHub; PRs are unavailable")) }
                else if (d.objs("prs").isEmpty()) item { EmptyBox(L.t("当前分支没有 PR", "No PR for the current branch")) }
                items(d.objs("prs"), key = { it.int("number") }) { pr ->
                    ListItem(modifier = Modifier.clickable { detail = pr },
                        headlineContent = { Text("#${pr.int("number")} ${pr.str("title")}") },
                        supportingContent = { Text("${pr.str("headBranch")} → ${pr.str("baseBranch")} · ${pr.str("author")}" + if (pr.bool("draft")) L.t(" · 草稿", " · draft") else "", style = MaterialTheme.typography.labelSmall) },
                        trailingContent = { Tag(when (pr.str("state")) { "open" -> L.t("进行中", "Open"); "merged" -> L.t("已合并", "Merged"); else -> L.t("已关闭", "Closed") }) })
                }
            }
        }
    }
    detail?.let { pr ->
        val n = pr.int("number")
        val checks = rememberLoader(n) { api.gitPrChecks(ws, repo, n).objs("checks") }
        val comments = rememberLoader(n) { api.gitPrComments(ws, repo, n).objs("comments") }
        var merge by remember { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("#$n ${pr.str("title")}", style = MaterialTheme.typography.titleMedium)
                Text(L.t("${pr.str("headBranch")} → ${pr.str("baseBranch")} · 可合并：", "${pr.str("headBranch")} → ${pr.str("baseBranch")} · mergeable: ") + when (pr.boolOrNull("mergeable")) { true -> L.t("是", "Yes"); false -> L.t("否", "No"); null -> L.t("计算中", "Computing") }, style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    if (pr.str("url").isNotEmpty()) OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pr.str("url")))) }) { Text(L.t("在浏览器打开", "Open in browser")) }
                    if (pr.bool("draft") && pr.str("state") == "open") OutlinedButton(onClick = { scope.act(ctx, L.t("已标为可评审", "Marked ready for review"), { loader.reload(); detail = null }) { api.gitPrReady(ws, repo, n) } }) { Text(L.t("标为可评审", "Mark ready for review")) }
                    if (pr.str("state") == "open") Button(onClick = { merge = true }) { Text(L.t("合并", "Merge")) }
                }
                SectionHeader(L.t("检查", "Checks"))
                checks.state.data?.let { list ->
                    if (list.isEmpty()) Text(L.t("没有检查", "No checks"), style = MaterialTheme.typography.bodySmall)
                    list.forEach { c ->
                        val concl = c.str("conclusion")
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(when (concl) { "success" -> Icons.Default.CheckCircle; "pending" -> Icons.Default.HourglassTop; "failure" -> Icons.Default.Cancel; else -> Icons.Default.RemoveCircleOutline }, null,
                                Modifier.size(16.dp), tint = when (concl) { "success" -> DshColors.add; "failure" -> DshColors.del; else -> MaterialTheme.colorScheme.outline })
                            Spacer(Modifier.width(6.dp)); Text(c.str("name"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } ?: Text(checks.state.error ?: L.t("加载中…", "Loading…"), style = MaterialTheme.typography.bodySmall)
                SectionHeader(L.t("评论", "Comments"))
                comments.state.data?.let { list ->
                    if (list.isEmpty()) Text(L.t("没有评论", "No comments"), style = MaterialTheme.typography.bodySmall)
                    list.forEach { c ->
                        Text("${c.str("author")} · ${formatTime(isoToMs(c.str("createdAt")))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        MarkdownText(c.str("body"), Modifier.padding(bottom = 8.dp))
                    }
                } ?: Text(comments.state.error ?: L.t("加载中…", "Loading…"), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(24.dp))
            }
        }
        if (merge) ChoiceDialog(L.t("合并方式", "Merge method"), listOf("squash" to L.t("Squash 合并", "Squash merge"), "merge" to L.t("Merge 提交", "Merge commit")), null, { merge = false }) { m ->
            scope.act(ctx, L.t("已合并 #$n", "Merged #$n"), { loader.reload(); detail = null }) { api.gitPrMerge(ws, repo, n, m) }
        }
    }
}


/** 仓库概览（GET /git/overview）：分支、上游、领先落后、最近提交、工作区状态等，按字段人话展示。 */
@Composable
private fun GitOverview(api: DshApi, ws: String, repo: String?) {
    val loader = rememberLoader(repo) { api.gitOverview(ws, repo) }
    LoadView(loader) { d ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val recent = d.objs("recentCommits").ifEmpty { d.objs("commits") }.ifEmpty { d.objs("log") }
            ReadableData(JsonObject(d.filterKeys { it !in setOf("ok", "recentCommits", "commits", "log") }), title = L.t("仓库概览", "Repository overview"))
            if (recent.isNotEmpty()) {
                SectionHeader(L.t("最近提交", "Recent commits"))
                recent.take(20).forEach { c ->
                    ListItem(headlineContent = { Text(c.str("subject").ifBlank { c.str("message") }, maxLines = 2) },
                        supportingContent = { Text(listOf(c.str("shortHash").ifBlank { c.str("hash").take(7) }, c.str("author").ifBlank { c.str("authorName") }, c.str("date").ifBlank { c.str("relativeDate") }).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall) })
                }
            }
        }
    }
}
