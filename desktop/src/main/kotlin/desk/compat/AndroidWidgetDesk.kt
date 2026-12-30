package android.widget

import android.content.Context
import com.qdmz.dsh.desktop.DeskShell

/** 桌面版 Toast：显示在主窗口底部的提示条。 */
class Toast private constructor(private val text: CharSequence) {
    fun show() { DeskShell.toast(text.toString()) }
    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        fun makeText(ctx: Context?, text: CharSequence?, duration: Int): Toast = Toast(text ?: "")
        fun makeText(ctx: Context?, resId: Int, duration: Int): Toast = Toast("")
    }
}
