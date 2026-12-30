package com.qdmz.dsh.desktop

import android.content.Intent
import android.net.Uri
import com.qdmz.dsh.ui.L
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File

/** 桌面系统集成：提示条、剪贴板、用系统程序打开网址 / 文件、把安卓 Intent 翻译成桌面动作。 */
object DeskShell {
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toasts: SharedFlow<String> = _toasts

    /** 最近一次保存到下载目录的文件（提示条「打开文件夹」用）。 */
    @Volatile var lastSaved: File? = null

    fun toast(msg: String) { if (msg.isNotBlank()) _toasts.tryEmit(msg) }

    fun copy(text: String) {
        try { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) } catch (_: Exception) {}
    }

    fun paste(): String = try {
        Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String ?: ""
    } catch (_: Exception) { "" }

    /** 用系统默认浏览器打开网址。 */
    fun browse(url: String): Boolean {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(java.net.URI(url)); return true
            }
        } catch (_: Exception) {}
        return exec(url)
    }

    /** 用系统默认程序打开本机文件。 */
    fun open(f: File): Boolean {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                java.awt.Desktop.getDesktop().open(f); return true
            }
        } catch (_: Exception) {}
        return exec(f.absolutePath)
    }

    /** 在文件管理器里显示文件所在目录。 */
    fun reveal(f: File): Boolean {
        if (DeskPaths.isWindows) return try { ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start(); true } catch (_: Exception) { false }
        return open(f.parentFile ?: f)
    }

    private fun exec(target: String): Boolean = try {
        val cmd = when {
            DeskPaths.isWindows -> listOf("rundll32", "url.dll,FileProtocolHandler", target)
            DeskPaths.isMac -> listOf("open", target)
            else -> listOf("xdg-open", target)
        }
        ProcessBuilder(cmd).redirectErrorStream(true).start(); true
    } catch (_: Exception) { false }

    /** 共享源码 ctx.startActivity(intent) 的桌面解释。 */
    fun handle(intent: Intent) {
        val target = if (intent.action == Intent.ACTION_CHOOSER) (intent.extras[Intent.EXTRA_INTENT] as? Intent ?: intent) else intent
        when (target.action) {
            Intent.ACTION_VIEW -> {
                val u = target.data ?: return
                val f = u.toFile()
                val ok = if (f != null) open(f) else browse(u.toString())
                if (!ok) { copy(u.toString()); toast(L.t("无法调用系统程序，地址已复制：", "Couldn't launch a system app; copied: ") + u) }
            }
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val stream = target.extras[Intent.EXTRA_STREAM] as? Uri
                val f = stream?.toFile()
                if (f != null) {
                    reveal(f)
                    toast(L.t("已在文件管理器中显示：", "Shown in file manager: ") + f.name)
                } else {
                    val text = target.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                    copy(text)
                    toast(L.t("桌面版没有系统分享，内容已复制到剪贴板", "No system share on desktop — copied to clipboard"))
                }
            }
            else -> toast(L.t("桌面版不支持这个操作", "Not supported on desktop"))
        }
    }
}
