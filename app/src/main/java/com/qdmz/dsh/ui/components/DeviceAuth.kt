package com.qdmz.dsh.ui.components

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.qdmz.dsh.ui.L

/**
 * 生物识别或设备锁验证。
 *
 * - Android 10+：系统 BiometricPrompt（11+ 用 BIOMETRIC_WEAK|DEVICE_CREDENTIAL；10 用 setDeviceCredentialAllowed）。
 * - Android 8–9，或 BiometricPrompt 抛任何异常（缺权限的 SecurityException、厂商 ROM 不支持组合等）、
 *   或报硬件不可用/未录入/被锁定等错误：回落到 KeyguardManager 的「确认锁屏凭据」（PIN/图案/密码）。
 *   （Android 9 的系统 BiometricPrompt 没有 setDeviceCredentialAllowed，且必须设取消按钮，所以直接走锁屏确认。）
 * - 手机根本没设锁屏：提示去系统设置设锁屏，然后放行（凭据仍有 Keystore 加密，但无法再加一道验证）。
 * 任何情况下都不把原始异常文本直接丢给用户。
 */
class DeviceAuth internal constructor(
    private val ctx: Context,
    private val legacy: (reason: String, onOk: () -> Unit, onFail: (String) -> Unit) -> Unit,
) {
    fun require(reason: String, onFail: (String) -> Unit = { toast(ctx, it) }, onOk: () -> Unit) {
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val secure = try { km?.isDeviceSecure == true } catch (_: Exception) { false }
        if (!secure) {
            toast(ctx, NO_LOCK_MSG())
            onOk(); return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) { legacy(reason, onOk, onFail); return }
        try {
            val b = BiometricPrompt.Builder(ctx).setTitle(L.t("验证身份", "Verify it's you")).setSubtitle(reason)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
            b.build().authenticate(CancellationSignal(), ctx.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { onOk() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    when (errorCode) {
                        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                        13 /* negative button */, BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT ->
                            onFail(L.t("验证已取消", "Verification cancelled"))
                        // 硬件不可用 / 没录指纹人脸 / 锁定 / 厂商错误 / 需安全更新 / 无设备凭据等：改用锁屏密码确认
                        else -> {
                            Log.w("DeviceAuth", "BiometricPrompt error $errorCode: $errString; falling back to device credential")
                            legacy(reason, onOk, onFail)
                        }
                    }
                }
            })
        } catch (t: Throwable) {
            // 例如缺 USE_BIOMETRIC 的 SecurityException、部分 ROM 不认 BIOMETRIC_WEAK|DEVICE_CREDENTIAL 的 IllegalArgumentException
            Log.w("DeviceAuth", "BiometricPrompt unavailable, falling back to device credential", t)
            legacy(reason, onOk, onFail)
        }
    }

    companion object {
        fun NO_LOCK_MSG() = L.t("请先在系统设置里设置锁屏密码/指纹，凭据才能受验证保护（本次先放行）",
            "Please set a screen lock (PIN/password/fingerprint) in system Settings to protect credentials (allowed this time).")
        fun UNAVAILABLE_MSG() = L.t("无法调起系统验证，请确认已在系统设置里设置锁屏密码/指纹后重试",
            "Couldn't start system verification. Make sure a screen lock (PIN/password/fingerprint) is set in Settings, then retry.")
    }
}

@Composable
fun rememberDeviceAuth(): DeviceAuth {
    val ctx = LocalContext.current
    val pending = remember { arrayOfNulls<Pair<() -> Unit, (String) -> Unit>>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val p = pending[0]; pending[0] = null
        if (r.resultCode == Activity.RESULT_OK) p?.first?.invoke() else p?.second?.invoke(L.t("验证已取消", "Verification cancelled"))
    }
    return remember(ctx) {
        DeviceAuth(ctx) { reason, ok, fail ->
            try {
                val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                @Suppress("DEPRECATION") val i = km.createConfirmDeviceCredentialIntent(L.t("验证身份", "Verify it's you"), reason)
                if (i == null) {
                    // 没有安全锁屏
                    toast(ctx, DeviceAuth.NO_LOCK_MSG()); ok()
                } else { pending[0] = ok to fail; launcher.launch(i) }
            } catch (t: Throwable) {
                pending[0] = null
                Log.w("DeviceAuth", "confirm device credential failed", t)
                fail(DeviceAuth.UNAVAILABLE_MSG())
            }
        }
    }
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
