package com.qdmz.dsh.desktop

import androidx.activity.result.contract.ActivityResultContracts
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

/** 文件选择 / 保存对话框（AWT FileDialog，跟随系统外观）。回调在界面线程。 */
object DeskFiles {
    /** 主窗口（对话框的父窗口），由 Main 设置。 */
    @Volatile var owner: Frame? = null
    @Volatile private var lastDir: String? = System.getProperty("user.home")

    class Filter(val exts: Set<String>) { fun accept(name: String) = exts.isEmpty() || exts.any { name.lowercase().endsWith(".$it") } }

    private val imageExts = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
    private val videoExts = setOf("mp4", "mov", "webm", "mkv", "avi")

    fun filterFor(vararg mimes: String): Filter {
        val ex = mutableSetOf<String>()
        for (m in mimes) when {
            m.startsWith("image/") -> ex += imageExts
            m.startsWith("video/") -> ex += videoExts
            m == "application/json" -> ex += "json"
            m == "application/zip" || m == "application/x-zip-compressed" -> ex += "zip"
            m == "*/*" || m.isBlank() -> return Filter(emptySet())
        }
        return Filter(ex)
    }

    fun mediaFilter(t: ActivityResultContracts.PickVisualMedia.VisualMediaType): Filter = when (t) {
        ActivityResultContracts.PickVisualMedia.ImageOnly -> Filter(imageExts)
        ActivityResultContracts.PickVisualMedia.VideoOnly -> Filter(videoExts)
        else -> Filter(imageExts + videoExts)
    }

    private fun ui(block: () -> Unit) = if (SwingUtilities.isEventDispatchThread()) SwingUtilities.invokeLater(block) else SwingUtilities.invokeLater(block)

    fun openOne(filter: Filter, cb: (File?) -> Unit) = ui {
        val d = FileDialog(owner, com.qdmz.dsh.ui.L.t("选择文件", "Choose file"), FileDialog.LOAD)
        d.directory = lastDir
        if (filter.exts.isNotEmpty()) d.setFilenameFilter { _, n -> filter.accept(n) }
        d.isVisible = true
        val f = d.files.firstOrNull()
        if (f != null) lastDir = f.parent
        cb(f)
    }

    fun openMany(filter: Filter, cb: (List<File>) -> Unit) = ui {
        val d = FileDialog(owner, com.qdmz.dsh.ui.L.t("选择文件", "Choose files"), FileDialog.LOAD)
        d.directory = lastDir
        d.isMultipleMode = true
        if (filter.exts.isNotEmpty()) d.setFilenameFilter { _, n -> filter.accept(n) }
        d.isVisible = true
        val fs = d.files.toList()
        fs.firstOrNull()?.let { lastDir = it.parent }
        cb(fs)
    }

    fun save(suggested: String, cb: (File?) -> Unit) = ui {
        val d = FileDialog(owner, com.qdmz.dsh.ui.L.t("保存到", "Save as"), FileDialog.SAVE)
        d.directory = lastDir
        d.file = suggested
        d.isVisible = true
        val f = d.files.firstOrNull()
        if (f != null) lastDir = f.parent
        cb(f)
    }

    fun openDir(cb: (File?) -> Unit) = ui {
        val c = JFileChooser(lastDir)
        c.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        val r = c.showOpenDialog(owner)
        cb(if (r == JFileChooser.APPROVE_OPTION) c.selectedFile else null)
    }
}
