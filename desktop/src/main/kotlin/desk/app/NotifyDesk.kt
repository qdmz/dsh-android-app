package com.qdmz.dsh.notify

import android.content.Context
import com.qdmz.dsh.desktop.DeskTray
import com.qdmz.dsh.data.AppState

/**
 * 桌面通知：走系统托盘气泡（Windows 通知中心 / Linux 桌面通知）。
 * 与安卓同名同签名，HostWatcher 等共享代码直接调用。
 */
object Notifier {
    const val CH_ATTENTION = "attention"
    const val CH_DONE = "done"
    const val CH_SERVICE = "service"
    const val CH_SUBAGENT = "subagent"

    fun createChannels(ctx: Context) {}
    fun canPost(ctx: Context): Boolean = DeskTray.supported

    fun notifySession(ctx: Context, sessionId: String, title: String, text: String, attention: Boolean, channel: String? = null) {
        DeskTray.notify(title, text, attention, sessionId)
    }

    fun cancel(ctx: Context, sessionId: String) {}
}

/** 安卓的前台保活服务在桌面上的对应：关窗后留在托盘、事件流继续跑。 */
class WatchService {
    companion object {
        fun start(ctx: Context) { AppState.store.backgroundService = true; HostWatcher.start(ctx) }
        fun stop(ctx: Context) { AppState.store.backgroundService = false }
    }
}
