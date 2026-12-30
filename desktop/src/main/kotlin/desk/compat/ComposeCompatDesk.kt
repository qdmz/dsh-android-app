package androidx.compose.ui.platform

import android.content.Context
import android.content.DesktopContext
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf

/** 共享源码里的 LocalContext.current 在桌面上恒为 DesktopContext。 */
val LocalContext = staticCompositionLocalOf<Context> { DesktopContext }

class DeskView { val isInEditMode: Boolean = true; val context: Context = DesktopContext }
val LocalView = staticCompositionLocalOf { DeskView() }

/** 窗口尺寸（dp），由主窗口按实际大小提供。 */
class Configuration(val screenWidthDp: Int = 1200, val screenHeightDp: Int = 800) {
    val orientation: Int get() = if (screenWidthDp >= screenHeightDp) ORIENTATION_LANDSCAPE else ORIENTATION_PORTRAIT
    companion object { const val ORIENTATION_PORTRAIT = 1; const val ORIENTATION_LANDSCAPE = 2 }
}
val LocalConfiguration = compositionLocalOf { Configuration() }
