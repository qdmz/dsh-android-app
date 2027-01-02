package com.qdmz.dsh.desktop

import android.content.DesktopContext
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.DeskBack
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.LocalVault
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.ui.DshRoot
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.theme.DshTheme
import kotlinx.coroutines.delay
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File

// 弹窗 / 下拉菜单 / 对话框用独立的顶层窗口绘制（0.5.0）：内嵌浏览器（JCEF，重量级组件）和终端（Swing）所在页面上，
// 默认的同画布图层会被它们盖住。要回到旧行为可设环境变量 DSH_LAYERS=COMPONENT。
internal fun configureLayers() {
    if (System.getProperty("compose.layers.type") == null)
        System.setProperty("compose.layers.type", System.getenv("DSH_LAYERS")?.uppercase()?.takeIf { it == "COMPONENT" || it == "WINDOW" } ?: "WINDOW")
}

fun main(args: Array<String>) {
    configureLayers()
    if (args.firstOrNull() == "--self-test") kotlin.system.exitProcess(DeskSelfTest.run(args.getOrNull(1)?.let(::File)))
    if (SingleInstance.forwardToRunning(args)) return
    SingleInstance.listen { msg ->
        if (msg.startsWith("dshpair://")) AppState.pendingPairText.value = msg
        DeskTray.bringToFront.value++
    }
    AppState.init(DesktopContext)
    LocalVault.init(DesktopContext)
    L.init(DesktopContext)
    // 命令行 / 系统「打开方式」传入 dshpair:// 邀请
    args.firstOrNull { it.trim().startsWith("dshpair://") }?.let { AppState.pendingPairText.value = it.trim() }
    AppState.appInForeground = true
    HostWatcher.start(DesktopContext)

    application {
        var visible by remember { mutableStateOf(true) }
        val windowState = rememberWindowState(width = 1280.dp, height = 840.dp, position = WindowPosition(Alignment.Center))
        val trayState = rememberTrayState()
        DeskTray.state = trayState
        val tip by DeskTray.tooltip.collectAsState()
        val trayRecent by DeskTray.recent.collectAsState()
        val front by DeskTray.bringToFront.collectAsState()
        LaunchedEffect(Unit) { while (true) { DeskTray.refreshTooltip(); delay(5000) } }

        fun show() {
            visible = true
            windowState.isMinimized = false
            DeskTray.lastSessionId?.let { Nav.openSessionFromNotification(it); DeskTray.lastSessionId = null }
        }

        if (DeskTray.supported) Tray(
            icon = painterResource("dsh-tray.png"),
            state = trayState,
            tooltip = tip,
            onAction = { show() },
            menu = {
                Item(L.t("打开 DSH", "Open DSH"), onClick = { show() })
                // 最近会话（待处理 / 运行中优先），点开直接进对话——代替安卓桌面小组件的会话行
                if (trayRecent.isNotEmpty()) Separator()
                trayRecent.forEach { (id, label) -> Item(label, onClick = { DeskTray.lastSessionId = id; show() }) }
                if (trayRecent.isNotEmpty()) Separator()
                Item(L.t("退出", "Quit"), onClick = { HostWatcher.stop(); exitApplication() })
            },
        )

        Window(
            onCloseRequest = {
                // 「后台保持连接」开着且有托盘：关窗只是隐藏到托盘，事件流继续跑、来事弹通知
                if (AppState.store.backgroundService && DeskTray.supported) { visible = false; AppState.appInForeground = false }
                else { HostWatcher.stop(); exitApplication() }
            },
            visible = visible,
            state = windowState,
            title = L.t("DSH 桌面版", "DSH Desktop"),
            icon = painterResource("dsh.png"),
            onPreviewKeyEvent = { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) DeskBack.dispatch()
                else if (e.type == KeyEventType.KeyDown && e.isAltPressed && e.key == Key.DirectionLeft) DeskBack.dispatch()
                else false
            },
        ) {
            LaunchedEffect(front) { if (front > 0) { visible = true; windowState.isMinimized = false; AppState.appInForeground = true; window.toFront(); window.requestFocus() } }
            DisposableEffect(window) {
                DeskFiles.owner = window
                window.minimumSize = java.awt.Dimension(720, 520)
                val focus = object : java.awt.event.WindowAdapter() {
                    override fun windowActivated(e: java.awt.event.WindowEvent?) { AppState.appInForeground = true }
                    override fun windowDeactivated(e: java.awt.event.WindowEvent?) { AppState.appInForeground = false }
                }
                window.addWindowListener(focus)
                // 鼠标侧键「后退」
                val mouse = java.awt.AWTEvent.MOUSE_EVENT_MASK
                val back = java.awt.event.AWTEventListener { ev ->
                    if (ev is java.awt.event.MouseEvent && ev.id == java.awt.event.MouseEvent.MOUSE_RELEASED && ev.button == 4) javax.swing.SwingUtilities.invokeLater { DeskBack.dispatch() }
                }
                java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(back, mouse)
                // 拖放：图片里有配对码就配对；其它文件交给「拖入的内容」对话框（发到新对话 / 上传工作区）
                window.contentPane.dropTarget = object : DropTarget() {
                    override fun drop(ev: DropTargetDropEvent) {
                        try {
                            ev.acceptDrop(DnDConstants.ACTION_COPY)
                            @Suppress("UNCHECKED_CAST")
                            val files = ev.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File> ?: return
                            handleDrop(files)
                            ev.dropComplete(true)
                        } catch (_: Exception) {
                            try {
                                val text = ev.transferable.getTransferData(DataFlavor.stringFlavor) as? String
                                if (!text.isNullOrBlank()) handleDropText(text)
                            } catch (_: Exception) {}
                        }
                    }
                }
                onDispose {
                    window.removeWindowListener(focus)
                    java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(back)
                }
            }
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cfg = Configuration(maxWidth.value.toInt(), maxHeight.value.toInt())
                CompositionLocalProvider(LocalConfiguration provides cfg) {
                    DshRoot()
                    ToastHost()
                }
            }
        }
    }
}

private fun handleDropText(text: String) {
    val t = text.trim()
    if (t.startsWith("dshpair://")) AppState.pendingPairText.value = t
    else AppState.pendingShare.value = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, t)
}

private fun handleDrop(files: List<File>) {
    val f = files.firstOrNull { it.isFile } ?: return
    val isImage = f.name.lowercase().let { n -> listOf(".png", ".jpg", ".jpeg", ".bmp", ".gif", ".webp").any { n.endsWith(it) } }
    if (isImage) {
        val qr = DeskQr.decodeFile(f)
        if (qr != null && qr.trim().startsWith("dshpair://")) { AppState.pendingPairText.value = qr.trim(); return }
    }
    if (AppState.host.value == null) { DeskShell.toast(L.t("先完成配对，再拖入文件", "Pair first, then drop files")); return }
    AppState.pendingShare.value = Intent(Intent.ACTION_SEND).also {
        it.setType(if (isImage) "image/*" else "application/octet-stream")
        it.extras[Intent.EXTRA_STREAM] = Uri.fromFile(f)
    }
}

/** 共享源码里的 Toast 在桌面上显示为窗口底部提示条。 */
@Composable
private fun BoxScope.ToastHost() {
    val host = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        DeskShell.toasts.collect { msg ->
            host.currentSnackbarData?.dismiss()
            host.showSnackbar(msg, withDismissAction = true, duration = SnackbarDuration.Short)
        }
    }
    val theme by AppState.theme.collectAsState()
    DshTheme(theme, false) {
        SnackbarHost(host, Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 640.dp))
    }
}
