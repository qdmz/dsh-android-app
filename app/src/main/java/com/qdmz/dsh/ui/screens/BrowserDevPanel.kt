package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.data.devtoolsCellText
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

private enum class DevTab { Console, Network, Cookies }

/**
 * 服务器浏览器增强面板（一期第二版）：控制台 / 网络 / Cookie 三个 tab + JS 执行输入框。
 * 数据走宿主独立扩展 dsh-mobile-devtools（经 extension/data 转发，作用于服务器浏览器当前页）；
 * 宿主没装扩展时 service-unknown 降级提示。本组件不改服务器浏览器页，由协调者嵌入
 * （如查看画面下方、或底部抽屉里）；父容器须给有界高度，例如 Modifier.height(420.dp)
 * 或在 Column 里 Modifier.weight(1f)，面板内部列表自己滚动。
 * [onClose] 非空时右上角显示关闭按钮（抽屉形态用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserDevPanel(modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val api = AppState.api
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(DevTab.Console) }
    var tick by remember { mutableIntStateOf(0) }
    var expression by remember { mutableStateOf("") }
    var evalBusy by remember { mutableStateOf(false) }
    var evalResult by remember { mutableStateOf<String?>(null) }
    var evalError by remember { mutableStateOf<String?>(null) }
    var deleteCookie by remember { mutableStateOf<JsonObject?>(null) }
    var busy by remember { mutableStateOf(false) }

    val dev = remember(api) { api?.let { DevtoolsApi(it) } }
    val loader = rememberLoader(tab, tick, dev) {
        val d = dev ?: return@rememberLoader jsonOf()
        when (tab) {
            DevTab.Console -> d.browserConsole()
            DevTab.Network -> d.browserNetwork()
            DevTab.Cookies -> d.browserCookies()
        }
    }
    val notInstalled = DevtoolsApi.isNotInstalled(loader.state.cause)
    val entries = loader.state.data.devtoolsList("entries", "logs", "items", "console", "network", "cookies", "results")

    fun runEval() {
        if (expression.isBlank()) { toast(ctx, L.t("先输入要执行的 JS", "Enter some JS to run first")); return }
        if (evalBusy) return
        evalBusy = true; evalError = null
        scope.launch {
            try {
                val r = (dev ?: throw IllegalStateException(L.t("还没有连上宿主", "Not connected to a host yet"))).browserEval(expression.trim())
                val v = r["result"] ?: r["value"] ?: r["output"]
                evalResult = if (v != null) devtoolsCellText(v).ifBlank { "undefined" }
                    else r.entries.filterKeys { it != "ok" }.joinToString("\n") { (k, x) -> "$k = ${devtoolsCellText(x)}" }
                        .ifBlank { L.t("执行完成（宿主没有回返回值）", "Done (the host returned no value)") }
                if (tab == DevTab.Console) tick++
            } catch (e: Exception) {
                evalResult = null
                evalError = if (DevtoolsApi.isNotInstalled(e))
                    L.t("宿主未装 devtools 扩展，JS 执行用不了：装好扩展并重启 DSH 后再试。", "The devtools extension isn't installed on the host, so JS eval is unavailable: install it and restart DSH, then retry.")
                else e.userText()
            }
            evalBusy = false
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.BugReport, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(L.t("浏览器增强", "Browser tools"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { tick++ }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
            if (onClose != null) IconButton(onClick = onClose) { Icon(Icons.Default.Close, L.t("关闭", "Close")) }
        }
        // JS 执行（作用于服务器浏览器当前页）
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = expression, onValueChange = { expression = it },
                label = { Text(L.t("在当前页执行 JS", "Run JS in the current page")) },
                placeholder = { Text("document.title", fontFamily = FontFamily.Monospace) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { runEval() }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { runEval() }, enabled = !evalBusy) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                Text(if (evalBusy) L.t("执行中…", "Running…") else L.t("执行", "Run"))
            }
        }
        evalError?.let { InfoBanner(it, "error") }
        evalResult?.let { r ->
            Surface(color = DshColors.semantic.codeBg, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                SelectionContainer {
                    Text(r, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 6,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        TabRow(tab.ordinal) {
            Tab(tab == DevTab.Console, { tab = DevTab.Console }, text = { Text(L.t("控制台", "Console")) })
            Tab(tab == DevTab.Network, { tab = DevTab.Network }, text = { Text(L.t("网络", "Network")) })
            Tab(tab == DevTab.Cookies, { tab = DevTab.Cookies }, text = { Text("Cookie") })
        }
        if (loader.state.loading && loader.state.data != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            dev == null -> Text(
                L.t("还没有连上宿主，先配对一台 DSH 再用浏览器增强。", "Not connected to a host yet — pair a DSH first, then use the browser tools."),
                Modifier.padding(horizontal = 16.dp, vertical = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            notInstalled -> Column(Modifier.padding(vertical = 8.dp)) {
                InfoBanner(
                    L.t("宿主未装 devtools 扩展：这台 DSH 还没装 dsh-mobile-devtools（或装了还没重启 DSH），控制台 / 网络 / Cookie 暂时看不了。在电脑上把扩展装进 DSH 实际运行的 profile 并重启 DSH 后，再点刷新。",
                        "The devtools extension isn't installed on the host: this DSH doesn't have dsh-mobile-devtools yet (or DSH hasn't restarted since installing it), so Console / Network / Cookies are unavailable for now. Install the extension into the profile DSH actually runs, restart DSH on the computer, then tap Refresh."),
                    "warn",
                )
            }
            loader.state.data == null && loader.state.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            loader.state.data == null -> Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(loader.state.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { tick++ }) { Text(L.t("重试", "Retry")) }
            }
            entries.isEmpty() -> Text(
                when (tab) {
                    DevTab.Console -> L.t("控制台还没有日志：在服务器浏览器里打开/刷新一个页面，或在上面执行一句 JS（如 console.log(1)）再刷新。", "No console logs yet: open or reload a page in the server browser, or run a line of JS above (e.g. console.log(1)), then refresh.")
                    DevTab.Network -> L.t("还没有网络请求记录：在服务器浏览器里打开/刷新一个页面再刷新这里。", "No network requests recorded yet: open or reload a page in the server browser, then refresh here.")
                    DevTab.Cookies -> L.t("当前页没有 Cookie（或宿主没有回 Cookie 清单）。", "No cookies for the current page (or the host returned none).")
                },
                Modifier.padding(horizontal = 16.dp, vertical = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(entries, key = { index, _ -> index }) { _, e ->
                    when (tab) {
                        DevTab.Console -> ConsoleRow(e)
                        DevTab.Network -> NetworkRow(e)
                        DevTab.Cookies -> CookieRow(e, enabled = !busy) { deleteCookie = e }
                    }
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
    }

    deleteCookie?.let { c ->
        ConfirmDialog(
            L.t("删除这个 Cookie？", "Delete this cookie?"),
            L.t("删除「${c.str("name")}」（${c.str("domain")}${c.str("path")}）后，服务器浏览器里这个站可能需要重新登录。",
                "After deleting \"${c.str("name")}\" (${c.str("domain")}${c.str("path")}), this site in the server browser may need signing in again."),
            L.t("删除", "Delete"), danger = true, onDismiss = { deleteCookie = null },
        ) {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        (dev ?: throw IllegalStateException(L.t("还没有连上宿主", "Not connected to a host yet"))).browserCookieDelete(c.str("name"), c.str("domain"), c.str("path"))
                        toast(ctx, L.t("Cookie 已删除", "Cookie deleted")); tick++
                    } catch (e: Exception) { toast(ctx, e.userText()) }
                    busy = false
                }
            }
        }
    }
}

@Composable
private fun ConsoleRow(e: JsonObject) {
    val level = e.str("level").ifBlank { e.str("type") }.ifBlank { "log" }
    val text = e.str("text").ifBlank { e.str("message") }.ifBlank { devtoolsCellText(e["args"]) }
    val time = listOf(e.long("ts"), e.long("time"), e.long("timestamp")).firstOrNull { it > 0 }
    ListItem(
        leadingContent = {
            Tag(level, when (level.lowercase()) {
                "error" -> MaterialTheme.colorScheme.errorContainer
                "warn", "warning" -> DshColors.warnBg
                else -> MaterialTheme.colorScheme.secondaryContainer
            })
        },
        headlineContent = {
            SelectionContainer {
                Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        },
        supportingContent = if (time != null) ({ Text(formatTime(time), style = MaterialTheme.typography.labelSmall) }) else null,
    )
}

@Composable
private fun NetworkRow(e: JsonObject) {
    val method = e.str("method").ifBlank { "GET" }
    val status = e.int("status").takeIf { it > 0 } ?: e.str("status").toIntOrNull() ?: 0
    val detail = listOfNotNull(
        e.str("type").ifBlank { e.str("resourceType") }.ifBlank { null },
        e.longOrNull("durationMs")?.let { "${it}ms" } ?: e.longOrNull("duration")?.let { "${it}ms" },
        e.longOrNull("size")?.takeIf { it >= 0 }?.let { formatBytes(it) },
        e.str("error").ifBlank { null },
    ).joinToString(" · ")
    ListItem(
        leadingContent = {
            Tag(if (status > 0) "$method $status" else method, when {
                status >= 400 -> MaterialTheme.colorScheme.errorContainer
                status >= 300 -> DshColors.warnBg
                status > 0 -> DshColors.addBg
                else -> MaterialTheme.colorScheme.secondaryContainer
            })
        },
        headlineContent = {
            Text(e.str("url"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = if (detail.isNotBlank()) ({ Text(detail, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
    )
}

@Composable
private fun CookieRow(e: JsonObject, enabled: Boolean, onDelete: () -> Unit) {
    ListItem(
        leadingContent = { Icon(Icons.Default.Cookie, null) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.str("name"), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (e.bool("httpOnly")) { Spacer(Modifier.width(6.dp)); Tag("HttpOnly") }
                if (e.bool("secure")) { Spacer(Modifier.width(6.dp)); Tag("Secure") }
            }
        },
        supportingContent = {
            Column {
                Text(listOf(e.str("domain"), e.str("path")).filter { it.isNotEmpty() }.joinToString(""),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.str("value").isNotEmpty()) Text(e.str("value"), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        trailingContent = {
            IconButton(onClick = onDelete, enabled = enabled) { Icon(Icons.Default.Delete, L.t("删除 Cookie", "Delete cookie")) }
        },
    )
}
