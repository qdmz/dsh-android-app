package com.qdmz.dsh.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF3B5BDB), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF), onPrimaryContainer = Color(0xFF0B1B5C),
    secondary = Color(0xFF5B5D72), tertiary = Color(0xFF7A5260),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFB7C4FF), onPrimary = Color(0xFF13286E),
    primaryContainer = Color(0xFF2B3F99), onPrimaryContainer = Color(0xFFDDE3FF),
    secondary = Color(0xFFC4C5DD), tertiary = Color(0xFFE9B9C8),
)

/** theme: "system" | "light" | "dark" | "dynamic"（Android 12+ 跟随壁纸取色）。 */
@Composable
fun DshTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val ctx = LocalContext.current
    val scheme = if (theme == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, content = content)
}

object DshColors {
    val add = Color(0xFF2E7D32)
    val del = Color(0xFFC62828)
    val addBg = Color(0x332E7D32)
    val delBg = Color(0x33C62828)
    val warn = Color(0xFFE67700)
}
