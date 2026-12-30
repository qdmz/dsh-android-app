package androidx.core.view

object WindowCompat {
    class Controller { var isAppearanceLightStatusBars = false; var isAppearanceLightNavigationBars = false }
    fun getInsetsController(window: Any?, view: Any?): Controller = Controller()
    fun setDecorFitsSystemWindows(window: Any?, fits: Boolean) {}
}
