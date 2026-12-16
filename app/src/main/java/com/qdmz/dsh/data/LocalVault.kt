package com.qdmz.dsh.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.core.normSite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * 凭据安全卡（手机端）：EncryptedSharedPreferences（Android Keystore AES-256-GCM 主密钥）。
 * - 每条凭据 mode：phone（只存手机）/ server（服务器自用，手机只留元数据）/ both（两边都有）。
 * - 扩展包的管理令牌按宿主 instanceId 存这里。
 * - 本地审计（手机批准/拒绝了哪些请求）只记时间、站点、用途、结果。
 * 秘密从不进日志、诊断复制或通知。
 */
object LocalVault {
    @Serializable
    data class Cred(
        val id: String,
        val site: String,
        val username: String = "",
        val password: String = "",
        val totp: String = "",
        val note: String = "",
        val mode: String = "phone",
        val updatedAt: Long = 0,
        /** 已同步到哪台宿主的扩展包（instanceId），用于服务器端模式。 */
        val hosts: List<String> = emptyList(),
    )

    @Serializable
    data class AuditEntry(val at: Long, val site: String, val purpose: String = "", val result: String, val host: String = "")

    private lateinit var sp: SharedPreferences
    private val _creds = MutableStateFlow<List<Cred>>(emptyList())
    val creds: StateFlow<List<Cred>> = _creds

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        val app = ctx.applicationContext
        fun open(): SharedPreferences {
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return EncryptedSharedPreferences.create(app, "dsh_vault", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }
        sp = try { open() } catch (_: Exception) { app.deleteSharedPreferences("dsh_vault"); open() }
        _creds.value = load()
    }

    private fun load(): List<Cred> = sp.getString("creds", null)?.let {
        try { DshJson.decodeFromString(ListSerializer(Cred.serializer()), it) } catch (_: Exception) { null }
    } ?: emptyList()

    private fun persist(list: List<Cred>) {
        sp.edit().putString("creds", DshJson.encodeToString(ListSerializer(Cred.serializer()), list)).apply()
        _creds.value = list
    }

    fun upsert(c: Cred) {
        val fixed = c.copy(site = normSite(c.site), updatedAt = System.currentTimeMillis())
        persist(_creds.value.filter { it.id != c.id } + fixed)
    }

    fun remove(id: String) = persist(_creds.value.filter { it.id != id })

    /** 给服务器的审批请求找手机上的凭据（站点相等或子域，指定用户名时精确匹配）。 */
    fun findFor(site: String, username: String?): Cred? {
        val s = normSite(site)
        return _creds.value.filter { it.mode != "server" && (it.site == s || s.endsWith("." + it.site)) }
            .sortedByDescending { it.site.length }
            .firstOrNull { username.isNullOrBlank() || it.username == username }
    }

    fun token(instanceId: String): String? = sp.getString("companion_token_$instanceId", null)
    fun setToken(instanceId: String, token: String?) { sp.edit().apply { if (token == null) remove("companion_token_$instanceId") else putString("companion_token_$instanceId", token) }.apply() }

    fun audit(): List<AuditEntry> = sp.getString("audit", null)?.let {
        try { DshJson.decodeFromString(ListSerializer(AuditEntry.serializer()), it) } catch (_: Exception) { null }
    } ?: emptyList()

    fun addAudit(e: AuditEntry) {
        val list = (listOf(e) + audit()).take(300)
        sp.edit().putString("audit", DshJson.encodeToString(ListSerializer(AuditEntry.serializer()), list)).apply()
    }
}
