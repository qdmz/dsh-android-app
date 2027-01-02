// 桌面版根界面：由 app/src/main/java/com/qdmz/dsh/ui/Root.kt 改写（去掉屏幕方向、分享入口改为拖放文件、侧栏隐藏尚未支持的页）。
package com.qdmz.dsh.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.str
import com.qdmz.dsh.core.objs
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.toast
import com.qdmz.dsh.ui.screens.*
import com.qdmz.dsh.ui.theme.DshTheme
import com.qdmz.dsh.update.UpdateDialog
import com.qdmz.dsh.update.UpdateState
import kotlinx.coroutines.launch

val LocalDrawer = staticCompositionLocalOf<() -> Unit> { {} }
/** 宽屏（侧栏常驻）时顶层页不再画菜单按钮。 */
val LocalWide = staticCompositionLocalOf { false }

/** 窗口宽度档位（Material WindowSizeClass 断点：<600 compact，600–840 medium，≥840 expanded）。 */
enum class WidthClass { Compact, Medium, Expanded }

@Composable
fun widthClass(): WidthClass {
    val w = LocalConfiguration.current.screenWidthDp
    return when { w >= 840 -> WidthClass.Expanded; w >= 600 -> WidthClass.Medium; else -> WidthClass.Compact }
}

@Composable
fun DshRoot() {
    val theme by AppState.theme.collectAsState()
    val dynamicColor by AppState.dynamicColor.collectAsState()
    val host by AppState.host.collectAsState()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { UpdateState.silentCheck() }
    DshTheme(theme, dynamicColor) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Box(Modifier.fillMaxSize().background(com.qdmz.dsh.ui.theme.DshBg.brush())) {
            val pendingPair by AppState.pendingPairText.collectAsState()
            val showGuide by AppState.showGuide.collectAsState()
            if (host == null && pendingPair == null && !L.langChosen) {
                // 首次启动语言选择（v1.1.14）：在新手引导之前，页面双语呈现、默认高亮系统语言
                LanguagePickerScreen(onDone = {})
            } else if (Nav.top == Route.Guide || (host == null && showGuide && pendingPair == null)) {
                // 新手引导（v1.1.4）：首次启动未配对时自动显示；已配对时从设置 → 关于重看
                WelcomeGuideScreen(onDone = { startPairing ->
                    AppState.finishGuide()
                    if (Nav.top == Route.Guide) { Nav.pop(); if (startPairing && host != null) Nav.push(Route.Pair) }
                })
                BackHandler { if (Nav.top == Route.Guide) Nav.pop() else AppState.finishGuide() }
            } else if (host == null || pendingPair != null || Nav.top == Route.Pair) {
                // 未配对的新手机也能进换机同步导入偏好（v1.1.6：配对页扫到同步码会转到这里）
                if (Nav.top == Route.SelfTest) SelfTestScreen()
                else if (Nav.top == Route.DeviceSync && pendingPair == null) DeviceSyncScreen()
                else PairScreen(initialText = pendingPair)
                BackHandler(enabled = host != null || Nav.top == Route.DeviceSync || Nav.top == Route.SelfTest) {
                    AppState.pendingPairText.value = null
                    if (Nav.top == Route.Pair || Nav.top == Route.DeviceSync || Nav.top == Route.SelfTest) Nav.pop()
                }
            } else {
                MainWithDrawer()
                ShareTargetDialog()
                DeskVoiceDialog()
                com.qdmz.dsh.ui.screens.GlobalApprovalWatcher()
            }
            val upd by UpdateState.available.collectAsState()
            val show by UpdateState.showDialog.collectAsState()
            if (show) upd?.let { r -> UpdateDialog(r) { UpdateState.showDialog.value = false } }
            com.qdmz.dsh.ui.components.DeskAuthPrompt.Host()
          }
        }
    }
}

private data class DrawerItem(val zh: String, val en: String, val icon: ImageVector, val route: Route, val group: Int)

/** 桌面版当前版本还没做的页面：先不进侧栏（见 desktop/README.md）。 */
private val deskHidden: Set<Route> = emptySet()

private val drawerItemsAll = listOf(
    DrawerItem("概览", "Overview", Icons.Default.Dashboard, Route.Home, 0),
    DrawerItem("会话", "Sessions", Icons.Default.Forum, Route.Sessions, 0),
    DrawerItem("协作群", "Agent groups", Icons.Default.Groups, Route.Groups, 0),
    DrawerItem("工作区与文件", "Workspaces & files", Icons.Default.Folder, Route.Workspaces, 0),
    DrawerItem("快照", "Snapshots", Icons.Default.History, Route.Snapshots(), 0),
    DrawerItem("数据库", "Database", Icons.Default.Storage, Route.Database, 0),
    DrawerItem("代码搜索", "Code search", Icons.Default.Search, Route.CodeSearch(), 0),
    DrawerItem("项目信息", "Project", Icons.Default.Info, Route.Project, 0),
    DrawerItem("依赖", "Dependencies", Icons.Default.AccountTree, Route.Deps, 0),
    DrawerItem("项目记忆", "Project memory", Icons.Default.Psychology, Route.ProjectMemory, 0),
    DrawerItem("子代理任务", "Subagent tasks", Icons.Default.Groups, Route.SubagentTasks, 0),
    DrawerItem("远端构建", "Remote build", Icons.Default.Build, Route.Build, 0),
    DrawerItem("本地文件", "Local files", Icons.Default.Computer, Route.LocalFiles, 0),
    DrawerItem("本地代码", "Local code", Icons.Default.Code, Route.LocalCode, 0),
    DrawerItem("Gitee", "Gitee", Icons.Default.Cloud, Route.Gitee, 0),
    DrawerItem("SSH 密钥", "SSH keys", Icons.Default.Key, Route.SshKeys, 0),
    DrawerItem("扩展页", "Extensions", Icons.Default.Widgets, Route.Extensions, 0),
    DrawerItem("收藏", "Favorites", Icons.Default.Star, Route.Favorites, 0),
    DrawerItem("产物文件", "Artifacts", Icons.Default.FolderOpen, Route.Artifacts, 0),
    DrawerItem("浏览器（端口映射）", "Browser (port mapping)", Icons.Default.Language, Route.Browser, 0),
    DrawerItem("服务器浏览器", "Server browser", Icons.Default.Computer, Route.ServerBrowser, 0),
    DrawerItem("终端", "Terminal", Icons.Default.Terminal, Route.Terminal, 0),
    DrawerItem("凭据", "Credentials", Icons.Default.Key, Route.Credentials, 0),
    DrawerItem("连接器", "Connectors", Icons.Default.Link, Route.Connectors, 0),
    DrawerItem("定时任务", "Schedules", Icons.Default.Schedule, Route.Schedules, 0),
    DrawerItem("Agent 管理", "Agents", Icons.Default.SmartToy, Route.Agents, 1),
    DrawerItem("插件管理", "Plugins", Icons.Default.Extension, Route.Plugins, 1),
    DrawerItem("模型与渠道", "Models & channels", Icons.Default.Hub, Route.Channels, 1),
    DrawerItem("消息通道", "Message channels", Icons.Default.Sms, Route.MsgChannels, 1),
    DrawerItem("MCP 服务器", "MCP servers", Icons.Default.Cable, Route.Mcp, 1),
    DrawerItem("技能", "Skills", Icons.Default.AutoStories, Route.Skills, 1),
    DrawerItem("Agent 预设", "Agent presets", Icons.Default.Psychology, Route.PresetsSkills, 1),
    DrawerItem("宿主设置", "Host settings", Icons.Default.Tune, Route.HostSettings, 1),
    DrawerItem("设备与连接", "Devices & links", Icons.Default.Devices, Route.Devices, 2),
    DrawerItem("用量统计", "Usage", Icons.Default.BarChart, Route.Stats, 2),
    DrawerItem("接口控制台", "API console", Icons.Default.DataObject, Route.Console, 2),
    DrawerItem("换机同步", "Device sync", Icons.Default.QrCode2, Route.DeviceSync, 2),
    DrawerItem("App 设置", "App settings", Icons.Default.Settings, Route.Settings, 2),
    DrawerItem("关于", "About", Icons.Default.Info, Route.About, 2),
)

private val drawerItems get() = drawerItemsAll.filter { it.route !in deskHidden }

@Composable
internal fun DrawerContent(onPick: (Route) -> Unit) {
    val host by AppState.host.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        // 头部：品牌块 + 当前电脑
        Row(Modifier.padding(start = 20.dp, top = 24.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.small, modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Hub, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp)) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(L.t("DSH 桌面版", "DSH Desktop"), style = MaterialTheme.typography.titleMedium)
                val hn = host?.hostName?.ifBlank { null } ?: host?.instanceId?.take(12)
                if (hn != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Computer, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(hn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        var lastGroup = -1
        drawerItems.forEach { item ->
            if (item.group != lastGroup) {
                Text(when (item.group) { 0 -> L.t("工作", "Work"); 1 -> L.t("宿主管理", "Host"); else -> L.t("其它", "More") },
                    Modifier.padding(start = 28.dp, top = if (lastGroup < 0) 4.dp else 16.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                lastGroup = item.group
            }
            val sel = Nav.base == item.route
            NavigationDrawerItem(
                label = { Text(L.t(item.zh, item.en), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (sel) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium)) },
                icon = { Icon(item.icon, null, Modifier.size(22.dp)) },
                selected = sel,
                onClick = { onPick(item.route) },
                modifier = Modifier.padding(horizontal = 12.dp).height(48.dp),
                colors = NavigationDrawerItemDefaults.colors(
                    unselectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

@Composable
private fun MainWithDrawer() {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val wc = widthClass()
    val layout = AppState.layoutMode.collectAsState().value
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    // 双栏：平板宽度自动开；「平板双栏」模式下手机横屏也开；「手机单栏」强制关
    val twoPane = when (layout) { "single" -> false; "dual" -> wc != WidthClass.Compact || landscape; else -> wc != WidthClass.Compact }
    Nav.twoPane = twoPane
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = !drawerState.isOpen && Nav.canGoBack) { Nav.pop() }
    if (twoPane) {
        Row(Modifier.fillMaxSize()) {
            if (wc == WidthClass.Expanded) {
                PermanentDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(264.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))) {
                    DrawerContent { Nav.root(it) }
                }
            } else {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        drawerItems.forEach { item ->
                            NavigationRailItem(selected = Nav.base == item.route, onClick = { Nav.root(item.route) },
                                icon = { Icon(item.icon, L.t(item.zh, item.en)) },
                                label = { Text(L.t(item.zh, item.en).take(4), maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalWide provides true) {
                Box(Modifier.weight(1f)) { TwoPaneContent() }
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !Nav.canPop,
            drawerContent = { ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) { DrawerContent { scope.launch { drawerState.close() }; Nav.root(it) } } },
        ) {
            CompositionLocalProvider(LocalDrawer provides { scope.launch { drawerState.open() } }) { RouteContent(Nav.top) }
        }
    }
}

/** 宽屏：会话列表 + 聊天左右并排；其它页面整块显示。 */
@Composable
private fun TwoPaneContent() {
    val top = Nav.top
    val base = Nav.base
    if ((base == Route.Sessions || base == Route.Archived) && (top is Route.Chat || top == base)) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.4f)) { RouteContent(base) }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(0.6f)) {
                if (top is Route.Chat) RouteContent(top)
                else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    com.qdmz.dsh.ui.components.EmptyBox(L.t("选择左侧的会话，或新建一个", "Pick a session on the left, or start a new one"), Icons.Default.Forum, L.t("还没打开会话", "No session open"))
                }
            }
        }
    } else RouteContent(top)
}

@Composable
private fun RouteContent(r: Route) {
    when (r) {
        Route.Home -> HomeScreen()
        Route.Browser -> BrowserScreen()
        Route.ServerBrowser -> ServerBrowserScreen()
        Route.Mcp -> McpScreen()
        Route.Skills -> SkillsScreen()
        Route.Sessions -> SessionListScreen(archived = false)
        Route.Archived -> SessionListScreen(archived = true)
        is Route.Chat -> key(r.sessionId) { ChatScreen(r.sessionId, r.title) }
        is Route.Subagents -> SubagentsScreen(r.sessionId)
        is Route.SubagentChat -> key(r.childSessionId) { SubagentChatScreen(r) }
        Route.Workspaces -> WorkspacesScreen()
        is Route.Files -> key(r.path) { FilesScreen(r) }
        is Route.FilePreview -> key(r.path) { FilePreviewScreen(r) }
        is Route.Git -> key(r.workspaceId, r.repo) { GitScreen(r) }
        is Route.Snapshots -> key(r.workspaceId) { SnapshotsScreen(r) }
        Route.Database -> DatabaseScreen()
        Route.Project -> ProjectScreen()
        Route.Deps -> DepsScreen()
        Route.ProjectMemory -> ProjectMemoryScreen()
        Route.SubagentTasks -> SubagentTasksScreen()
        Route.Build -> BuildScreen()
        Route.LocalFiles -> LocalFilesScreen()
        Route.LocalCode -> LocalCodeScreen()
        Route.Gitee -> GiteeScreen()
        Route.SshKeys -> SshKeysScreen()
        is Route.CodeSearch -> key(r.workspaceId) { CodeSearchScreen(r.workspaceId) { path, line -> Nav.push(Route.FilePreview(path, line = line)) } }
        Route.Plugins -> PluginsScreen()
        Route.Channels -> ChannelsScreen()
        Route.HostSettings -> HostSettingsScreen()
        Route.Schedules -> SchedulesScreen()
        is Route.ScheduleEdit -> ScheduleEditScreen(r)
        Route.PresetsSkills -> PresetsSkillsScreen()
        Route.Devices -> DevicesScreen()
        Route.Console -> ConsoleScreen()
        Route.Settings -> SettingsScreen()
        Route.About -> com.qdmz.dsh.ui.screens.AboutScreen()
        Route.SelfTest -> SelfTestScreen()
        Route.Stats -> StatsScreen()
        Route.Pair -> PairScreen(null)
        Route.Credentials -> CredentialsScreen()
        Route.Connectors -> ConnectorsScreen()
        Route.Terminal -> TerminalScreen()
        Route.MsgChannels -> MsgChannelsScreen()
        is Route.MsgChannel -> key(r.id) { MsgChannelScreen(r.id, r.title) }
        Route.QqBot -> QqBotScreen()
        Route.Agents -> AgentsScreen()
        Route.Groups -> GroupsScreen()
        is Route.Group -> key(r.id) { GroupScreen(r.id, r.title) }
        Route.Extensions -> ExtensionsScreen()
        is Route.ExtensionPage -> key(r.url) { ExtensionPageScreen(r) }
        Route.Favorites -> FavoritesScreen()
        Route.DeviceSync -> DeviceSyncScreen()
        is Route.Artifact -> key(r.path) { ArtifactScreen(r) }
        is Route.SessionArtifacts -> SessionArtifactsScreen(r)
        Route.Artifacts -> ArtifactsHomeScreen()
        Route.ClipHelp -> ClipHelpScreen()
        Route.Guide -> WelcomeGuideScreen(onDone = { _ -> AppState.finishGuide(); Nav.pop() })
    }
}

/** 顶层页左上角的菜单按钮（宽屏侧栏常驻时不画）。桌面版另响应 Esc / 鼠标后退键（DeskBack）。 */
@Composable
fun DrawerButton() {
    // 被压栈打开（例如从内置浏览器进服务器浏览器、从概览进设备页）时显示返回，而不是抽屉（v1.1.3）
    if (Nav.canPop) { IconButton(onClick = { Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back")) }; return }
    if (LocalWide.current) return
    val open = LocalDrawer.current
    IconButton(onClick = open) { Icon(Icons.Default.Menu, L.t("菜单", "Menu")) }
}

/**
 * 从其它 App 分享进来（文字 / 文件），且当前不在聊天页时：问发到哪里——新对话，或上传到某个工作区。
 * 聊天页打开时由聊天页自己接住（附到输入框 / 附件）。
 */
@Composable
private fun ShareTargetDialog() {
    val share by AppState.pendingShare.collectAsState()
    val i = share ?: return
    if (Nav.top is Route.Chat) return
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri: Uri? = i.extras[Intent.EXTRA_STREAM] as? Uri
    val text = i.getStringExtra(Intent.EXTRA_TEXT)
    var workspaces by remember { mutableStateOf<List<kotlinx.serialization.json.JsonObject>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { workspaces = try { api.workspaces().objs("items") } catch (_: Exception) { emptyList() } }
    AlertDialog(onDismissRequest = { if (busy == null) AppState.pendingShare.value = null },
        icon = { Icon(Icons.Default.Share, null) },
        title = { Text(L.t("拖入的内容", "Dropped into DSH")) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(if (uri != null) L.t("文件：", "File: ") + (uri.lastPathSegment ?: "") else L.t("文字：", "Text: ") + (text ?: "").take(120), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                busy?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it, style = MaterialTheme.typography.labelSmall) }
                ListItem(headlineContent = { Text(L.t("发到新对话", "Start a new chat")) }, leadingContent = { Icon(Icons.Default.AddComment, null) },
                    modifier = Modifier.padding(0.dp).let { m -> m },
                    trailingContent = { TextButton(enabled = busy == null, onClick = {
                        busy = L.t("新建会话…", "Creating session…")
                        scope.launch {
                            try {
                                val id = api.newSession(AppState.store.defaultCwd.ifBlank { null }).str("sessionId")
                                Nav.root(Route.Sessions); Nav.push(Route.Chat(id, L.t("新会话", "New chat"))) // 聊天页会接住这条分享
                            } catch (e: Exception) { toast(ctx, e.userText()); AppState.pendingShare.value = null }
                            busy = null
                        }
                    }) { Text(L.t("选择", "Go")) } })
                if (uri != null) {
                    Text(L.t("上传到工作区", "Upload to a workspace"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                    val ws = workspaces
                    if (ws == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    (listOf(null) + (ws ?: emptyList())).forEach { w ->
                        val label = w?.let { it.str("title").ifBlank { it.str("path").substringAfterLast('/') } } ?: L.t("电脑收件箱", "Host inbox")
                        ListItem(headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { w?.str("path")?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) } },
                            leadingContent = { Icon(if (w == null) Icons.Default.Inbox else Icons.Default.Folder, null) },
                            trailingContent = { TextButton(enabled = busy == null, onClick = {
                                busy = L.t("上传中…", "Uploading…")
                                scope.launch {
                                    try {
                                        val cr = ctx.contentResolver
                                        val name = uri.lastPathSegment ?: "shared.bin"
                                        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cr.openInputStream(uri)!!.use { it.readBytes() } }
                                        val r = api.upload(name, bytes.size.toLong(), { off, len -> bytes.copyOfRange(off.toInt(), off.toInt() + len) },
                                            destPath = w?.str("path")?.ifBlank { null }) { done -> busy = L.t("上传中… ", "Uploading… ") + com.qdmz.dsh.ui.components.formatBytes(done) }
                                        toast(ctx, L.t("已上传：", "Uploaded: ") + r.str("path").ifBlank { name })
                                        AppState.pendingShare.value = null
                                    } catch (e: Exception) { toast(ctx, e.userText()) }
                                    busy = null
                                }
                            }) { Text(L.t("上传", "Upload")) } })
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { AppState.pendingShare.value = null }, enabled = busy == null) { Text(L.t("取消", "Cancel")) } })
}

/**
 * 本机语音识别组件下载（0.5.1）：宿主没有语音识别服务、本机也还没装离线识别组件时，由聊天页的麦克风按钮打开。
 * 选语言（中文 / English）→ 下载引擎（约 25 MB，仅首次）+ 模型（约 40 MB），国内镜像优先、SHA-256 校验、断点续传。
 */
@Composable
private fun DeskVoiceDialog() {
    val vosk = com.qdmz.dsh.desktop.DeskVosk
    val msg = vosk.prompt ?: return
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var lang by remember { mutableStateOf(com.qdmz.dsh.ui.components.DeskVoicePrefs.lang) }
    var busy by remember { mutableStateOf(false) }
    val st = vosk.state
    fun mb(b: Long) = "%.1f MB".format(b / 1_048_576.0)
    AlertDialog(onDismissRequest = { if (!busy) vosk.prompt = null },
        icon = { Icon(Icons.Default.Mic, null) },
        title = { Text(L.t("本机语音识别", "On-device speech recognition")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(msg, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(L.t("离线识别引擎 Vosk（免费、开源，识别在本机完成，录音不上传）。首次需要下载引擎约 25 MB 和所选语言模型约 40 MB；之后离线可用。",
                    "Uses Vosk (free, open source; audio stays on this computer). First use downloads the engine (~25 MB) and a language model (~40 MB); works offline afterwards."),
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                vosk.MODELS.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = lang == m.lang, onClick = { if (!busy) lang = m.lang })
                        Text(m.label + if (vosk.modelInstalled(m)) L.t("（已下载）", " (downloaded)") else "  " + mb(m.pin.size), style = MaterialTheme.typography.bodySmall)
                    }
                }
                when (st) {
                    is com.qdmz.dsh.desktop.DeskVosk.St.Downloading -> {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { if (st.total > 0) st.done.toFloat() / st.total else 0f }, modifier = Modifier.fillMaxWidth())
                        Text("${st.what} · ${mb(st.done)} / ${mb(st.total)} · ${st.source}", style = MaterialTheme.typography.labelSmall)
                    }
                    is com.qdmz.dsh.desktop.DeskVosk.St.Extracting -> { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Text(L.t("正在解包：", "Unpacking: ") + st.what, style = MaterialTheme.typography.labelSmall) }
                    is com.qdmz.dsh.desktop.DeskVosk.St.Failed -> { Spacer(Modifier.height(8.dp)); Text(L.t("下载失败：", "Download failed: ") + st.msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
                    else -> {}
                }
                val used = remember(st) { vosk.installedBytes() }
                if (used > 0 && !busy) {
                    TextButton(onClick = { vosk.uninstall(); toast(ctx, L.t("已删除本机语音组件", "On-device speech components removed")) }) {
                        Text(L.t("删除已下载的语音组件（", "Delete downloaded speech components (") + mb(used) + L.t("）", ")"))
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                com.qdmz.dsh.ui.components.DeskVoicePrefs.lang = lang
                scope.launch {
                    val ok = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vosk.install(vosk.modelFor(lang)) }; true } catch (_: Throwable) { false }
                    busy = false
                    if (ok) { vosk.prompt = null; toast(ctx, L.t("本机语音识别已就绪，再点一次麦克风开始说话", "On-device recognition ready; click the mic again to speak")) }
                }
            }) { Text(if (vosk.readyModel(lang)?.lang == lang) L.t("使用", "Use") else L.t("下载", "Download")) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { vosk.prompt = null }) { Text(L.t("取消", "Cancel")) } })
}
