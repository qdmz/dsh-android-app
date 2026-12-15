package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.theme.DshColors
import com.qdmz.dsh.update.UpdateState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** 首页数据：状态 + 运行模块（判断宿主组合是否缺设置服务 / 插件管理器）+ 今日用量 + 会话。 */
private class HomeData(val status: JsonObject?, val statusErr: Throwable?, val missing: List<String>, val headless: Boolean,
                       val today: JsonObject?, val running: Int, val pending: Int, val sessions: Int)

private val KEY = mapOf("@deepseek-ai/dsh-settings" to "设置服务", "@deepseek-ai/dsh-config-editor" to "配置写入", "@deepseek-ai/dsh-plugin-manager" to "插件管理器")

@Composable
fun HomeScreen() {
    val api = AppState.api ?: return
    val host by AppState.host.collectAsState()
    val hosts by AppState.hosts.collectAsState()
    val update by UpdateState.available.collectAsState()
    val loader = rememberLoader(host?.instanceId) {
        coroutineScope {
            val st = async { try { api.status() to null } catch (e: Exception) { null to e } }
            val pl = async { try { api.plugins().objs("items") } catch (_: Exception) { emptyList() } }
            val ov = async { try { api.statsOverview("today") } catch (_: Exception) { try { api.statsOverview("1d") } catch (_: Exception) { null } } }
            val mo = async { try { api.monitor() } catch (_: Exception) { null } }
            val (s, se) = st.await()
            val missing = pl.await().filter { !it.bool("enabled") && it.str("moduleName") in KEY }.map { KEY[it.str("moduleName")]!! }.distinct()
            val items = mo.await()?.objs("items") ?: emptyList()
            HomeData(s, se, missing, s?.get("capabilities").let { it != null && it !is kotlinx.serialization.json.JsonNull },
                ov.await()?.let { it.o("overview") ?: it }, items.count { it.bool("running") }, items.count { it["pendingInteraction"] != null && it["pendingInteraction"] !is kotlinx.serialization.json.JsonNull }, items.size)
        }
    }
    var hostMenu by remember { mutableStateOf(false) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    ScreenScaffold(L.t("概览", "Overview"), navigationIcon = { DrawerButton() },
        actions = {
            Box {
                TextButton(onClick = { hostMenu = true }) {
                    Icon(Icons.Default.Computer, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(host?.hostName?.ifBlank { null } ?: host?.instanceId?.take(8) ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(hostMenu, { hostMenu = false }) {
                    hosts.forEach { h ->
                        DropdownMenuItem(text = { Text(h.hostName.ifBlank { h.instanceId.take(12) }) },
                            leadingIcon = { Icon(if (h.instanceId == host?.instanceId) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked, null) },
                            onClick = { hostMenu = false; AppState.switchTo(h.instanceId); com.qdmz.dsh.notify.HostWatcher.resetForHost() })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(L.t("配对新电脑", "Pair a new computer")) }, leadingIcon = { Icon(Icons.Default.QrCodeScanner, null) }, onClick = { hostMenu = false; Nav.push(Route.Pair) })
                }
            }
            IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) }
        }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            update?.let { r ->
                InfoBanner("App 有新版本 ${r.tag}", "ok") { TextButton(onClick = { UpdateState.showDialog.value = true }) { Text(L.t("查看", "View")) } }
            }
            val d = loader.state.data
            // 宿主卡
            Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Default.Computer, MaterialTheme.colorScheme.primary, 52)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d?.status?.strOrNull("name") ?: host?.hostName?.ifBlank { null } ?: "电脑", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = d?.status?.let { s -> listOfNotNull(s.strOrNull("os")?.let { osLabel(it) }, s.strOrNull("arch"), s.strOrNull("appVersion")?.let { "插件 v$it" }).joinToString(" · ") }
                        Text(sub ?: (if (loader.state.loading) "连接中…" else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    when {
                        d?.status != null -> StatusChip("在线", ok = true)
                        loader.state.loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else -> StatusChip("离线", ok = false)
                    }
                }
            }
            d?.statusErr?.let { ErrorCard(it.userText(), it) { loader.reload() } }
            if (d != null && d.missing.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = DshColors.warnBg)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, null, tint = DshColors.warn); Spacer(Modifier.width(8.dp))
                            Text("宿主缺少：" + d.missing.joinToString("、"), style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        FixStepsView(HostHint("", (if (d.headless) "检测到这台 DSH 是以无头方式（host.js）启动的，" else "") +
                            "宿主设置、渠道管理、MCP 服务器和插件管理会不可用。", PROFILE_FIX_STEPS))
                    }
                }
            }
            // 统计
            val kpi = d?.today?.o("kpi")
            val tokens = kpi?.let { it.long("uncachedInputTokens") + it.long("cacheReadTokens") + it.long("cacheWriteTokens") + it.long("outputTokens") }
            val cols = if (wide) 4 else 2
            val cards = listOf(
                Triple("运行中", d?.running?.toString() ?: "—", Icons.Default.PlayCircle),
                Triple("等你处理", d?.pending?.toString() ?: "—", Icons.Default.NotificationImportant),
                Triple("今日 Token", tokens?.let { formatCompact(it) } ?: "—", Icons.Default.DataUsage),
                Triple("今日对话", kpi?.long("turns")?.toString() ?: "—", Icons.Default.Forum),
            )
            cards.chunked(cols).forEach { row ->
                Row(Modifier.padding(horizontal = 8.dp)) { row.forEach { (t, v, ic) -> StatCard(t, v, Modifier.weight(1f).padding(4.dp), icon = ic) } }
            }
            SectionHeader("快捷入口")
            val links: List<Triple<String, ImageVector, Route>> = listOf(
                Triple("会话", Icons.Default.Forum, Route.Sessions), Triple("工作区", Icons.Default.Folder, Route.Workspaces),
                Triple("浏览器", Icons.Default.Language, Route.Browser), Triple("插件", Icons.Default.Extension, Route.Plugins),
                Triple("模型渠道", Icons.Default.Hub, Route.Channels), Triple("MCP", Icons.Default.Cable, Route.Mcp),
                Triple("技能", Icons.Default.AutoStories, Route.Skills), Triple("定时任务", Icons.Default.Schedule, Route.Schedules),
                Triple("宿主设置", Icons.Default.Tune, Route.HostSettings), Triple("用量", Icons.Default.BarChart, Route.Stats),
                Triple("设备", Icons.Default.Devices, Route.Devices), Triple("设置", Icons.Default.Settings, Route.Settings),
            )
            val per = if (wide) 6 else 4
            links.chunked(per).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    row.forEach { (t, ic, r) ->
                        Column(Modifier.weight(1f).clickable { Nav.root(r) }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            IconBadge(ic, MaterialTheme.colorScheme.primary, 46)
                            Spacer(Modifier.height(6.dp))
                            Text(t, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text("AI 生成的内容都会标注「AI 生成」，请自行甄别。", Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun osLabel(os: String) = when (os) { "darwin" -> "macOS"; "win32" -> "Windows"; "linux" -> "Linux"; else -> os }
