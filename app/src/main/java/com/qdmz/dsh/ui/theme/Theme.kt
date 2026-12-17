package com.qdmz.dsh.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/*
 * DSH 设计系统（v1.0.9）
 * ─────────────────────
 * · 品牌色：沉静的靛蓝（Indigo 600 #4F5BD5）为主色，石板灰蓝为辅色，青绿为点缀；
 *   中性面全部带一点点冷调，亮 / 暗两套都按 Material 3 色调角色完整给出（含 surfaceContainer* 五级色调高度）。
 * · 语义色（成功 / 警告 / 提示 / 错误）亮暗各一套，经 LocalDshSemantic 提供，页面用 DshColors.xxx 读取。
 * · 间距统一 8dp 栅格（Space），卡片圆角 16dp、小块 12dp（Shapes）。
 * · 主题：浅色 / 深色 / 跟随系统，Android 12+ 可选「跟随壁纸取色」（默认关）。
 */

// ── 亮色 ──────────────────────────────────────────────────────────────
private val Light = lightColorScheme(
    primary = Color(0xFF4F5BD5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E3FF), onPrimaryContainer = Color(0xFF0B1660),
    secondary = Color(0xFF5A5F78), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E2F2), onSecondaryContainer = Color(0xFF171B2E),
    tertiary = Color(0xFF00796B), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDEEE8), onTertiaryContainer = Color(0xFF00201C),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFE2DE), onErrorContainer = Color(0xFF5C0006),
    background = Color(0xFFF6F7FB), onBackground = Color(0xFF1A1B22),
    surface = Color(0xFFF6F7FB), onSurface = Color(0xFF1A1B22),
    surfaceVariant = Color(0xFFE3E4EE), onSurfaceVariant = Color(0xFF4A4C5A),
    surfaceTint = Color(0xFF4F5BD5),
    surfaceBright = Color(0xFFFCFCFF), surfaceDim = Color(0xFFDADBE3),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF0F1F7),
    surfaceContainer = Color(0xFFEAEBF2), surfaceContainerHigh = Color(0xFFE4E5EE),
    surfaceContainerHighest = Color(0xFFDEDFE9),
    outline = Color(0xFF7A7C8B), outlineVariant = Color(0xFFD2D3DE),
    inverseSurface = Color(0xFF2F3038), inverseOnSurface = Color(0xFFF1F0F8), inversePrimary = Color(0xFFBCC2FF),
    scrim = Color.Black,
)

// ── 暗色 ──────────────────────────────────────────────────────────────
private val Dark = darkColorScheme(
    primary = Color(0xFFBCC2FF), onPrimary = Color(0xFF1B2678),
    primaryContainer = Color(0xFF3540B8), onPrimaryContainer = Color(0xFFE0E3FF),
    secondary = Color(0xFFC3C6DC), onSecondary = Color(0xFF2C3043),
    secondaryContainer = Color(0xFF42465B), onSecondaryContainer = Color(0xFFE0E2F2),
    tertiary = Color(0xFF7FD6C8), onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF005047), onTertiaryContainer = Color(0xFFCDEEE8),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF7A1014), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111218), onBackground = Color(0xFFE3E3EC),
    surface = Color(0xFF111218), onSurface = Color(0xFFE3E3EC),
    surfaceVariant = Color(0xFF45475A), onSurfaceVariant = Color(0xFFC5C6D6),
    surfaceTint = Color(0xFFBCC2FF),
    surfaceBright = Color(0xFF37383F), surfaceDim = Color(0xFF111218),
    surfaceContainerLowest = Color(0xFF0C0D12), surfaceContainerLow = Color(0xFF191A21),
    surfaceContainer = Color(0xFF1D1E26), surfaceContainerHigh = Color(0xFF272831),
    surfaceContainerHighest = Color(0xFF32333C),
    outline = Color(0xFF8E90A0), outlineVariant = Color(0xFF3C3E4C),
    inverseSurface = Color(0xFFE3E3EC), inverseOnSurface = Color(0xFF2F3038), inversePrimary = Color(0xFF4F5BD5),
    scrim = Color.Black,
)

/** 语义色：成功 / 警告 / 提示 / 错误，各有前景、容器、容器上文字三种。 */
@Immutable
data class DshSemantic(
    val ok: Color, val okContainer: Color, val onOkContainer: Color,
    val warn: Color, val warnContainer: Color, val onWarnContainer: Color,
    val info: Color, val infoContainer: Color, val onInfoContainer: Color,
    val danger: Color, val dangerContainer: Color, val onDangerContainer: Color,
    val codeBg: Color, val codeHeader: Color,
)

private val LightSemantic = DshSemantic(
    ok = Color(0xFF1E7F4E), okContainer = Color(0xFFDDF3E5), onOkContainer = Color(0xFF0B3B22),
    warn = Color(0xFFB25E00), warnContainer = Color(0xFFFFEBD3), onWarnContainer = Color(0xFF4A2600),
    info = Color(0xFF3B5BDB), infoContainer = Color(0xFFE3E8FF), onInfoContainer = Color(0xFF14246B),
    danger = Color(0xFFC62828), dangerContainer = Color(0xFFFFE2DE), onDangerContainer = Color(0xFF5C0006),
    codeBg = Color(0xFFF1F2F8), codeHeader = Color(0xFFE6E7F0),
)

private val DarkSemantic = DshSemantic(
    ok = Color(0xFF6FD69A), okContainer = Color(0xFF173A28), onOkContainer = Color(0xFFC4F0D4),
    warn = Color(0xFFFFB866), warnContainer = Color(0xFF3F2A10), onWarnContainer = Color(0xFFFFDDB5),
    info = Color(0xFF9FB2FF), infoContainer = Color(0xFF222B52), onInfoContainer = Color(0xFFDCE2FF),
    danger = Color(0xFFFF8A80), dangerContainer = Color(0xFF4A1416), onDangerContainer = Color(0xFFFFDAD6),
    codeBg = Color(0xFF16171E), codeHeader = Color(0xFF20212A),
)

val LocalDshSemantic = staticCompositionLocalOf { LightSemantic }

/** 8dp 栅格间距。 */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    /** 页面左右边距。 */
    val page = 16.dp
}

/** 统一字号阶梯：中文正文略加行高，标题用中粗，避免默认 Roboto 行距在中文下显得挤。 */
private val DshTypography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 25.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
    )
}

private val DshShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** 解析主题设置：mode = system | light | dark；旧版本存的 "dynamic" 视为跟随系统 + 壁纸取色。 */
fun themeMode(stored: String): String = when (stored) { "light", "dark" -> stored; else -> "system" }

/**
 * @param theme   system | light | dark（兼容旧值 dynamic）
 * @param dynamic Android 12+ 跟随壁纸取色（默认关）
 */
@Composable
fun DshTheme(theme: String, dynamic: Boolean = theme == "dynamic", content: @Composable () -> Unit) {
    val dark = when (themeMode(theme)) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val ctx = LocalContext.current
    val scheme: ColorScheme = if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) Dark else Light
    // 手动选了与系统相反的深浅时，状态栏 / 导航栏图标颜色跟着 App 主题走
    val view = LocalView.current
    if (!view.isInEditMode && !LocalInspectionMode.current) {
        SideEffect {
            (view.context as? Activity)?.window?.let { w ->
                val c = WindowCompat.getInsetsController(w, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalDshSemantic provides if (dark) DarkSemantic else LightSemantic) {
        MaterialTheme(colorScheme = scheme, typography = DshTypography, shapes = DshShapes, content = content)
    }
}

/** 语义色入口（亮暗自动切换）。旧代码里的 add / del / warn / info 名字保留。 */
object DshColors {
    val semantic: DshSemantic @Composable @ReadOnlyComposable get() = LocalDshSemantic.current
    val add: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.ok
    val del: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.danger
    val addBg: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.okContainer
    val delBg: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.dangerContainer
    val warn: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.warn
    val warnBg: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.warnContainer
    val info: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.info
    val infoBg: Color @Composable @ReadOnlyComposable get() = LocalDshSemantic.current.infoContainer
}

/** 文本样式小工具：等宽代码。 */
val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
