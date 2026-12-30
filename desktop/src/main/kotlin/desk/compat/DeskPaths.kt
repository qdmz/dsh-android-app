package com.qdmz.dsh.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

/**
 * 桌面版数据目录：
 * - Windows：%APPDATA%\DSH-Desktop
 * - Linux：$XDG_CONFIG_HOME/dsh-desktop（默认 ~/.config/dsh-desktop）
 * 可用环境变量 DSH_DESKTOP_HOME（或系统属性 dsh.desktop.home）覆盖（测试 / 便携使用）。
 */
object DeskPaths {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    val isMac: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

    /** 上报给宿主的平台名（X-Dsh-Platform / 配对时的 device.platform）。 */
    val platformLabel: String = when { isWindows -> "Windows"; isMac -> "macOS"; else -> "Linux" } + " Desktop"

    val home: File by lazy {
        val override = System.getProperty("dsh.desktop.home") ?: System.getenv("DSH_DESKTOP_HOME")
        val dir = when {
            !override.isNullOrBlank() -> File(override)
            isWindows -> File(System.getenv("APPDATA") ?: (System.getProperty("user.home") + "\\AppData\\Roaming"), "DSH-Desktop")
            isMac -> File(System.getProperty("user.home"), "Library/Application Support/DSH-Desktop")
            else -> File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config"), "dsh-desktop")
        }
        dir.mkdirs()
        restrict(dir, true)
        dir
    }

    fun sub(name: String): File = File(home, name).also { it.mkdirs() }

    /** 下载目录：~/Downloads/DSH（没有 Downloads 时用用户主目录）。 */
    val downloads: File
        get() {
            val h = File(System.getProperty("user.home"))
            val d = File(h, "Downloads").takeIf { it.isDirectory } ?: h
            return File(d, "DSH").also { it.mkdirs() }
        }

    /** 只允许当前用户访问（POSIX 0600 / 0700；Windows 用户目录本身按用户隔离，这里尽力而为）。 */
    fun restrict(f: File, dir: Boolean = f.isDirectory) {
        try {
            val p = f.toPath()
            if (p.fileSystem.supportedFileAttributeViews().contains("posix")) {
                val perms = mutableSetOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
                if (dir) perms += PosixFilePermission.OWNER_EXECUTE
                Files.setPosixFilePermissions(p, perms)
            } else {
                f.setReadable(false, false); f.setReadable(true, true)
                f.setWritable(false, false); f.setWritable(true, true)
            }
        } catch (_: Exception) {}
    }
}
