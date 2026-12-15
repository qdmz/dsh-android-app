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
 * 界面文案用 L.t("中文", "English") 就地给两种写法（首批覆盖导航、设置、首页、错误说明；其余页面陆续补齐）。
 */
object L {
    var lang by mutableStateOf("system")
        private set

    val isEn: Boolean get() = when (lang) { "en" -> true; "zh" -> false; else -> !Locale.getDefault().language.startsWith("zh") }

    fun t(zh: String, en: String): String = if (isEn) en else zh

    fun init(ctx: Context) {
        lang = ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).getString("lang", "system") ?: "system"
    }

    fun set(ctx: Context, v: String) {
        lang = v
        ctx.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE).edit().putString("lang", v).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val lm = ctx.getSystemService(android.app.LocaleManager::class.java)
                lm?.applicationLocales = if (v == "system") android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(if (v == "zh") "zh-CN" else "en")
            } catch (_: Exception) {}
        }
    }
}
