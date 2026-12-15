package com.qdmz.dsh.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 品牌配色（v1.0.2）：主色取 DeepSeek 系的「深海蓝」，辅色青绿、点缀珊瑚。
 * 亮 / 暗两套都按 Material 3 色调角色完整给出，避免默认紫色兜底把卡片、输入框、芯片染成别的颜色。
 */
private val Light = lightColorScheme(
    primary = Color(0xFF2F5BEA), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE3FF), onPrimaryContainer = Color(0xFF001A5C),
    secondary = Color(0xFF00897B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8F1EA), onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFFD9534F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD6), onTertiaryContainer = Color(0xFF410003),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F8FC), onBackground = Color(0xFF1A1C22),
    surface = Color(0xFFF7F8FC), onSurface = Color(0xFF1A1C22),
    surfaceVariant = Color(0xFFE1E3EE), onSurfaceVariant = Color(0xFF454856),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF1F3FA),
    surfaceContainer = Color(0xFFEBEDF6), surfaceContainerHigh = Color(0xFFE5E8F2),
    surfaceContainerHighest = Color(0xFFDFE2EC),
    outline = Color(0xFF757887), outlineVariant = Color(0xFFC5C7D3),
    inverseSurface = Color(0xFF2F3037), inverseOnSurface = Color(0xFFF1F0F7), inversePrimary = Color(0xFFB6C4FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB6C4FF), onPrimary = Color(0xFF002A8F),
    primaryContainer = Color(0xFF1F45C9), onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Color(0xFF7DD8C9), onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF005048), onSecondaryContainer = Color(0xFFC8F1EA),
    tertiary = Color(0xFFFFB4AB), onTertiary = Color(0xFF690005),
    tertiaryContainer = Color(0xFF93000A), onTertiaryContainer = Color(0xFFFFDAD6),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF454856), onSurfaceVariant = Color(0xFFC5C7D3),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191B21),
    surfaceContainer = Color(0xFF1D1F25), surfaceContainerHigh = Color(0xFF282A30),
    surfaceContainerHighest = Color(0xFF33353B),
    outline = Color(0xFF8F909E), outlineVariant = Color(0xFF454856),
    inverseSurface = Color(0xFFE2E2E9), inverseOnSurface = Color(0xFF2F3037), inversePrimary = Color(0xFF2F5BEA),
)

/** 统一字号阶梯：中文正文略加行高，标题用中粗，避免默认 Roboto 行距在中文下显得挤。 */
private val DshTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 21.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 25.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
        labelMedium = t.labelMedium.copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
    )
}

private val DshShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** theme: "system" | "light" | "dark" | "dynamic"（Android 12+ 跟随壁纸取色）。 */
@Composable
fun DshTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val ctx = LocalContext.current
    val scheme = if (theme == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, typography = DshTypography, shapes = DshShapes, content = content)
}

object DshColors {
    val add = Color(0xFF2E7D32)
    val del = Color(0xFFC62828)
    val addBg = Color(0x332E7D32)
    val delBg = Color(0x33C62828)
    val warn = Color(0xFFE67700)
    val warnBg = Color(0x29E67700)
    val info = Color(0xFF1E6FD9)
    val infoBg = Color(0x241E6FD9)
}

/** 文本样式小工具：等宽代码。 */
val MonoSmall = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
