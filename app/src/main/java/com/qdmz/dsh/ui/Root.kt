package com.qdmz.dsh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.screens.*
import com.qdmz.dsh.ui.theme.DshTheme
import kotlinx.coroutines.launch

val LocalDrawer = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun DshRoot() {
    val theme by AppState.theme.collectAsState()
    val host by AppState.host.collectAsState()
    DshTheme(theme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val pendingPair by AppState.pendingPairText.collectAsState()
            if (host == null || pendingPair != null || Nav.top == Route.Pair) {
                if (Nav.top == Route.SelfTest) SelfTestScreen() else PairScreen(initialText = pendingPair)
                BackHandler(enabled = host != null) { AppState.pendingPairText.value = null; if (Nav.top == Route.Pair) Nav.pop() }
            } else {
                MainWithDrawer()
            }
        }
    }
}

private data class DrawerItem(val label: String, val icon: ImageVector, val route: Route)

private val drawerItems = listOf(
    DrawerItem("会话", Icons.Default.Forum, Route.Sessions),
    DrawerItem("工作区与文件", Icons.Default.Folder, Route.Workspaces),
    DrawerItem("定时任务", Icons.Default.Schedule, Route.Schedules),
    DrawerItem("插件管理", Icons.Default.Extension, Route.Plugins),
    DrawerItem("模型与渠道", Icons.Default.Hub, Route.Channels),
    DrawerItem("宿主设置", Icons.Default.Tune, Route.HostSettings),
    DrawerItem("Agent 预设与技能", Icons.Default.Psychology, Route.PresetsSkills),
    DrawerItem("设备与连接", Icons.Default.Devices, Route.Devices),
    DrawerItem("用量统计", Icons.Default.BarChart, Route.Stats),
    DrawerItem("接口控制台", Icons.Default.Terminal, Route.Console),
    DrawerItem("App 设置", Icons.Default.Settings, Route.Settings),
)

@Composable
private fun MainWithDrawer() {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val host by AppState.host.collectAsState()
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    BackHandler(enabled = !drawerState.isOpen && Nav.canPop) { Nav.pop() }
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !Nav.canPop,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("DSH 移动端", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 24.dp, top = 24.dp))
                    Text(host?.hostName?.ifBlank { null } ?: host?.instanceId?.take(12) ?: "", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, bottom = 12.dp))
                    drawerItems.forEach { item ->
                        NavigationDrawerItem(
                            label = { Text(item.label) },
                            icon = { Icon(item.icon, null) },
                            selected = Nav.stack.firstOrNull() == item.route,
                            onClick = { scope.launch { drawerState.close() }; Nav.root(item.route) },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalDrawer provides { scope.launch { drawerState.open() } }) {
            when (val r = Nav.top) {
                Route.Sessions -> SessionListScreen(archived = false)
                Route.Archived -> SessionListScreen(archived = true)
                is Route.Chat -> key(r.sessionId) { ChatScreen(r.sessionId, r.title) }
                is Route.Subagents -> SubagentsScreen(r.sessionId)
                is Route.SubagentChat -> key(r.childSessionId) { SubagentChatScreen(r) }
                Route.Workspaces -> WorkspacesScreen()
                is Route.Files -> key(r.path) { FilesScreen(r) }
                is Route.FilePreview -> key(r.path) { FilePreviewScreen(r) }
                is Route.Git -> key(r.workspaceId, r.repo) { GitScreen(r) }
                Route.Plugins -> PluginsScreen()
                Route.Channels -> ChannelsScreen()
                Route.HostSettings -> HostSettingsScreen()
                Route.Schedules -> SchedulesScreen()
                is Route.ScheduleEdit -> ScheduleEditScreen(r)
                Route.PresetsSkills -> PresetsSkillsScreen()
                Route.Devices -> DevicesScreen()
                Route.Console -> ConsoleScreen()
                Route.Settings -> SettingsScreen()
                Route.SelfTest -> SelfTestScreen()
                Route.Stats -> StatsScreen()
                Route.Pair -> PairScreen(null)
            }
        }
    }
}

/** 顶层页左上角的菜单按钮。 */
@Composable
fun DrawerButton() {
    val open = LocalDrawer.current
    IconButton(onClick = open) { Icon(Icons.Default.Menu, "菜单") }
}
