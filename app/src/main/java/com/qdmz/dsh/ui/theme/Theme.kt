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
 * DSH 设计系统（v1.0.13 换皮：灰蓝渐变底、白色 24dp 圆角卡、胶囊 chip / pill、全宽 56dp 主按钮、28dp 底部弹层；v1.0.9 起的结构不变）
 * ─────────────────────
 * · 品牌色：沉静的靛蓝（Indigo 600 #4F5BD5）为主色，石板灰蓝为辅色，青绿为点缀；
 *   中性面全部带一点点冷调，亮 / 暗两套都按 Material 3 色调角色完整给出（含 surfaceContainer* 五级色调高度）。
 * · 语义色（成功 / 警告 / 提示 / 错误）亮暗各一套，经 LocalDshSemantic 提供，页面用 DshColors.xxx 读取。
 * · 间距统一 8dp 栅格（Space），卡片圆角 16dp、小块 12dp（Shapes）。
 * · 主题：浅色 / 深色 / 跟随系统，Android 12+ 可选「跟随壁纸取色」（默认关）。
 */

// ── 亮色（v1.0.13：柔和灰蓝底 + 白卡 + 靛蓝 #4A5BD4）────────────────────────
private val Light = lightColorScheme(
    primary = Color(0xFF4A5BD4), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE2F5), onPrimaryContainer = Color(0xFF1B2678),
    secondary = Color(0xFF5B6272), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9DFEC), onSecondaryContainer = Color(0xFF2B3350),
    tertiary = Color(0xFFD9951F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFBE8C8), onTertiaryContainer = Color(0xFF4A3000),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFE2DE), onErrorContainer = Color(0xFF5C0006),
    background = Color(0xFFE9ECF3), onBackground = Color(0xFF1A1D26),
    surface = Color(0xFFE9ECF3), onSurface = Color(0xFF1A1D26),
    surfaceVariant = Color(0xFFDDE2EC), onSurfaceVariant = Color(0xFF5B6272),
    surfaceTint = Color(0xFF4A5BD4),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFD5DAE4),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF4F6FA),
    surfaceContainer = Color(0xFFEEF1F6), surfaceContainerHigh = Color(0xFFE4E8F0),
    surfaceContainerHighest = Color(0xFFD9DFEC),
    outline = Color(0xFF8A90A0), outlineVariant = Color(0xFFDCE0E9),
    inverseSurface = Color(0xFF2C303A), inverseOnSurface = Color(0xFFF0F2F7), inversePrimary = Color(0xFFB8C1FF),
    scrim = Color.Black,
)

// ── 暗色（同一结构：#12151C→#1A1F2A 渐变底，卡片 #1E2430）──────────────────────
private val Dark = darkColorScheme(
    primary = Color(0xFF9DA9F5), onPrimary = Color(0xFF16207A),
    primaryContainer = Color(0xFF2C3566), onPrimaryContainer = Color(0xFFDCE2F5),
    secondary = Color(0xFFB4BACB), onSecondary = Color(0xFF262B38),
    secondaryContainer = Color(0xFF2A3142), onSecondaryContainer = Color(0xFFD5DBEA),
    tertiary = Color(0xFFF0B755), onTertiary = Color(0xFF3F2A00),
    tertiaryContainer = Color(0xFF4A3510), onTertiaryContainer = Color(0xFFFBE8C8),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF7A1014), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF12151C), onBackground = Color(0xFFE4E7EE),
    surface = Color(0xFF12151C), onSurface = Color(0xFFE4E7EE),
    surfaceVariant = Color(0xFF2A3040), onSurfaceVariant = Color(0xFFA3AABA),
    surfaceTint = Color(0xFF9DA9F5),
    surfaceBright = Color(0xFF333A4A), surfaceDim = Color(0xFF12151C),
    surfaceContainerLowest = Color(0xFF1E2430), surfaceContainerLow = Color(0xFF1A1F2A),
    surfaceContainer = Color(0xFF222836), surfaceContainerHigh = Color(0xFF262D3A),
    surfaceContainerHighest = Color(0xFF2E3544),
    outline = Color(0xFF7A8194), outlineVariant = Color(0xFF2C3342),
    inverseSurface = Color(0xFFE4E7EE), inverseOnSurface = Color(0xFF2C303A), inversePrimary = Color(0xFF4A5BD4),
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
    codeBg = Color(0xFFF2F4F9), codeHeader = Color(0xFFE6EAF2),
)

private val DarkSemantic = DshSemantic(
    ok = Color(0xFF6FD69A), okContainer = Color(0xFF173A28), onOkContainer = Color(0xFFC4F0D4),
    warn = Color(0xFFFFB866), warnContainer = Color(0xFF3F2A10), onWarnContainer = Color(0xFFFFDDB5),
    info = Color(0xFF9FB2FF), infoContainer = Color(0xFF222B52), onInfoContainer = Color(0xFFDCE2FF),
    danger = Color(0xFFFF8A80), dangerContainer = Color(0xFF4A1416), onDangerContainer = Color(0xFFFFDAD6),
    codeBg = Color(0xFF161A23), codeHeader = Color(0xFF20252F),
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
    extraSmall = RoundedCornerShape(14.dp),   // 输入框（OutlinedTextField 默认用它）
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),       // 卡片
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),   // 底部弹层 / 对话框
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

/** 页面底色：柔和灰蓝渐变（浅 #E9ECF3→#DDE2EC，深 #12151C→#1A1F2A）。 */
object DshBg {
    val lightTop = Color(0xFFE9ECF3); val lightBottom = Color(0xFFDDE2EC)
    val darkTop = Color(0xFF12151C); val darkBottom = Color(0xFF1A1F2A)
    /** 主色描边（选中卡片）、禁用主按钮灰。 */
    val selectedBorder = Color(0xFF8C9BE0); val disabledButton = Color(0xFFC9CED8); val disabledButtonDark = Color(0xFF353C4B)
    val amber = Color(0xFFD9951F)
    @Composable @ReadOnlyComposable fun isDark(): Boolean = MaterialTheme.colorScheme.background.let { (it.red + it.green + it.blue) / 3f < 0.5f }
    @Composable @ReadOnlyComposable fun brush(): androidx.compose.ui.graphics.Brush =
        if (isDark()) androidx.compose.ui.graphics.Brush.verticalGradient(listOf(darkTop, darkBottom)) else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(lightTop, lightBottom))
}

/** 文本样式小工具：等宽代码。 */
val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
