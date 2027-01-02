package com.qdmz.dsh

import com.qdmz.dsh.ui.L

/**
 * 共享界面里随平台变化的少量文案（安卓版）。桌面版在 desktop/ 下有同名同签名的实现。
 * 用法：AppFlavor.pick(安卓文案, 桌面文案)。
 */
object AppFlavor {
    /** 安卓版取第一个。 */
    fun pick(phone: String, @Suppress("UNUSED_PARAMETER") desktop: String): String = phone
    /** 桌面版才显示的少量功能入口（例如扩展包设备码）；安卓版恒为 false。 */
    const val isDesktop: Boolean = false
    // 界面文案的平台改写（L.t / core Tr.t 的结果都经过这里）：安卓版原样返回；桌面版把「手机」说成「本机 / 设备」。
    fun text(s: String): String = s
    val appName: String get() = L.t("DSH 移动端", "DSH Mobile")
    val platformName: String get() = L.t("安卓版", "Android")
}
