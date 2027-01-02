package com.qdmz.dsh.desktop

import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.TrayState
import com.qdmz.dsh.core.bool
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.str
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import kotlinx.coroutines.flow.MutableStateFlow

/** 系统托盘：通知气泡、提示文字、点击回到会话。Compose 的 Tray 由 Main 渲染，这里只放状态。 */
object DeskTray {
    val supported: Boolean by lazy { try { java.awt.SystemTray.isSupported() } catch (_: Throwable) { false } }
    @Volatile var state: TrayState? = null
    val tooltip = MutableStateFlow("DSH")
    /** 通知里点开的会话（窗口回到前台后打开）。 */
    @Volatile var lastSessionId: String? = null
    /** 请求把主窗口带到前台。 */
    val bringToFront = MutableStateFlow(0)

    fun notify(title: String, text: String, attention: Boolean, sessionId: String?) {
        lastSessionId = sessionId
        val s = state
        if (s != null && supported) s.sendNotification(Notification(title, text, if (attention) Notification.Type.Warning else Notification.Type.Info))
        else DeskShell.toast("$title：$text")
    }

    /** 托盘菜单里的最近会话（对应安卓小组件的会话行）：会话 id 与显示文字。 */
    val recent = MutableStateFlow<List<Pair<String, String>>>(emptyList())

    fun refreshTooltip() {
        val h = AppState.host.value
        val connected = com.qdmz.dsh.notify.HostWatcher.connected.value
        // 和安卓小组件同样的统计：运行中、待处理（待审批 / 待回答）；小组件的会话行放到托盘菜单里
        val items = if (h != null) com.qdmz.dsh.notify.HostWatcher.sessions.value else emptyList()
        val running = items.count { it.bool("running") }
        val pending = items.count { it.str("pendingInteraction").isNotEmpty() }
        tooltip.value = "DSH · " + (h?.hostName?.ifBlank { null } ?: h?.instanceId?.take(12) ?: L.t("未配对", "not paired")) +
            (if (h != null) (if (connected) L.t("（已连接）", " (connected)") else L.t("（未连接）", " (offline)")) else "") +
            (if (running > 0) L.t(" · $running 个运行中", " · $running running") else "") +
            (if (pending > 0) L.t(" · $pending 个待处理", " · $pending pending") else "")
        recent.value = items.filter { it.str("parentSessionId").isEmpty() && it.str("sessionId").isNotEmpty() }
            .sortedWith(compareByDescending<kotlinx.serialization.json.JsonObject> { it.str("pendingInteraction").isNotEmpty() }
                .thenByDescending { it.bool("running") }.thenByDescending { it.long("updatedAt") })
            .take(4)
            .map { s ->
                val mark = when {
                    s.str("pendingInteraction") == "approval" -> L.t("【待审批】", "[Approval] ")
                    s.str("pendingInteraction").isNotEmpty() -> L.t("【待回答】", "[Question] ")
                    s.bool("running") -> L.t("【运行中】", "[Running] ")
                    else -> ""
                }
                s.str("sessionId") to (mark + s.str("title").ifBlank { L.t("未命名会话", "Untitled session") }).take(48)
            }
    }
}
