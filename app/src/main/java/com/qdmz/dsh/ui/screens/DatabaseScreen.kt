package com.qdmz.dsh.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.DevtoolsApi
import com.qdmz.dsh.data.devtoolsCellText
import com.qdmz.dsh.data.devtoolsList
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * 数据库页（一期第二版）：连接列表 / 新增 / 表列表 / 表结构 / SQL 查询 / CSV 导出。
 * 数据走宿主独立扩展 dsh-mobile-devtools（经 extension/data 转发，见 data/DevtoolsApi.kt）；
 * 宿主没装扩展时 service-unknown 降级提示，不崩。密码不经手机：新增连接只填
 * credentialRef（宿主 Companion 凭据库里的引用名），宿主连接时自己取密码。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatabaseScreen() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dev = remember(api) { DevtoolsApi(api) }

    val connsLoader = rememberLoader { dev.dbConnections() }
    val notInstalled = DevtoolsApi.isNotInstalled(connsLoader.state.cause)
    val connections = remember(connsLoader.state.data) { connsLoader.state.data.devtoolsList("connections", "items") }

    var connId by remember { mutableStateOf<String?>(null) }
    var table by remember { mutableStateOf<String?>(null) }
    var sql by remember { mutableStateOf("") }
    var limitText by remember { mutableStateOf("200") }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<JsonObject?>(null) }
    var queryResult by remember { mutableStateOf<JsonObject?>(null) }
    var queryError by remember { mutableStateOf<String?>(null) }
    var exportCsv by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(connections) {
        if (connId == null && connections.isNotEmpty()) connId = connections.first().str("id")
        if (connId != null && connections.none { it.str("id") == connId }) connId = connections.firstOrNull()?.str("id")
    }
    val conn = connections.firstOrNull { it.str("id") == connId }

    val tablesLoader = rememberLoader(connId) {
        val id = connId
        if (id.isNullOrBlank()) jsonOf() else dev.dbTables(id)
    }
    val tablesData = tablesLoader.state.data
    val tables = remember(tablesData) {
        val objs = tablesData.devtoolsList("tables", "items")
        if (objs.isNotEmpty()) objs else tablesData.strs("tables").map { jsonOf("name" to it) }
    }
    val schemaLoader = rememberLoader(connId, table) {
        val id = connId; val t = table
        if (id.isNullOrBlank() || t.isNullOrBlank()) jsonOf() else dev.dbSchema(id, t)
    }
    val schemaCols = schemaLoader.state.data.devtoolsList("columns", "items")

    fun act(okText: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block(); okText?.let { toast(ctx, it) } }
            catch (e: Exception) { toast(ctx, e.userText()) }
            busy = false
        }
    }

    fun runQuery() {
        val id = connId ?: return
        if (sql.isBlank()) { toast(ctx, L.t("先输入 SQL", "Enter some SQL first")); return }
        if (busy) return
        busy = true; queryError = null
        scope.launch {
            try { queryResult = dev.dbQuery(id, sql.trim(), limitText.trim().toIntOrNull()?.coerceIn(1, 10000) ?: 200) }
            catch (e: Exception) { queryResult = null; queryError = e.userText() }
            busy = false
        }
    }

    fun runExport() {
        val id = connId ?: return
        if (sql.isBlank()) { toast(ctx, L.t("先输入 SQL", "Enter some SQL first")); return }
        act {
            val r = dev.dbExport(id, sql.trim(), limitText.trim().toIntOrNull()?.coerceIn(1, 10000))
            val csv = r.str("csv")
            if (csv.isEmpty()) toast(ctx, L.t("宿主没有回 CSV 内容", "The host returned no CSV content")) else exportCsv = csv
        }
    }

    ScreenScaffold(
        title = L.t("数据库", "Database"),
        subtitle = conn?.str("name")?.ifBlank { null },
        navigationIcon = { DrawerButton() },
        actions = {
            IconButton(onClick = { connsLoader.reload(); tablesLoader.reload(); schemaLoader.reload() }) {
                Icon(Icons.Default.Refresh, L.t("刷新", "Refresh"))
            }
        },
        fab = {
            if (!notInstalled) ExtendedFloatingActionButton(
                onClick = { if (!busy) adding = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(L.t("新增连接", "New connection")) },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (busy || connsLoader.state.loading && connsLoader.state.data != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                notInstalled -> DevtoolsMissingBox { connsLoader.reload() }
                connsLoader.state.data == null && connsLoader.state.loading -> SkeletonList()
                connsLoader.state.data == null -> ErrorBox(connsLoader.state.error ?: "", connsLoader.state.cause) { connsLoader.reload() }
                connections.isEmpty() -> EmptyBox(
                    L.t("还没有数据库连接：点右下角「新增连接」，填宿主上能连到的 SQLite 文件，或 MySQL / PostgreSQL 的地址。密码不用填在手机上，只填凭据引用名。", "No database connections yet: tap New connection and point it at a SQLite file on the host, or a MySQL / PostgreSQL server. No password goes on the phone — only a credential reference name."),
                    Icons.Default.Storage, L.t("还没有连接", "No connections yet"),
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item { SectionHeader(L.t("连接（${connections.size}）", "Connections (${connections.size})")) }
                    itemsIndexed(connections, key = { index, _ -> index }) { _, c ->
                        val selected = c.str("id") == connId
                        ListItem(
                            modifier = Modifier.clickable {
                                if (!selected) { connId = c.str("id"); table = null; queryResult = null; queryError = null }
                            },
                            colors = if (selected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)) else ListItemDefaults.colors(),
                            leadingContent = { Icon(Icons.Default.Storage, null) },
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.str("name").ifBlank { c.str("id") }, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(6.dp))
                                    Tag(c.str("type").ifBlank { "?" })
                                    if (selected) { Spacer(Modifier.width(4.dp)); Icon(Icons.Default.Check, L.t("当前连接", "Current connection"), Modifier.size(16.dp)) }
                                }
                            },
                            supportingContent = {
                                Text(connectionDetail(c), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            trailingContent = {
                                IconButton(onClick = { deleteFor = c }, enabled = !busy) {
                                    Icon(Icons.Default.Delete, L.t("删除连接", "Delete connection"))
                                }
                            },
                        )
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }

                    if (conn != null) {
                        item { SectionHeader(L.t("表", "Tables")) }
                        when {
                            tablesLoader.state.data == null && tablesLoader.state.loading -> item {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                                    Text(L.t("正在读取表清单…", "Loading tables…"), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            tablesLoader.state.data == null -> item {
                                Column(Modifier.padding(horizontal = 16.dp)) {
                                    Text(tablesLoader.state.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = { tablesLoader.reload() }) { Text(L.t("重试", "Retry")) }
                                }
                            }
                            tables.isEmpty() -> item {
                                Text(L.t("这个连接里没有表（或宿主没有回表清单）", "No tables in this connection (or the host returned none)"),
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            else -> itemsIndexed(tables, key = { index, _ -> index }) { _, t ->
                                val name = t.str("name")
                                val detail = tableDetail(t)
                                ListItem(
                                    modifier = Modifier.clickable {
                                        table = name
                                        sql = "SELECT * FROM $name LIMIT 100"
                                        queryResult = null; queryError = null
                                    },
                                    colors = if (name == table) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)) else ListItemDefaults.colors(),
                                    leadingContent = { Icon(Icons.Default.TableChart, null) },
                                    headlineContent = { Text(name, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = if (detail != null) ({ Text(detail, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
                                )
                                HorizontalDivider(Modifier.padding(start = 56.dp))
                            }
                        }

                        if (!table.isNullOrBlank()) {
                            item { SectionHeader(L.t("表结构 · $table", "Schema · $table")) }
                            when {
                                schemaLoader.state.data == null && schemaLoader.state.loading -> item {
                                    Text(L.t("正在读取表结构…", "Loading schema…"), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                                }
                                schemaLoader.state.data == null -> item {
                                    Text(schemaLoader.state.error ?: "", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                schemaCols.isEmpty() -> item {
                                    Text(L.t("宿主没有回列信息", "The host returned no column info"), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                else -> itemsIndexed(schemaCols, key = { index, _ -> index }) { _, col ->
                                    ListItem(
                                        headlineContent = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(col.str("name"), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (col.bool("primaryKey") || col.bool("pk")) { Spacer(Modifier.width(6.dp)); Tag(L.t("主键", "PK")) }
                                                val nullable = col.boolOrNull("nullable")
                                                if (nullable == false || col.bool("notNull")) { Spacer(Modifier.width(6.dp)); Tag(L.t("非空", "NOT NULL")) }
                                            }
                                        },
                                        supportingContent = {
                                            val type = col.str("type").ifBlank { col.str("dataType") }
                                            val def = col.str("default").ifBlank { col.str("defaultValue") }
                                            Text(listOf(type, def.takeIf { it.isNotEmpty() }?.let { L.t("默认 $it", "default $it") })
                                                .filterNotNull().filter { it.isNotEmpty() }.joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                        },
                                    )
                                    HorizontalDivider(Modifier.padding(start = 16.dp))
                                }
                            }
                        }

                        item { SectionHeader(L.t("SQL 查询", "SQL query")) }
                        item {
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                OutlinedTextField(
                                    value = sql, onValueChange = { sql = it },
                                    label = { Text("SQL") },
                                    placeholder = { Text("SELECT * FROM … LIMIT 100", fontFamily = FontFamily.Monospace) },
                                    minLines = 3, maxLines = 8,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = limitText, onValueChange = { limitText = it.filter { ch -> ch.isDigit() } },
                                        label = { Text(L.t("行数上限", "Row limit")) }, singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.width(118.dp),
                                    )
                                    Button(onClick = { runQuery() }, enabled = !busy) {
                                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                                        Text(L.t("执行", "Run"))
                                    }
                                    OutlinedButton(onClick = { runExport() }, enabled = !busy) {
                                        Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                                        Text(L.t("导出 CSV", "Export CSV"))
                                    }
                                }
                                Text(
                                    L.t("查询在宿主上执行；写操作（INSERT / UPDATE / DELETE 等）会真的改数据，执行前请确认。", "Queries run on the host; writes (INSERT / UPDATE / DELETE …) really change data — double-check before running."),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                        queryError?.let { err -> item { InfoBanner(err, "error") } }
                        queryResult?.let { r ->
                            item { QueryResultTable(r) }
                        }
                    }
                }
            }
        }
    }

    if (adding) AddConnectionDialog(onDismiss = { adding = false }) { name, type, path, host, port, database, user, credentialRef ->
        act(L.t("连接已添加", "Connection added")) {
            val r = dev.dbConnectionCreate(name, type, path, host, port, database, user, credentialRef)
            val newId = r.str("id").ifBlank { r.o("connection").str("id") }
            if (newId.isNotBlank()) { connId = newId; table = null; queryResult = null }
            connsLoader.reload(true)
        }
    }
    deleteFor?.let { c ->
        ConfirmDialog(
            L.t("删除这个连接？", "Delete this connection?"),
            L.t("只删手机/宿主上保存的连接配置，不删数据库本身和里面的数据。", "Only the saved connection config is removed; the database and its data stay untouched."),
            L.t("删除", "Delete"), danger = true, onDismiss = { deleteFor = null },
        ) {
            act(L.t("连接已删除", "Connection deleted")) {
                dev.dbConnectionDelete(c.str("id"))
                if (connId == c.str("id")) { connId = null; table = null; queryResult = null }
                connsLoader.reload(true)
            }
        }
    }
    exportCsv?.let { csv ->
        val fileName = csvFileName(conn?.str("name").orEmpty())
        AlertDialog(
            onDismissRequest = { exportCsv = null },
            title = { Text(L.t("导出 CSV", "Export CSV")) },
            text = {
                Text(L.t(
                    "已从宿主拿到 CSV（${formatBytes(csv.toByteArray().size.toLong())}，约 ${csv.count { it == '\n' }} 行）。保存到手机「下载/DSH」，或分享给其它应用。",
                    "Got the CSV from the host (${formatBytes(csv.toByteArray().size.toLong())}, about ${csv.count { it == '\n' }} lines). Save it to Download/DSH on the phone, or share it to another app.",
                ))
            },
            confirmButton = {
                TextButton(onClick = {
                    exportCsv = null
                    act(L.t("已保存到 下载/DSH/$fileName", "Saved to Download/DSH/$fileName")) {
                        withContext(Dispatchers.IO) { saveToDownloads(ctx, fileName, csv.toByteArray(Charsets.UTF_8), "text/csv") }
                    }
                }) { Text(L.t("保存到下载", "Save to Downloads")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        exportCsv = null
                        try {
                            val send = Intent(Intent.ACTION_SEND).setType("text/csv")
                                .putExtra(Intent.EXTRA_SUBJECT, fileName).putExtra(Intent.EXTRA_TEXT, csv)
                            ctx.startActivity(Intent.createChooser(send, L.t("分享 CSV", "Share CSV")))
                        } catch (e: Exception) { toast(ctx, e.userText()) }
                    }) { Text(L.t("分享", "Share")) }
                    TextButton(onClick = { exportCsv = null }) { Text(L.t("取消", "Cancel")) }
                }
            },
        )
    }
}

/** 宿主未装 devtools 扩展的统一降级框（数据库 / 代码搜索 / 浏览器增强三处共用）。 */
@Composable
fun DevtoolsMissingBox(onRetry: (() -> Unit)? = null) {
    EmptyBox(
        L.t("宿主未装 devtools 扩展：这台 DSH 还没装 dsh-mobile-devtools（或装了还没重启 DSH），数据库 / 代码搜索 / 浏览器增强暂时用不了，其它功能不受影响。在电脑上把扩展装进 DSH 实际运行的 profile 并重启 DSH 后，再回来重试。",
            "The devtools extension isn't installed on the host: this DSH doesn't have dsh-mobile-devtools yet (or DSH hasn't restarted since installing it), so Database / Code search / Browser tools are unavailable for now; everything else still works. Install the extension into the profile DSH actually runs, restart DSH on the computer, then come back and retry."),
        Icons.Default.Extension,
        L.t("宿主未装 devtools 扩展", "Devtools extension not installed on host"),
        action = {
            val ctx = LocalContext.current
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (onRetry != null) FilledTonalButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                    Text(L.t("装好了，重新检测", "Installed — check again"))
                }
                // v1.1.19：降级卡直接给安装命令（之前只有说明，没写怎么装）
                CollapsibleSection(L.t("安装命令（在电脑上运行）", "Install command (run on the computer)")) {
                    CompanionCmdBox(ctx, Onboarding.devtoolsInstall())
                }
            }
        },
    )
}

private fun connectionDetail(c: JsonObject): String {
    val path = c.str("path")
    if (path.isNotBlank()) return path
    val host = c.str("host"); val port = c.int("port"); val db = c.str("database"); val user = c.str("user")
    val addr = listOf(host, if (port > 0) port.toString() else "").filter { it.isNotEmpty() }.joinToString(":")
    return listOf(addr, db, user.takeIf { it.isNotEmpty() }?.let { "@$it" }).filterNotNull().filter { it.isNotEmpty() }
        .joinToString(" · ").ifBlank { c.str("credentialRef") }
}

private fun tableDetail(t: JsonObject): String? {
    val parts = listOfNotNull(
        t.str("type").ifBlank { null },
        t.longOrNull("rowCount")?.let { L.t("约 $it 行", "~$it rows") } ?: t.longOrNull("rows")?.let { L.t("约 $it 行", "~$it rows") },
    )
    return parts.joinToString(" · ").ifBlank { null }
}

private fun csvFileName(connName: String): String {
    val base = connName.trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.')
    return (if (base.isEmpty()) "query" else base) + "-query.csv"
}

/** 查询结果表格：横向滚动 + 固定列宽，表头与行同宽对齐；NULL 灰字显示。 */
@Composable
private fun QueryResultTable(r: JsonObject) {
    val columns = remember(r) {
        r.a("columns").map { el ->
            el.obj()?.let { it.str("name").ifBlank { it.str("column") } } ?: el.prim()?.content.orEmpty()
        }
    }
    val rows = remember(r) { r.a("rows").toList() }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        SectionHeader(
            L.t("结果（${rows.size} 行${if (r.bool("truncated")) "，已截断" else ""}）",
                "Results (${rows.size} rows${if (r.bool("truncated")) ", truncated" else ""})"),
        )
        if (columns.isEmpty() && rows.isEmpty()) {
            Text(L.t("执行完成，没有返回行（写操作通常这样）。", "Done — no rows returned (typical for writes)."),
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        if (r.bool("truncated")) InfoBanner(
            L.t("结果超过行数上限，只显示了一部分；调大行数上限或在 SQL 里加条件再查。", "The result hit the row limit and is truncated; raise the limit or narrow the SQL."),
            "warn",
        )
        val colWidth = 168.dp
        val tableWidth = colWidth * maxOf(columns.size, 1)
        val tableHeight = minOf(48 + rows.size * 42, 460).dp
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(tableWidth).height(tableHeight)) {
                item {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        columns.forEach { col ->
                            Text(col, Modifier.width(colWidth).padding(horizontal = 8.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                itemsIndexed(rows) { index, row ->
                    Row(
                        Modifier.fillMaxWidth().background(
                            if (index % 2 == 0) MaterialTheme.colorScheme.surfaceContainerLowest
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        columns.indices.forEach { i ->
                            val cell = when (row) {
                                is JsonArray -> row.getOrNull(i)
                                is JsonObject -> row[columns[i]]
                                else -> if (i == 0) row else null
                            }
                            val isNull = cell == null || cell is JsonNull
                            Text(
                                if (isNull) "NULL" else devtoolsCellText(cell),
                                Modifier.width(colWidth).padding(horizontal = 8.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                                color = if (isNull) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 新增连接：类型选择 + 按类型显字段。密码不填，只填 credentialRef 并说明去 Companion 配。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddConnectionDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, type: String, path: String?, host: String?, port: Int?, database: String?, user: String?, credentialRef: String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("sqlite") }
    var path by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var database by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var credentialRef by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.t("新增数据库连接", "New database connection")) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(L.t("连接名", "Connection name")) },
                    placeholder = { Text(L.t("如：本地账本 / 生产库（只读）", "e.g. local ledger / prod (read-only)")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text(L.t("类型", "Type"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("sqlite" to "SQLite", "mysql" to "MySQL", "postgres" to "PostgreSQL").forEach { (v, label) ->
                        FilterChip(type == v, {
                            type = v
                            if (port.isBlank() || port in listOf("3306", "5432")) port = when (v) { "mysql" -> "3306"; "postgres" -> "5432"; else -> "" }
                        }, label = { Text(label) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (type == "sqlite") {
                    OutlinedTextField(path, { path = it }, label = { Text(L.t("SQLite 文件路径（宿主上）", "SQLite file path (on the host)")) },
                        placeholder = { Text("/home/you/data/app.db", fontFamily = FontFamily.Monospace) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(L.t("路径是 DSH 所在电脑上的绝对路径，手机不直接读这个文件。", "This is an absolute path on the DSH computer; the phone never reads the file directly."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp))
                } else {
                    OutlinedTextField(host, { host = it }, label = { Text(L.t("主机", "Host")) },
                        placeholder = { Text("127.0.0.1", fontFamily = FontFamily.Monospace) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(port, { port = it.filter { ch -> ch.isDigit() } }, label = { Text(L.t("端口", "Port")) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.4f))
                        OutlinedTextField(database, { database = it }, label = { Text(L.t("数据库名", "Database")) },
                            singleLine = true, modifier = Modifier.weight(0.6f))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(user, { user = it }, label = { Text(L.t("用户名", "User")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(credentialRef, { credentialRef = it },
                        label = { Text(L.t("凭据引用名（credentialRef）", "Credential reference (credentialRef)")) },
                        placeholder = { Text(L.t("如：db-prod-readonly", "e.g. db-prod-readonly"), fontFamily = FontFamily.Monospace) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    InfoBanner(
                        L.t("密码不要填在手机上，也不要发到聊天里：先在宿主 Companion 的凭据库里把数据库密码存好（起个引用名），这里只填那个引用名，宿主连接时自己去取。还没配就先去 Companion 配好再回来。",
                            "Don't enter the password on the phone or paste it in chat: store it in the host Companion credential vault first (under a reference name), then enter only that reference here — the host fetches the password itself when connecting. If it isn't set up yet, do that in Companion first, then come back."),
                        "info",
                    )
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    name.isBlank() -> L.t("先填连接名", "Enter a connection name first")
                    type == "sqlite" && path.isBlank() -> L.t("先填 SQLite 文件路径", "Enter the SQLite file path first")
                    type != "sqlite" && host.isBlank() -> L.t("先填主机地址", "Enter the host first")
                    type != "sqlite" && database.isBlank() -> L.t("先填数据库名", "Enter the database name first")
                    type != "sqlite" && port.isNotBlank() && port.toIntOrNull()?.let { it in 1..65535 } != true ->
                        L.t("端口要是 1 到 65535 的整数", "Port must be an integer from 1 to 65535")
                    else -> null
                }
                if (error == null) {
                    onDismiss()
                    onCreate(
                        name.trim(), type,
                        if (type == "sqlite") path.trim() else null,
                        if (type == "sqlite") null else host.trim(),
                        if (type == "sqlite") null else port.trim().toIntOrNull(),
                        if (type == "sqlite") null else database.trim(),
                        if (type == "sqlite") null else user.trim(),
                        if (type == "sqlite") null else credentialRef.trim(),
                    )
                }
            }) { Text(L.t("添加", "Add")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}
