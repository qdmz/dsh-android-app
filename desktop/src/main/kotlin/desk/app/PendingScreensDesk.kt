package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.EmptyBox

/** 桌面版暂未提供的页面（依赖安卓 WebView 等，后续版本用桌面方式重做）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskPendingScreen(title: String, why: String) {
    Scaffold(topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { DrawerButton() }) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
            EmptyBox(why, Icons.Default.Construction, L.t("桌面版后续版本提供", "Coming in a later desktop version"))
        }
    }
}

@Composable fun BrowserScreen() = DeskPendingScreen(L.t("内置浏览器", "Browser"), L.t("桌面版将改为：经加密通道把电脑端口映射到本机，再用系统浏览器打开。", "Desktop will map host ports through the encrypted tunnel and open them in your system browser."))
@Composable fun ServerBrowserScreen() = DeskPendingScreen(L.t("服务器浏览器", "Server browser"), L.t("桌面版将用系统浏览器打开服务器浏览器查看页。", "Desktop will open the server-browser viewer in your system browser."))
@Composable fun TerminalScreen() = DeskPendingScreen(L.t("终端", "Terminal"), L.t("桌面版将用系统浏览器打开扩展包终端页。", "Desktop will open the companion terminal in your system browser."))
@Composable fun ExtensionsScreen() = DeskPendingScreen(L.t("扩展页", "Extensions"), L.t("扩展页宿主需要内嵌网页，桌面版后续提供。", "Extension pages need an embedded web view; coming later."))
@Composable fun ExtensionPageScreen(r: Route.ExtensionPage) = ExtensionsScreen()
@Composable fun LocalFilesScreen() = DeskPendingScreen(L.t("本地文件", "Local files"), L.t("桌面版将直接浏览本机目录并上传到宿主。", "Desktop will browse local folders directly and upload to the host."))
@Composable fun LocalCodeScreen() = DeskPendingScreen(L.t("本地代码", "Local code"), L.t("桌面版将在本机目录里全文搜索。", "Desktop will search local folders."))
