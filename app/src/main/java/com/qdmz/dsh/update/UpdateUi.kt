package com.qdmz.dsh.update


import com.qdmz.dsh.ui.L
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.BuildConfig
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.components.MarkdownText
import com.qdmz.dsh.ui.components.formatBytes
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** 全局「发现新版本」状态：启动时静默检查写这里，Root 据此弹窗 / 首页显示横幅。 */
object UpdateState {
    val available = MutableStateFlow<AppUpdater.Release?>(null)
    val showDialog = MutableStateFlow(false)

    /** 启动时：开关开着、距上次检查超过一天才查；查到新版且没被「跳过」就弹窗。 */
    suspend fun silentCheck() {
        val st = AppState.store
        if (!st.autoUpdateCheck) return
        if (System.currentTimeMillis() - st.lastUpdateCheck < 24L * 3600 * 1000) return
        try {
            val r = AppUpdater.fetchLatest(st.updateMirror.ifBlank { null })
            st.lastUpdateCheck = System.currentTimeMillis()
            if (r.isNewer) {
                available.value = r
                if (st.skippedVersion != r.tag) showDialog.value = true
            }
        } catch (_: Exception) { /* 静默检查失败不打扰 */ }
    }
}

/** 新版本对话框：更新说明（Markdown 渲染）→ 下载进度 → 校验 → 系统安装器。 */
@Composable
fun UpdateDialog(r: AppUpdater.Release, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var via by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val f = file
        if (f != null && AppUpdater.canInstall(ctx)) AppUpdater.install(ctx, f)
        else if (f != null) toast(ctx, L.t("没有授予「安装未知应用」权限，无法安装", "\"Install unknown apps\" permission not granted; can't install"))
    }
    fun installNow(f: File) {
        if (AppUpdater.canInstall(ctx)) AppUpdater.install(ctx, f)
        else { toast(ctx, L.t("请允许 DSH 移动端「安装未知应用」，返回后自动继续", "Allow DSH Mobile to \"install unknown apps\"; it continues automatically when you return")); permLauncher.launch(AppUpdater.unknownSourcesIntent(ctx)) }
    }
    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        icon = { Icon(Icons.Default.SystemUpdate, null) },
        title = { Text(L.t("发现新版本 ${r.tag}", "New version ${r.tag}")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(L.t("当前 v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）→ ${r.versionName}", "Current v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) → ${r.versionName}") + if (r.apkSize > 0) " · ${formatBytes(r.apkSize)}" else "",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (r.notes.isNotBlank()) MarkdownText(r.notes) else Text(L.t("这一版没有附带更新说明。", "This version has no release notes."))
                progress?.let { (d, t) ->
                    Spacer(Modifier.height(12.dp))
                    if (t > 0) LinearProgressIndicator(progress = { (d.toFloat() / t).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("${formatBytes(d)}" + (if (t > 0) " / ${formatBytes(t)}" else "") + " · $via", style = MaterialTheme.typography.labelSmall)
                }
                if (file != null) Text(L.t("已下载并校验通过（大小", "Downloaded and verified (size ") + (if (r.sha256 != null || r.sha256Url != null) " + SHA-256" else "") + L.t("）", ")"), color = com.qdmz.dsh.ui.theme.DshColors.add, style = MaterialTheme.typography.labelMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            val f = file
            if (f != null) Button(onClick = { installNow(f) }) { Text(L.t("安装", "Install")) }
            else Button(enabled = !downloading, onClick = {
                downloading = true; error = null
                scope.launch {
                    try {
                        file = AppUpdater.download(ctx, r, AppState.store.updateMirror.ifBlank { null }) { d, t, v -> progress = d to t; via = v }
                        file?.let { installNow(it) }
                    } catch (e: Exception) { error = e.message }
                    downloading = false
                }
            }) { Text(if (downloading) L.t("下载中…", "Downloading…") else L.t("下载并安装", "Download & install")) }
        },
        dismissButton = {
            Row {
                if (!downloading) TextButton(onClick = { AppState.store.skippedVersion = r.tag; onDismiss() }) { Text(L.t("跳过此版", "Skip this version")) }
                TextButton(onClick = onDismiss, enabled = !downloading) { Text(L.t("以后", "Later")) }
            }
        },
    )
}
