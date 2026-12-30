package com.qdmz.dsh

import com.qdmz.dsh.ui.L

/**
 * 共享界面里随平台变化的少量文案（安卓版）。桌面版在 desktop/ 下有同名同签名的实现。
 * 用法：AppFlavor.pick(安卓文案, 桌面文案)。
 */
object AppFlavor {
    /** 安卓版取第一个。 */
    fun pick(phone: String, @Suppress("UNUSED_PARAMETER") desktop: String): String = phone
    val appName: String get() = L.t("DSH 移动端", "DSH Mobile")
    val platformName: String get() = L.t("安卓版", "Android")
}
