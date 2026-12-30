package com.qdmz.dsh.ui.components

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.qdmz.dsh.ui.L
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 桌面版「验证身份」：电脑没有统一的生物识别接口，这里用一次确认框代替（登录系统账号本身就是第一道保护；
 * 凭据在本机以 AES-256-GCM 加密存放）。签名与安卓 DeviceAuth 一致，凭据页等共享代码直接用。
 */
class DeviceAuth internal constructor(private val ctx: Context) {
    fun require(reason: String, onFail: (String) -> Unit = { toast(ctx, it) }, onOk: () -> Unit) {
        DeskAuthPrompt.pending.value = DeskAuthPrompt.Req(reason, onOk, { onFail(L.t("已取消", "Cancelled")) }, this)
    }
}

object DeskAuthPrompt {
    class Req(val reason: String, val ok: () -> Unit, val cancel: () -> Unit, val owner: Any? = null)
    val pending = MutableStateFlow<Req?>(null)

    @Composable
    fun Host() {
        val r by pending.collectAsState()
        val req = r ?: return
        AlertDialog(
            onDismissRequest = { pending.value = null; req.cancel() },
            title = { Text(L.t("确认操作", "Confirm")) },
            text = { Text(req.reason + "\n\n" + L.t("桌面版不调用指纹/人脸；请确认是你本人在操作这台电脑。", "The desktop app has no biometric prompt; confirm it's you at this computer.")) },
            confirmButton = { TextButton(onClick = { pending.value = null; req.ok() }) { Text(L.t("确认", "Confirm")) } },
            dismissButton = { TextButton(onClick = { pending.value = null; req.cancel() }) { Text(L.t("取消", "Cancel")) } },
        )
    }
}

@Composable
fun rememberDeviceAuth(): DeviceAuth {
    val ctx = LocalContext.current
    val auth = remember { DeviceAuth(ctx) }
    // 发起验证的页面离开时，撤掉它还没回答的确认框（不回调，页面已不在）
    DisposableEffect(auth) {
        onDispose { if (DeskAuthPrompt.pending.value?.owner === auth) DeskAuthPrompt.pending.value = null }
    }
    return auth
}
