package com.qdmz.dsh.widget

import android.content.Context

/** 桌面没有主屏小组件；托盘图标的提示文字由 DeskTray 自己刷新。 */
object DshWidget {
    fun requestUpdate(ctx: Context) { com.qdmz.dsh.desktop.DeskTray.refreshTooltip() }
}
