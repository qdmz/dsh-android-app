package com.qdmz.dsh.ui.components

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.data.LocalVault
import com.qdmz.dsh.desktop.DeskPaths
import com.qdmz.dsh.desktop.DeskPrefs
import com.qdmz.dsh.ui.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 桌面版「验证身份」（v0.3.0 起真正验证，不再只是确认框）。签名与安卓 DeviceAuth 一致，凭据页等共享代码直接用。
 *
 * 顺序：
 *  1. Windows 且开了「使用 Windows Hello」：经 PowerShell 调 WinRT UserConsentVerifier（指纹 / 人脸 / PIN），
 *     通过即放行；设备不支持、未设置或出错时落到第 2 步。
 *  2. 桌面版保护密码（PBKDF2-SHA256 21 万次 + 16 字节盐，存在 AES-256-GCM 加密的偏好文件里）：
 *     输错 5 次锁 30 秒。还没设置时提示设置（与安卓「没设锁屏就提示去设置后放行」一致，也可以这次先跳过）。
 *     忘记密码：重置会同时清掉本机保存的凭据（「只存本机」那份），服务器上的不受影响。
 */
class DeviceAuth internal constructor(private val ctx: Context) {
    fun require(reason: String, onFail: (String) -> Unit = { toast(ctx, it) }, onOk: () -> Unit) {
        DeskAuthPrompt.pending.value = DeskAuthPrompt.Req(reason, onOk, { onFail(L.t("已取消", "Cancelled")) }, this)
    }
}

/** 保护密码的存取与校验（纯逻辑，单元测试覆盖）。 */
object DeskAuthStore {
    private const val ITER = 210_000
    private var prefsOverride: DeskPrefs? = null
    private val prefs: DeskPrefs by lazy { prefsOverride ?: DeskPrefs(File(DeskPaths.sub("prefs"), "dsh_auth.enc"), true) }
    private var fails = 0
    private var lockedUntil = 0L

    /** 测试用：换一个偏好文件。 */
    internal fun useFile(f: File) { prefsOverride = DeskPrefs(f, true); fails = 0; lockedUntil = 0 }
    private fun p(): DeskPrefs = prefsOverride ?: prefs

    val hasPin: Boolean get() = !p().getString("pinHash", null).isNullOrBlank()
    var useHello: Boolean
        get() = p().getBoolean("useHello", true)
        set(v) { p().edit().putBoolean("useHello", v).apply() }

    private fun hash(pin: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256)).encoded

    fun setPin(pin: String) {
        require(pin.length >= 4) { "too short" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val b = Base64.getEncoder()
        p().edit().putString("pinSalt", b.encodeToString(salt)).putInt("pinIter", ITER).putString("pinHash", b.encodeToString(hash(pin, salt, ITER))).apply()
        fails = 0; lockedUntil = 0
    }

    /** 剩余锁定毫秒（0 = 没锁）。 */
    fun lockedMs(now: Long = System.currentTimeMillis()): Long = (lockedUntil - now).coerceAtLeast(0)

    fun check(pin: String, now: Long = System.currentTimeMillis()): Boolean {
        if (lockedMs(now) > 0) return false
        val d = Base64.getDecoder()
        val salt = p().getString("pinSalt", null)?.let { d.decode(it) } ?: return false
        val want = p().getString("pinHash", null)?.let { d.decode(it) } ?: return false
        val ok = MessageDigest.isEqual(hash(pin, salt, p().getInt("pinIter", ITER)), want)
        if (ok) { fails = 0; return true }
        if (++fails >= 5) { lockedUntil = now + 30_000; fails = 0 }
        return false
    }

    /** 忘记密码：清掉密码（调用方负责同时清本机凭据）。 */
    fun clearPin() { p().edit().remove("pinHash").remove("pinSalt").remove("pinIter").apply(); fails = 0; lockedUntil = 0 }
}

/** Windows Hello（WinRT UserConsentVerifier），经 powershell.exe 调用；非 Windows 直接返回 Unavailable。 */
object WindowsHello {
    enum class Result { Verified, Unavailable, Canceled, Failed }

    private val script = """
${'$'}ErrorActionPreference = 'Stop'
try {
  Add-Type -AssemblyName System.Runtime.WindowsRuntime
  ${'$'}asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
  function Await(${'$'}op, [Type]${'$'}t) { ${'$'}task = ${'$'}asTask.MakeGenericMethod(${'$'}t).Invoke(${'$'}null, @(${'$'}op)); [void]${'$'}task.Wait(-1); ${'$'}task.Result }
  [void][Windows.Security.Credentials.UI.UserConsentVerifier, Windows.Security.Credentials.UI, ContentType = WindowsRuntime]
  ${'$'}a = Await ([Windows.Security.Credentials.UI.UserConsentVerifier]::CheckAvailabilityAsync()) ([Windows.Security.Credentials.UI.UserConsentVerifierAvailability])
  if ("${'$'}a" -ne 'Available') { Write-Output "AVAIL:${'$'}a"; exit 0 }
  ${'$'}r = Await ([Windows.Security.Credentials.UI.UserConsentVerifier]::RequestVerificationAsync(${'$'}env:DSH_AUTH_REASON)) ([Windows.Security.Credentials.UI.UserConsentVerificationResult])
  Write-Output "RESULT:${'$'}r"
} catch { Write-Output ("ERROR:" + ${'$'}_.Exception.Message) }
""".trimIndent()

    /** 阻塞调用（放 IO 线程），最多等 2 分钟。 */
    fun verify(reason: String): Pair<Result, String> {
        if (!DeskPaths.isWindows) return Result.Unavailable to "not-windows"
        return try {
            val enc = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
            val pb = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", enc).redirectErrorStream(true)
            pb.environment()["DSH_AUTH_REASON"] = reason.take(200)
            val proc = pb.start()
            proc.outputStream.close()
            if (!proc.waitFor(120, TimeUnit.SECONDS)) { proc.destroyForcibly(); return Result.Failed to "timeout" }
            val out = proc.inputStream.bufferedReader().readText()
            parse(out)
        } catch (e: Exception) { Result.Unavailable to (e.message ?: e.javaClass.simpleName) }
    }

    fun parse(out: String): Pair<Result, String> {
        val line = out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("RESULT:") || it.startsWith("AVAIL:") || it.startsWith("ERROR:") } ?: return Result.Unavailable to out.take(200)
        val v = line.substringAfter(':')
        return when {
            line.startsWith("RESULT:") && v == "Verified" -> Result.Verified to v
            line.startsWith("RESULT:") && v == "Canceled" -> Result.Canceled to v
            line.startsWith("RESULT:") -> Result.Failed to v
            else -> Result.Unavailable to v
        }
    }
}

object DeskAuthPrompt {
    class Req(val reason: String, val ok: () -> Unit, val cancel: () -> Unit, val owner: Any? = null)
    val pending = MutableStateFlow<Req?>(null)

    @Composable
    fun Host() {
        val r by pending.collectAsState()
        val req = r ?: return
        key(req) { AuthDialog(req) }
    }

    private enum class Step { Hello, Pin, SetPin, Forgot }

    @Composable
    private fun AuthDialog(req: Req) {
        fun done(ok: Boolean) { if (pending.value === req) pending.value = null; if (ok) req.ok() else req.cancel() }
        var step by remember { mutableStateOf(if (DeskPaths.isWindows && DeskAuthStore.useHello) Step.Hello else if (DeskAuthStore.hasPin) Step.Pin else Step.SetPin) }
        var helloNote by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var pin2 by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }

        if (step == Step.Hello) LaunchedEffect(Unit) {
            val (res, detail) = withContext(Dispatchers.IO) { WindowsHello.verify(req.reason) }
            when (res) {
                WindowsHello.Result.Verified -> done(true)
                WindowsHello.Result.Canceled -> done(false)
                else -> {
                    helloNote = if (res == WindowsHello.Result.Unavailable) L.t("这台电脑没有可用的 Windows Hello（$detail），改用保护密码。", "Windows Hello isn't available on this PC ($detail); using the protection password.")
                        else L.t("Windows Hello 没有通过（$detail），改用保护密码。", "Windows Hello didn't verify ($detail); using the protection password.")
                    step = if (DeskAuthStore.hasPin) Step.Pin else Step.SetPin
                }
            }
        }

        AlertDialog(
            onDismissRequest = { done(false) },
            title = { Text(when (step) {
                Step.Hello -> L.t("正在等待 Windows Hello…", "Waiting for Windows Hello…")
                Step.Pin -> L.t("验证身份", "Verify it's you")
                Step.SetPin -> L.t("设置桌面版保护密码", "Set a protection password")
                Step.Forgot -> L.t("重置保护密码", "Reset the protection password")
            }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(req.reason, style = MaterialTheme.typography.bodyMedium)
                    if (helloNote.isNotBlank()) Text(helloNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (step) {
                        Step.Hello -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(L.t("请在弹出的 Windows 安全窗口里验证（指纹 / 人脸 / PIN）。如果没看到，可能在本窗口后面。", "Verify in the Windows Security prompt (fingerprint / face / PIN). It may be behind this window."), style = MaterialTheme.typography.bodySmall) }
                        Step.Pin -> {
                            OutlinedTextField(pin, { pin = it; err = "" }, singleLine = true, label = { Text(L.t("保护密码", "Protection password")) }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = { step = Step.Forgot; err = "" }, contentPadding = PaddingValues(0.dp)) { Text(L.t("忘记密码？", "Forgot it?")) }
                        }
                        Step.SetPin -> {
                            Text(L.t("查看凭据等敏感操作前要先验证身份。电脑没有统一的生物识别接口，请设一个桌面版专用的保护密码（至少 4 位，只存在本机，加密保存）。",
                                "Sensitive actions such as viewing credentials need verification. Set a desktop-only protection password (at least 4 characters, kept encrypted on this computer)."), style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(pin, { pin = it; err = "" }, singleLine = true, label = { Text(L.t("新密码", "New password")) }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(pin2, { pin2 = it; err = "" }, singleLine = true, label = { Text(L.t("再输一次", "Repeat")) }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        }
                        Step.Forgot -> Text(L.t("重置会清除保护密码，同时删除这台电脑上保存的凭据（「只存本机」/「两者并存」的本机副本）；服务器扩展包里的凭据不受影响。之后重新设置密码即可。",
                            "Resetting removes the protection password and deletes the credentials stored on this computer (the local copies of \"this device only\" / \"both\"); credentials in the server companion are not affected. Then set a new password."), style = MaterialTheme.typography.bodySmall)
                    }
                    if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                when (step) {
                    Step.Hello -> {}
                    Step.Pin -> TextButton(onClick = {
                        val locked = DeskAuthStore.lockedMs()
                        when {
                            locked > 0 -> err = L.t("输错次数太多，请 ${locked / 1000 + 1} 秒后再试", "Too many attempts; try again in ${locked / 1000 + 1}s")
                            DeskAuthStore.check(pin) -> done(true)
                            else -> { pin = ""; err = DeskAuthStore.lockedMs().let { if (it > 0) L.t("输错 5 次，锁定 30 秒", "5 wrong attempts; locked for 30s") else L.t("密码不对", "Wrong password") } }
                        }
                    }) { Text(L.t("验证", "Verify")) }
                    Step.SetPin -> TextButton(onClick = {
                        when {
                            pin.length < 4 -> err = L.t("至少 4 位", "At least 4 characters")
                            pin != pin2 -> err = L.t("两次输入不一致", "The two entries don't match")
                            else -> { DeskAuthStore.setPin(pin); done(true) }
                        }
                    }) { Text(L.t("设置并继续", "Set and continue")) }
                    Step.Forgot -> TextButton(onClick = {
                        LocalVault.creds.value.forEach { LocalVault.remove(it.id) }
                        DeskAuthStore.clearPin(); pin = ""; pin2 = ""; step = Step.SetPin
                    }) { Text(L.t("重置并删除本机凭据", "Reset and delete local credentials"), color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = {
                Row {
                    if (step == Step.Hello) TextButton(onClick = { step = if (DeskAuthStore.hasPin) Step.Pin else Step.SetPin }) { Text(L.t("改用保护密码", "Use password instead")) }
                    if (step == Step.SetPin) TextButton(onClick = { done(true) }) { Text(L.t("这次先跳过", "Skip this time")) }
                    if (step == Step.Forgot) TextButton(onClick = { step = Step.Pin }) { Text(L.t("返回", "Back")) }
                    TextButton(onClick = { done(false) }) { Text(L.t("取消", "Cancel")) }
                }
            },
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
