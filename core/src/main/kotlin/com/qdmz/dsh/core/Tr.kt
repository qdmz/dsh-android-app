package com.qdmz.dsh.core

/**
 * core 模块的文案语言开关（v1.0.4）。core 是纯 JVM、不认识 App 的 L；App 启动时注入 [isEn]。
 * 宿主原样返回的文案不翻译，只翻 core 自己拼的说明。
 */
object Tr {
    /** App 注入：当前是否英文。 */
    @Volatile var isEn: () -> Boolean = { false }
    // App 注入：平台文案改写（安卓原样返回；桌面版把「手机」改成本机说法）。
    @Volatile var rewrite: (String) -> String = { it }
    fun t(zh: String, en: String): String = rewrite(if (isEn()) en else zh)
}
