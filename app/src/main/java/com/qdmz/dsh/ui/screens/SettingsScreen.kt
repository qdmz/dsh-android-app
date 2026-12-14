package com.qdmz.dsh.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.BuildConfig
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.Notifier
import com.qdmz.dsh.notify.WatchService
import com.qdmz.dsh.ui.DrawerButton
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val theme by AppState.theme.collectAsState()
    var notify by remember { mutableStateOf(AppState.store.notifyEnabled) }
    var bg by remember { mutableStateOf(AppState.store.backgroundService) }
    var themeDialog by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast(ctx, "未授予通知权限，提醒将无法显示")
    }
    fun ensurePermission() { if (Build.VERSION.SDK_INT >= 33 && !Notifier.canPost(ctx)) perm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    ScreenScaffold("App 设置", navigationIcon = { DrawerButton() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionHeader("外观")
            ListItem(modifier = Modifier.clickable { themeDialog = true }, leadingContent = { Icon(Icons.Default.Palette, null) },
                headlineContent = { Text("主题") }, supportingContent = { Text(themeLabel(theme)) })
            SectionHeader("通知")
            ListItem(leadingContent = { Icon(Icons.Default.Notifications, null) }, headlineContent = { Text("审批 / 提问 / 完成提醒") },
                supportingContent = { Text("会话需要你处理或跑完时弹本地通知（App 进程在运行时）") },
                trailingContent = { Switch(notify, { notify = it; AppState.store.notifyEnabled = it; if (it) ensurePermission() }) })
            ListItem(leadingContent = { Icon(Icons.Default.SyncAlt, null) }, headlineContent = { Text("后台保持连接") },
                supportingContent = { Text("用前台服务常驻，退到后台也能收到提醒（会多耗一些电）。契约只支持 APNs 远程推送，Android 没有 FCM 通道，所以 App 被系统杀掉后收不到提醒。") },
                trailingContent = { Switch(bg, { on ->
                    bg = on; AppState.store.backgroundService = on
                    if (on) { ensurePermission(); WatchService.start(ctx) } else WatchService.stop(ctx)
                }) })
            SectionHeader("安全")
            ListItem(modifier = Modifier.clickable { Nav.push(Route.SelfTest) }, leadingContent = { Icon(Icons.Default.VerifiedUser, null) },
                headlineContent = { Text("加密协议自检") }, supportingContent = { Text("与宿主测试向量逐字节比对") })
            ListItem(leadingContent = { Icon(Icons.Default.Key, null) }, headlineContent = { Text("本机设备密钥 ID") },
                supportingContent = { Text(AppState.store.identity().keyId + "（设备主密钥与凭据保存在 Android Keystore 加密存储中）") })
            ListItem(modifier = Modifier.clickable { Nav.push(Route.Devices) }, leadingContent = { Icon(Icons.Default.Devices, null) },
                headlineContent = { Text("连接线路、已配对设备、解除配对") })
            SectionHeader("关于")
            ListItem(leadingContent = { Icon(Icons.Default.Info, null) }, headlineContent = { Text("DSH 移动端 v${BuildConfig.VERSION_NAME}") },
                supportingContent = { Text("DeepSeek Harness 的 Android 原生客户端，对接 dsh-mobile-plugin 协议 v2。AI 生成的内容均带「AI 生成」标识，请自行甄别。") })
        }
    }
    if (themeDialog) ChoiceDialog("主题", listOf("system", "light", "dark", "dynamic").map { it to themeLabel(it) }, theme, { themeDialog = false }) { AppState.setTheme(it) }
}

private fun themeLabel(t: String) = when (t) { "light" -> "浅色"; "dark" -> "深色"; "dynamic" -> "跟随壁纸取色（Android 12+）"; else -> "跟随系统" }

@Composable
fun StatsScreen() {
    val api = AppState.api ?: return
    val loader = rememberLoader { api.statsOverview() }
    ScreenScaffold("用量统计", navigationIcon = { DrawerButton() }, actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, "刷新") } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { d ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) { JsonTree(d, startExpanded = true) }
        }
    }
}
