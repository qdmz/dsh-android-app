package com.qdmz.dsh.desktop

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 桌面版 SharedPreferences：一个 JSON 文件一份偏好。
 * encrypted = true 时整份内容用 AES-256-GCM 加密落盘，密钥在数据目录 secure.key（0600，首次生成随机 32 字节）。
 * 写入用「临时文件 + 原子改名」，避免半截文件。
 */
class DeskPrefs(private val file: File, private val encrypted: Boolean) : SharedPreferences {
    private val lock = Any()
    private val map: MutableMap<String, Any?> = LinkedHashMap(load())
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    private fun load(): Map<String, Any?> {
        if (!file.exists()) return emptyMap()
        return try {
            val raw = file.readBytes()
            val text = if (encrypted) DeskCrypto.open(raw).decodeToString() else raw.decodeToString()
            val obj = Json.parseToJsonElement(text) as JsonObject
            obj.mapValues { (_, v) -> decode(v) }
        } catch (e: Exception) {
            System.err.println("[dsh] 偏好文件读不出（${file.name}）：${e.javaClass.simpleName}；按空处理")
            emptyMap()
        }
    }

    private fun decode(v: JsonElement): Any? {
        if (v !is JsonObject) return null
        val t = v["t"]?.jsonPrimitive?.contentOrNull
        val p = v["v"]?.jsonPrimitive ?: return null
        return when (t) {
            "s" -> p.contentOrNull
            "b" -> p.booleanOrNull
            "i" -> p.contentOrNull?.toIntOrNull()
            "l" -> p.contentOrNull?.toLongOrNull()
            "f" -> p.contentOrNull?.toFloatOrNull()
            "set" -> p.contentOrNull?.let { s -> Json.decodeFromString<List<String>>(s).toSet() }
            else -> null
        }
    }

    private fun encode(v: Any?): JsonElement = when (v) {
        is String -> JsonObject(mapOf("t" to JsonPrimitive("s"), "v" to JsonPrimitive(v)))
        is Boolean -> JsonObject(mapOf("t" to JsonPrimitive("b"), "v" to JsonPrimitive(v)))
        is Int -> JsonObject(mapOf("t" to JsonPrimitive("i"), "v" to JsonPrimitive(v.toString())))
        is Long -> JsonObject(mapOf("t" to JsonPrimitive("l"), "v" to JsonPrimitive(v.toString())))
        is Float -> JsonObject(mapOf("t" to JsonPrimitive("f"), "v" to JsonPrimitive(v.toString())))
        is Set<*> -> JsonObject(mapOf("t" to JsonPrimitive("set"), "v" to JsonPrimitive(kotlinx.serialization.json.JsonArray(v.map { JsonPrimitive(it.toString()) }).toString())))
        else -> JsonObject(emptyMap())
    }

    private fun save() {
        val text = JsonObject(map.mapValues { encode(it.value) }).toString()
        // 主密钥只是临时的（Windows 上 DPAPI 密钥解不开）：不落盘，免得把原有加密文件覆盖成永远读不出的内容
        if (encrypted && !DeskCrypto.persistent) return
        val bytes = if (encrypted) DeskCrypto.seal(text.encodeToByteArray()) else text.encodeToByteArray()
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        DeskPaths.restrict(tmp, false)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    override fun getAll(): Map<String, *> = synchronized(lock) { HashMap(map) }
    override fun getString(key: String, defValue: String?): String? = synchronized(lock) { map[key] as? String ?: defValue }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = synchronized(lock) { (map[key] as? Set<String>) ?: defValues }
    override fun getInt(key: String, defValue: Int): Int = synchronized(lock) { (map[key] as? Number)?.toInt() ?: defValue }
    override fun getLong(key: String, defValue: Long): Long = synchronized(lock) { (map[key] as? Number)?.toLong() ?: defValue }
    override fun getFloat(key: String, defValue: Float): Float = synchronized(lock) { (map[key] as? Number)?.toFloat() ?: defValue }
    override fun getBoolean(key: String, defValue: Boolean): Boolean = synchronized(lock) { map[key] as? Boolean ?: defValue }
    override fun contains(key: String): Boolean = synchronized(lock) { map.containsKey(key) }
    override fun edit(): SharedPreferences.Editor = Ed()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { synchronized(lock) { listeners += listener } }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { synchronized(lock) { listeners -= listener } }

    private inner class Ed : SharedPreferences.Editor {
        private val puts = LinkedHashMap<String, Any?>()
        private val removes = mutableSetOf<String>()
        private var clear = false
        override fun putString(key: String, value: String?) = apply { if (value == null) removes += key else puts[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { if (values == null) removes += key else puts[key] = values.toSet() }
        override fun putInt(key: String, value: Int) = apply { puts[key] = value }
        override fun putLong(key: String, value: Long) = apply { puts[key] = value }
        override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
        override fun remove(key: String) = apply { removes += key }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            val changed: List<String>
            val ls: List<SharedPreferences.OnSharedPreferenceChangeListener>
            synchronized(lock) {
                if (clear) map.clear()
                removes.forEach { map.remove(it) }
                map.putAll(puts)
                changed = (removes + puts.keys).toList()
                save()
                ls = listeners.toList()
            }
            changed.forEach { k -> ls.forEach { it.onSharedPreferenceChanged(this@DeskPrefs, k) } }
        }
    }
}

// 本机密钥（AES-256-GCM）。存放方式见 DeskKeyStore：Linux 为数据目录 secure.key（0600）；Windows 为 DPAPI（当前用户）保护的 secure.key.dpapi（0.5.1 起，旧 secure.key 自动迁移）。
object DeskCrypto {
    private val rnd = SecureRandom()
    private val loaded: DeskKeyStore.Loaded by lazy {
        DeskKeyStore.loadDefault().also { if (it.note != "plain" && it.note != "wrapped") System.err.println("[dsh] 本机密钥：${it.scheme}（${it.note}）") }
    }
    private val key: ByteArray get() = loaded.key

    // 当前方案（file / dpapi / ephemeral）与说明，用于自检和诊断（不含密钥本身）。
    val scheme: String get() = loaded.scheme + " · " + loaded.note
    val persistent: Boolean get() = loaded.persistent

    fun seal(plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return byteArrayOf(0x44, 0x53, 0x48, 0x31) + iv + c.doFinal(plain)
    }

    fun open(data: ByteArray): ByteArray {
        require(data.size > 16 && data[0] == 0x44.toByte() && data[3] == 0x31.toByte()) { "not a DSH sealed file" }
        val iv = data.copyOfRange(4, 16)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return c.doFinal(data, 16, data.size - 16)
    }
}
