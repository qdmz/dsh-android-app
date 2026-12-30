package com.qdmz.dsh.desktop

import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.TrayState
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

    fun refreshTooltip() {
        val h = AppState.host.value
        val connected = com.qdmz.dsh.notify.HostWatcher.connected.value
        tooltip.value = "DSH · " + (h?.hostName?.ifBlank { null } ?: h?.instanceId?.take(12) ?: L.t("未配对", "not paired")) +
            if (h != null) (if (connected) L.t("（已连接）", " (connected)") else L.t("（未连接）", " (offline)")) else ""
    }
}
