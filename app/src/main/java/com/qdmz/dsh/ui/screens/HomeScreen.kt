package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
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
internal class HomeData(val status: JsonObject?, val statusErr: Throwable?, val missing: List<String>, val headless: Boolean,
                       val today: JsonObject?, val running: Int, val pending: Int, val sessions: Int)

private val KEY get() = mapOf("@deepseek-ai/dsh-settings" to L.t("设置服务", "Settings service"), "@deepseek-ai/dsh-config-editor" to L.t("配置写入", "Config writer"), "@deepseek-ai/dsh-plugin-manager" to L.t("插件管理器", "Plugin manager"))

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
        HomeContent(Modifier.padding(pad), loader.state.data, loader.state.loading, host?.hostName?.ifBlank { null }, update, wide) { loader.reload() }
    }
}

/** 概览正文（无状态，便于截图测试）。 */
@Composable
internal fun HomeContent(modifier: Modifier, d: HomeData?, loading: Boolean, hostName: String?, update: com.qdmz.dsh.update.AppUpdater.Release?, wide: Boolean, onRetry: () -> Unit) {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            update?.let { r ->
                InfoBanner(L.t("App 有新版本 ${r.tag}", "New app version ${r.tag}"), "ok") { TextButton(onClick = { UpdateState.showDialog.value = true }) { Text(L.t("查看", "View")) } }
            }
            // 宿主卡
            val heroBrush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)))
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)) {
                Row(Modifier.fillMaxWidth().background(heroBrush).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.small, modifier = Modifier.size(52.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Computer, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp)) }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d?.status?.strOrNull("name") ?: hostName ?: L.t("电脑", "Computer"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = d?.status?.let { s -> listOfNotNull(s.strOrNull("os")?.let { osLabel(it) }, s.strOrNull("arch"), s.strOrNull("appVersion")?.let { L.t("插件 v$it", "Plugin v$it") }).joinToString(" · ") }
                        Text(sub ?: (if (loading) L.t("连接中…", "Connecting…") else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        d?.status != null -> StatusChip(L.t("在线", "Online"), ok = true)
                        loading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else -> StatusChip(L.t("离线", "Offline"), ok = false)
                    }
                }
            }
            d?.statusErr?.let { ErrorCard(it.userText(), it) { onRetry() } }
            if (d != null && d.missing.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = MaterialTheme.shapes.medium, colors = CardDefaults.cardColors(containerColor = DshColors.warnBg)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, null, tint = DshColors.warn); Spacer(Modifier.width(8.dp))
                            Text(L.t("宿主缺少：", "Host is missing: ") + d.missing.joinToString(L.t("、", ", ")), style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        FixStepsView(HostHint("", (if (d.headless) L.t("检测到这台 DSH 是以无头方式（host.js）启动的，", "This DSH appears to have been started headless (host.js), ") else "") +
                            L.t("宿主设置、渠道管理、MCP 服务器和插件管理会不可用。", "so host settings, channel management, MCP servers and plugin management won't be available."), PROFILE_FIX_STEPS))
                    }
                }
            }
            // 统计
            val kpi = d?.today?.o("kpi")
            val tokens = kpi?.let { it.long("uncachedInputTokens") + it.long("cacheReadTokens") + it.long("cacheWriteTokens") + it.long("outputTokens") }
            val cols = if (wide) 4 else 2
            val cards = listOf(
                Triple(L.t("运行中", "Running"), d?.running?.toString() ?: "—", Icons.Default.PlayCircle),
                Triple(L.t("等你处理", "Needs you"), d?.pending?.toString() ?: "—", Icons.Default.NotificationImportant),
                Triple(L.t("今日 Token", "Tokens today"), tokens?.let { formatCompact(it) } ?: "—", Icons.Default.DataUsage),
                Triple(L.t("今日对话", "Chats today"), kpi?.long("turns")?.toString() ?: "—", Icons.Default.Forum),
            )
            SectionHeader(L.t("今天", "Today"))
            val accents = listOf(MaterialTheme.colorScheme.primary, DshColors.warn, MaterialTheme.colorScheme.tertiary, DshColors.info)
            cards.chunked(cols).forEachIndexed { ri, row ->
                Row(Modifier.padding(horizontal = 12.dp)) { row.forEachIndexed { ci, (t, v, ic) -> StatCard(t, v, Modifier.weight(1f).padding(4.dp), icon = ic, accent = accents[(ri * cols + ci) % accents.size]) } }
            }
            SectionHeader(L.t("快捷入口", "Shortcuts"))
            val links: List<Triple<String, ImageVector, Route>> = listOf(
                Triple(L.t("会话", "Sessions"), Icons.Default.Forum, Route.Sessions), Triple(L.t("工作区", "Workspaces"), Icons.Default.Folder, Route.Workspaces),
                Triple(L.t("浏览器", "Browser"), Icons.Default.Language, Route.Browser), Triple(L.t("服务器浏览器", "Srv browser"), Icons.Default.Computer, Route.ServerBrowser),
                Triple(L.t("终端", "Terminal"), Icons.Default.Terminal, Route.Terminal), Triple(L.t("凭据", "Credentials"), Icons.Default.Key, Route.Credentials),
                Triple(L.t("连接器", "Connectors"), Icons.Default.Link, Route.Connectors),
                Triple(L.t("插件", "Plugins"), Icons.Default.Extension, Route.Plugins),
                Triple(L.t("模型渠道", "Models"), Icons.Default.Hub, Route.Channels), Triple(L.t("消息通道", "IM channels"), Icons.Default.Sms, Route.MsgChannels),
                Triple("MCP", Icons.Default.Cable, Route.Mcp),
                Triple(L.t("技能", "Skills"), Icons.Default.AutoStories, Route.Skills), Triple(L.t("定时任务", "Schedules"), Icons.Default.Schedule, Route.Schedules),
                Triple(L.t("宿主设置", "Host settings"), Icons.Default.Tune, Route.HostSettings), Triple(L.t("用量", "Usage"), Icons.Default.BarChart, Route.Stats),
                Triple(L.t("扩展页", "Extensions"), Icons.Default.Widgets, Route.Extensions), Triple(L.t("收藏", "Favorites"), Icons.Default.Star, Route.Favorites),
                Triple(L.t("产物文件", "Artifacts"), Icons.Default.FolderOpen, Route.Artifacts), Triple(L.t("协作群", "Groups"), Icons.Default.Groups, Route.Groups),
                Triple(L.t("Agent 管理", "Agents"), Icons.Default.SmartToy, Route.Agents), Triple(L.t("换机同步", "Device sync"), Icons.Default.QrCode2, Route.DeviceSync),
                Triple(L.t("划词入口", "Clip"), Icons.Default.ContentCut, Route.ClipHelp), Triple(L.t("接口控制台", "API console"), Icons.Default.DataObject, Route.Console),
                Triple(L.t("设备", "Devices"), Icons.Default.Devices, Route.Devices), Triple(L.t("Agent 预设", "Presets"), Icons.Default.Psychology, Route.PresetsSkills),
                Triple(L.t("设置", "Settings"), Icons.Default.Settings, Route.Settings),
            )
            val per = if (wide) 6 else 4
            DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 6.dp)) {
                links.chunked(per).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        row.forEach { (t, ic, r) ->
                            Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { Nav.root(r) }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                IconBadge(ic, MaterialTheme.colorScheme.primary, 44)
                                Spacer(Modifier.height(6.dp))
                                Text(t, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Text(L.t("AI 生成的内容都会标注「AI 生成」，请自行甄别。", "AI-generated content is labeled \"AI generated\"; please judge it yourself."), Modifier.padding(horizontal = 20.dp, vertical = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
}

private fun osLabel(os: String) = when (os) { "darwin" -> "macOS"; "win32" -> "Windows"; "linux" -> "Linux"; else -> os }
