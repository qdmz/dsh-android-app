package com.qdmz.dsh.ui

import androidx.compose.runtime.mutableStateListOf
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
    data class FilePreview(val path: String, val sessionId: String? = null) : Route
    data class Git(val workspaceId: String, val repo: String? = null, val title: String = "Git") : Route
    data object Plugins : Route
    data object Channels : Route
    data object HostSettings : Route
    data object Schedules : Route
    data class ScheduleEdit(val record: JsonObject? = null, val sessionId: String? = null) : Route
    data object PresetsSkills : Route
    data object Devices : Route
    data object Console : Route
    data object Settings : Route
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
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Home)

    val top: Route get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    /** 宽屏双栏时：在聊天之上再点另一个会话，替换右栏而不是层层压栈。 */
    var twoPane: Boolean = false

    fun push(r: Route) {
        if (twoPane && r is Route.Chat && stack.size >= 2 && stack.last() is Route.Chat) stack[stack.lastIndex] = r
        else stack.add(r)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** 顶层切换（抽屉菜单）：清栈只留目标页。 */
    fun root(r: Route) {
        stack.clear()
        stack.add(r)
    }

    fun openSessionFromNotification(sessionId: String) {
        root(Route.Sessions)
        push(Route.Chat(sessionId))
    }
}
