package com.qdmz.dsh.ui.components

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.qdmz.dsh.ui.L

/**
 * 生物识别或设备锁验证（系统 BiometricPrompt；Android 8.x 用 KeyguardManager 的确认锁屏凭据）。
 * 设备没设锁屏时直接放行并提示（无法保护）。返回一个函数：auth(理由) { 成功回调 }。
 */
class DeviceAuth internal constructor(private val ctx: Context, private val legacy: (String, () -> Unit) -> Unit) {
    fun require(reason: String, onFail: (String) -> Unit = { toast(ctx, it) }, onOk: () -> Unit) {
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isDeviceSecure) {
            toast(ctx, L.t("这台手机没有设置锁屏，凭据只能靠系统加密保护，建议设置锁屏", "No screen lock set; credentials are only protected by system encryption. Consider setting a screen lock."))
            onOk(); return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val b = BiometricPrompt.Builder(ctx).setTitle(L.t("验证身份", "Verify it's you")).setSubtitle(reason)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
            try {
                b.build().authenticate(CancellationSignal(), ctx.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { onOk() }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { onFail(errString?.toString() ?: L.t("验证已取消", "Verification cancelled")) }
                })
            } catch (e: Exception) { onFail(e.message ?: "auth error") }
        } else legacy(reason, onOk)
    }
}

@Composable
fun rememberDeviceAuth(): DeviceAuth {
    val ctx = LocalContext.current
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val p = pending[0]; pending[0] = null
        if (r.resultCode == Activity.RESULT_OK) p?.invoke() else toast(ctx, L.t("验证已取消", "Verification cancelled"))
    }
    return remember(ctx) {
        DeviceAuth(ctx) { reason, ok ->
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            @Suppress("DEPRECATION") val i = km.createConfirmDeviceCredentialIntent(L.t("验证身份", "Verify it's you"), reason)
            if (i == null) ok() else { pending[0] = ok; launcher.launch(i) }
        }
    }
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
