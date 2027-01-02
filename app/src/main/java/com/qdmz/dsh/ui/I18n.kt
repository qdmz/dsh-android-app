package com.qdmz.dsh.ui

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 应用内语言（v1.0.2）：system / zh / en。
 * Android 13+ 同步写入系统的「按应用设置语言」（LocaleManager），系统设置里也能切；
 * 界面文案用 L.t("中文", "English") 就地给两种写法（v1.0.4 起全部页面；core 的错误说明经 core.Tr 跟随同一开关）。
 */
object L {
    var lang by mutableStateOf("system")
        private set

    /** 是否选过语言（首启语言选择页用）：老用户已存过 lang 偏好的视为选过，不再弹。 */
    var langChosen by mutableStateOf(true)
        private set

    val isEn: Boolean get() = when (lang) { "en" -> true; "zh" -> false; else -> !Locale.getDefault().language.startsWith("zh") }

    fun t(zh: String, en: String): String = com.qdmz.dsh.AppFlavor.text(if (isEn) en else zh)

    fun init(ctx: Context) {
        val prefs = ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)
        lang = prefs.getString("lang", "system") ?: "system"
        langChosen = prefs.contains("lang") || prefs.getBoolean("lang_chosen", false)
        com.qdmz.dsh.core.Tr.isEn = { isEn }
        com.qdmz.dsh.core.Tr.rewrite = { com.qdmz.dsh.AppFlavor.text(it) }
    }

    fun set(ctx: Context, v: String) {
        lang = v
        langChosen = true
        ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).edit()
            .putString("lang", v).putBoolean("lang_chosen", true).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val lm = ctx.getSystemService(android.app.LocaleManager::class.java)
                lm?.applicationLocales = if (v == "system") android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(if (v == "zh") "zh-CN" else "en")
            } catch (_: Exception) {}
        }
    }
}
