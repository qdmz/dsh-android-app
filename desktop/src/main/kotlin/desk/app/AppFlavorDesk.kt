package com.qdmz.dsh

import com.qdmz.dsh.ui.L

/** 共享界面里随平台变化的文案（桌面版，替换安卓的 AppFlavor.kt）。 */
object AppFlavor {
    /** 桌面版取第二个。 */
    fun pick(@Suppress("UNUSED_PARAMETER") phone: String, desktop: String): String = desktop
    /** 桌面版才显示的少量功能入口（例如扩展包设备码）；安卓版恒为 false。 */
    const val isDesktop: Boolean = true
    val appName: String get() = L.t("DSH 桌面版", "DSH Desktop")
    val platformName: String get() = L.t("桌面版（", "Desktop (") + com.qdmz.dsh.desktop.DeskPaths.platformLabel.removeSuffix(" Desktop") + L.t("）", ")")
}
