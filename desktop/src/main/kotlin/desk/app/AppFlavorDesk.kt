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

    // 共享界面文案里把「手机」说成桌面上的说法（0.5.0）：客户端 = 本机 / 这台设备，宿主仍叫「电脑」。
    // 明确指安卓手机的说法（手机号、从手机导入、旧手机、安卓手机、手机那样……）保留不改。
    private val keepZh = listOf("手机号", "从手机", "旧手机", "手机那样", "安卓手机", "手机版", "手机 App", "手机端", "手机和", "和手机", "手机或", "或手机", "手机上的 DSH 移动端")
    private val zhRules = listOf("这台手机" to "本机", "多部手机" to "多台设备", "一部手机" to "一台设备", "部手机" to "台设备", "新手机" to "新设备", "手机本地" to "本机", "手机缓存" to "本机缓存", "手机" to "本机")
    private val keepEn = listOf(
        Regex("\\bphone numbers?\\b", RegexOption.IGNORE_CASE), Regex("\\bAndroid phones?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bfrom (your|a) phone\\b", RegexOption.IGNORE_CASE), Regex("\\bold phone\\b", RegexOption.IGNORE_CASE),
        Regex("\\bphone-style\\b", RegexOption.IGNORE_CASE), Regex("\\bphone apps?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bphones? (and|or) (desktops?|computers?)\\b", RegexOption.IGNORE_CASE), Regex("\\bon my phone\\b", RegexOption.IGNORE_CASE),
    )
    private val enRules = listOf(
        Regex("\\b(this|the|your) phone\\b") to "this device",
        Regex("\\b(This|The|Your) phone\\b") to "This device",
        Regex("\\bphones\\b") to "devices", Regex("\\bPhones\\b") to "Devices",
        Regex("\\bphone\\b") to "device", Regex("\\bPhone\\b") to "Device",
    )

    fun text(s: String): String {
        val zh = s.contains("手机")
        val en = s.contains("phone", ignoreCase = true)
        if (!zh && !en) return s
        val kept = ArrayList<String>()
        fun hold(m: String): String { kept += m; return "\u0001" + (kept.size - 1) + "\u0002" }
        var r = s
        if (zh) {
            keepZh.forEach { k -> if (r.contains(k)) r = r.replace(k, hold(k)) }
            zhRules.forEach { (a, b) -> r = r.replace(a, b) }
        }
        if (en) {
            keepEn.forEach { re -> r = re.replace(r) { hold(it.value) } }
            enRules.forEach { (re, b) -> r = re.replace(r, b) }
        }
        if (kept.isNotEmpty()) r = Regex("\u0001(\\d+)\u0002").replace(r) { kept[it.groupValues[1].toInt()] }
        return r
    }
}
