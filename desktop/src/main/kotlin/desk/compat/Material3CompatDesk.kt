package androidx.compose.material3

import android.content.Context

/** 桌面没有壁纸取色：回落到默认配色。 */
fun dynamicLightColorScheme(ctx: Context): ColorScheme = lightColorScheme()
fun dynamicDarkColorScheme(ctx: Context): ColorScheme = darkColorScheme()
