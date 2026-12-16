package com.qdmz.dsh.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.qdmz.dsh.core.DeviceIdentity
import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.core.HostSession
import kotlinx.serialization.builtins.ListSerializer

/**
 * 本地存储：设备身份与宿主凭据（T1、deviceKey）放 EncryptedSharedPreferences（Android Keystore 主密钥）；
 * 外观、通知开关等非敏感偏好放普通 SharedPreferences。
 */
class Store(context: Context) {
    private val app = context.applicationContext

    private val secure: SharedPreferences = try {
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            app, "dsh_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        // Keystore 损坏（少数机型刷机后）时清掉重建，宁可重新配对也不明文落盘凭据
        app.deleteSharedPreferences("dsh_secure")
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            app, "dsh_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    val prefs: SharedPreferences = app.getSharedPreferences("dsh_prefs", Context.MODE_PRIVATE)

    fun identity(): DeviceIdentity {
        secure.getString("identity", null)?.let {
            try { return DshJson.decodeFromString(DeviceIdentity.serializer(), it) } catch (_: Exception) {}
        }
        val name = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val id = DeviceIdentity.generate(name)
        secure.edit().putString("identity", DshJson.encodeToString(DeviceIdentity.serializer(), id)).apply()
        return id
    }

    fun hosts(): List<HostSession> = secure.getString("hosts", null)?.let {
        try { DshJson.decodeFromString(ListSerializer(HostSession.serializer()), it) } catch (_: Exception) { null }
    } ?: emptyList()

    fun saveHosts(list: List<HostSession>) {
        secure.edit().putString("hosts", DshJson.encodeToString(ListSerializer(HostSession.serializer()), list)).apply()
    }

    var activeInstance: String?
        get() = prefs.getString("active", null)
        set(v) { prefs.edit().putString("active", v).apply() }

    var theme: String
        get() = prefs.getString("theme", "system") ?: "system"
        set(v) { prefs.edit().putString("theme", v).apply() }

    var notifyEnabled: Boolean
        get() = prefs.getBoolean("notify", true)
        set(v) { prefs.edit().putBoolean("notify", v).apply() }

    var backgroundService: Boolean
        get() = prefs.getBoolean("bgService", false)
        set(v) { prefs.edit().putBoolean("bgService", v).apply() }

    var fontScale: Float
        get() = prefs.getFloat("fontScale", 1f)
        set(v) { prefs.edit().putFloat("fontScale", v).apply() }

    var defaultCwd: String
        get() = prefs.getString("defaultCwd", "") ?: ""
        set(v) { prefs.edit().putString("defaultCwd", v).apply() }

    var commitModel: String
        get() = prefs.getString("commitModel", "") ?: ""
        set(v) { prefs.edit().putString("commitModel", v).apply() }

    /** 启动时静默检查更新（每天至多一次）。 */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean("autoUpdateCheck", true)
        set(v) { prefs.edit().putBoolean("autoUpdateCheck", v).apply() }

    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0)
        set(v) { prefs.edit().putLong("lastUpdateCheck", v).apply() }

    /** 下载线路："" = 自动；"direct"；或镜像前缀。 */
    var updateMirror: String
        get() = prefs.getString("updateMirror", "") ?: ""
        set(v) { prefs.edit().putString("updateMirror", v).apply() }

    var skippedVersion: String
        get() = prefs.getString("skippedVersion", "") ?: ""
        set(v) { prefs.edit().putString("skippedVersion", v).apply() }

    /** 浏览器最近打开的端口（逗号分隔）。 */
    var recentPorts: String
        get() = prefs.getString("recentPorts", "3000,5173,8080") ?: ""
        set(v) { prefs.edit().putString("recentPorts", v).apply() }

    var notifyApproval: Boolean
        get() = prefs.getBoolean("notifyApproval", true)
        set(v) { prefs.edit().putBoolean("notifyApproval", v).apply() }

    var notifyDone: Boolean
        get() = prefs.getBoolean("notifyDone", true)
        set(v) { prefs.edit().putBoolean("notifyDone", v).apply() }

    var notifySubagent: Boolean
        get() = prefs.getBoolean("notifySubagent", true)
        set(v) { prefs.edit().putBoolean("notifySubagent", v).apply() }

    /** 语音识别：auto（优先电脑上的 DSH 识别，不可用时用手机）/ host / phone。 */
    var voiceMode: String
        get() = prefs.getString("voiceMode", "auto") ?: "auto"
        set(v) { prefs.edit().putString("voiceMode", v).apply() }
}
