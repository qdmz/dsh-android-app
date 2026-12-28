package com.qdmz.dsh.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject

sealed interface Route {
    data object Home : Route
    data object Browser : Route
    data object ServerBrowser : Route
    data object Mcp : Route
    data object Skills : Route
    data object Sessions : Route
    data object Archived : Route
    data class Chat(val sessionId: String, val title: String = "") : Route
    data class Subagents(val sessionId: String) : Route
    data class SubagentChat(val parentSessionId: String, val childSessionId: String, val mode: String, val title: String) : Route
    data object Workspaces : Route
    data class Files(val path: String? = null, val sessionId: String? = null, val title: String = L.t("文件", "Files")) : Route
    data class FilePreview(val path: String, val sessionId: String? = null, val line: Int = 0) : Route
    data class Git(val workspaceId: String, val repo: String? = null, val title: String = "Git") : Route
    /** 工作区快照（v1.1.13）：抽屉顶层入口不带 workspaceId，进页选工作区；工作区菜单进入时直达该工作区。 */
    data class Snapshots(val workspaceId: String? = null, val title: String = "") : Route
    data object Database : Route
    data class CodeSearch(val workspaceId: String? = null) : Route
    data object Project : Route
    data object Deps : Route
    data object ProjectMemory : Route
    data object SubagentTasks : Route
    data object Build : Route
    data object LocalFiles : Route
    data object LocalCode : Route
    data object Gitee : Route
    data object SshKeys : Route
    data object Plugins : Route
    data object Channels : Route
    data object HostSettings : Route
    data object Schedules : Route
    data class ScheduleEdit(val record: JsonObject? = null, val sessionId: String? = null) : Route
    data object PresetsSkills : Route
    data object Devices : Route
    data object Console : Route
    data object Settings : Route
    data object About : Route
    data object SelfTest : Route
    data object Pair : Route
    data object Stats : Route
    data object Credentials : Route
    data object Connectors : Route
    data object Terminal : Route
    data object MsgChannels : Route
    data class MsgChannel(val id: String, val title: String = "") : Route
    data object QqBot : Route
    data object Agents : Route
    data object Groups : Route
    data class Group(val id: String, val title: String = "") : Route
    data object Extensions : Route
    data class ExtensionPage(val title: String, val url: String) : Route
    data object Favorites : Route
    data object DeviceSync : Route
    data class Artifact(val path: String, val name: String = "", val sessionId: String? = null) : Route
    data class SessionArtifacts(val sessionId: String) : Route
    data object Artifacts : Route
    data object ClipHelp : Route
    /** 新手引导（设置 / 关于里重看）。v1.1.4 */
    data object Guide : Route
}

object Nav {
    /** 栈底永远是概览（Route.Home）；抽屉切换的顶层页压在它上面，返回键回到概览（v1.1.3）。 */
    val stack = mutableStateListOf<Route>(Route.Home)

    /** 当前顶层段的深度：1 = 概览本身，2 = [概览, 顶层页]。 */
    private var rootDepth by mutableIntStateOf(1)

    val top: Route get() = stack.last()
    /** 当前所在的顶层页（抽屉高亮、双栏判断用）。 */
    val base: Route get() = stack.getOrNull(rootDepth - 1) ?: stack.first()
    /** 顶层段内还能返回（界面显示返回箭头而不是抽屉按钮）。 */
    val canPop: Boolean get() = stack.size > rootDepth
    /** 系统返回键能不能处理（顶层页 → 概览也算）。 */
    val canGoBack: Boolean get() = stack.size > 1

    /** 宽屏双栏时：在聊天之上再点另一个会话，替换右栏而不是层层压栈。 */
    var twoPane: Boolean = false

    fun push(r: Route) {
        // 无参数入口兜底（v1.1.3）：缺会话 ID 的页面不进栈，会话产物落到全局「产物文件」
        when (r) {
            is Route.Chat -> if (r.sessionId.isBlank()) return
            is Route.Subagents -> if (r.sessionId.isBlank()) return
            is Route.SessionArtifacts -> if (r.sessionId.isBlank()) { push(Route.Artifacts); return }
            else -> {}
        }
        if (twoPane && r is Route.Chat && stack.size >= 2 && stack.last() is Route.Chat) stack[stack.lastIndex] = r
        else if (stack.last() == r) return // launchSingleTop：同一页不重复压栈
        else stack.add(r)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        if (rootDepth > stack.size) rootDepth = stack.size
        return true
    }

    /**
     * 顶层切换（抽屉 / 侧栏 / 概览快捷入口）：相当于 popUpTo(概览) + launchSingleTop——
     * 清掉上一个顶层页及其子页，只留 [概览, 目标]；目标就是概览时只留概览。返回键从顶层页回到概览。
     */
    fun root(r: Route) {
        if (stack.size == (if (r == Route.Home) 1 else 2) && stack.first() == Route.Home && stack.last() == r) return
        stack.clear()
        stack.add(Route.Home)
        if (r != Route.Home) stack.add(r)
        rootDepth = stack.size
    }

    fun openSessionFromNotification(sessionId: String) {
        root(Route.Sessions)
        if (sessionId.isNotBlank()) push(Route.Chat(sessionId))
    }
}
