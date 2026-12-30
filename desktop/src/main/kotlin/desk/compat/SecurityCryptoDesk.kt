package androidx.security.crypto

import android.content.Context
import android.content.SharedPreferences

/** 桌面版加密偏好：AES-256-GCM 整文件加密，密钥 secure.key（0600）。 */
class MasterKey private constructor() {
    enum class KeyScheme { AES256_GCM }
    class Builder(ctx: Context) {
        fun setKeyScheme(s: KeyScheme): Builder = this
        fun build(): MasterKey = MasterKey()
    }
}

object EncryptedSharedPreferences {
    enum class PrefKeyEncryptionScheme { AES256_SIV }
    enum class PrefValueEncryptionScheme { AES256_GCM }
    fun create(ctx: Context, name: String, key: MasterKey, k: PrefKeyEncryptionScheme, v: PrefValueEncryptionScheme): SharedPreferences =
        Context.prefsFor(name, true)
}
