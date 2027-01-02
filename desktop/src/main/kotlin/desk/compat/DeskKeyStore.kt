package com.qdmz.dsh.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom

// 本机主密钥（AES-256，加密 prefs/*.enc：凭据、配对身份、桌面保护口令等）的存放（0.5.1）：
// - Linux（及其它非 Windows）：数据目录 secure.key，32 字节，0600（与 0.5.0 及之前相同）。
// - Windows：secure.key.dpapi，用 DPAPI（CryptProtectData，当前用户范围，禁止弹 UI，附加熵）包过的密钥；
//   只有同一 Windows 用户登录时才解得开，拷走文件也没用。
// 迁移：Windows 上第一次启动 0.5.1 发现旧的 secure.key → 用 DPAPI 包好写 secure.key.dpapi（临时文件 + 原子改名）
//   → 读回解包核对与原密钥一致 → 才抹掉并删除 secure.key。任何一步失败都保留 secure.key 继续用旧方式（下次启动再试）。
// 回退：设环境变量 DSH_DPAPI=off 启动一次，会把密钥解包写回 secure.key 并删除 .dpapi 文件（之后可降级到 0.5.0）；
//   DPAPI 不可用（JNA 加载失败等）时也按旧方式读 secure.key。
object DeskKeyStore {
    interface Protector {
        val name: String
        fun protect(plain: ByteArray): ByteArray
        fun unprotect(blob: ByteArray): ByteArray
    }

    // 附加熵：把 DPAPI 包裹的数据限定给本程序（同一用户下其它程序不带这段熵也解不开）。
    private val ENTROPY = "DSH-Desktop secure.key v1".toByteArray()

    object Dpapi : Protector {
        override val name = "dpapi"
        override fun protect(plain: ByteArray): ByteArray = com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(
            plain, ENTROPY, com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "DSH Desktop", null)
        override fun unprotect(blob: ByteArray): ByteArray = com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(
            blob, ENTROPY, com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)

        // 能否在本机使用（只在 Windows 上尝试加载 Crypt32）。
        fun available(): Boolean = DeskPaths.isWindows && try { unprotect(protect(byteArrayOf(1, 2, 3))).contentEquals(byteArrayOf(1, 2, 3)) } catch (_: Throwable) { false }
    }

    data class Loaded(val key: ByteArray, val scheme: String, val note: String, val persistent: Boolean = true)

    const val PLAIN = "secure.key"
    const val WRAPPED = "secure.key.dpapi"

    private val rnd = SecureRandom()

    fun valid(f: File): Boolean = f.isFile && f.length() == 32L

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        DeskPaths.restrict(tmp, false)
        try { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
        catch (_: Exception) { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun wipe(f: File) {
        try { if (f.isFile) f.writeBytes(ByteArray(f.length().toInt())) } catch (_: Exception) {}
        f.delete()
    }

    // protector = null 表示不用 DPAPI（Linux，或 Windows 上不可用）；rollback = true 表示把 DPAPI 包裹的密钥还原成 secure.key。
    fun load(dir: File, protector: Protector?, rollback: Boolean = false): Loaded {
        val plain = File(dir, PLAIN)
        val wrapped = File(dir, WRAPPED)
        if (protector == null) {
            if (valid(plain)) return Loaded(plain.readBytes(), "file", "plain")
            if (wrapped.isFile) {
                // 有 DPAPI 密钥却解不开：不能生成新密钥覆盖（会让已有加密数据永久读不出），用临时密钥且不落盘
                return Loaded(ByteArray(32).also { rnd.nextBytes(it) }, "ephemeral", "dpapi-unavailable", persistent = false)
            }
            val k = ByteArray(32).also { rnd.nextBytes(it) }
            atomicWrite(plain, k)
            return Loaded(k, "file", "new")
        }
        if (rollback) {
            if (wrapped.isFile) {
                val k = protector.unprotect(wrapped.readBytes())
                require(k.size == 32) { "bad wrapped key" }
                atomicWrite(plain, k)
                if (!plain.readBytes().contentEquals(k)) throw IllegalStateException("rollback verify")
                wrapped.delete()
                return Loaded(k, "file", "rolled-back")
            }
            return load(dir, null)
        }
        if (wrapped.isFile) {
            val k = try { protector.unprotect(wrapped.readBytes()).takeIf { it.size == 32 } } catch (_: Throwable) { null }
            if (k != null) {
                // 上次迁移写好 .dpapi 后没来得及删旧文件：内容一致才删
                if (valid(plain) && plain.readBytes().contentEquals(k)) wipe(plain)
                return Loaded(k, protector.name, "wrapped")
            }
            if (valid(plain)) return Loaded(plain.readBytes(), "file", "dpapi-unwrap-failed")
            return Loaded(ByteArray(32).also { rnd.nextBytes(it) }, "ephemeral", "dpapi-unwrap-failed", persistent = false)
        }
        if (valid(plain)) {
            val k = plain.readBytes()
            return try {
                val blob = protector.protect(k)
                if (!protector.unprotect(blob).contentEquals(k)) throw IllegalStateException("verify")
                atomicWrite(wrapped, blob)
                if (!protector.unprotect(wrapped.readBytes()).contentEquals(k)) throw IllegalStateException("verify file")
                wipe(plain)
                Loaded(k, protector.name, "migrated")
            } catch (e: Throwable) {
                wrapped.delete()
                Loaded(k, "file", "migrate-failed: ${e.javaClass.simpleName}")
            }
        }
        val k = ByteArray(32).also { rnd.nextBytes(it) }
        return try {
            atomicWrite(wrapped, protector.protect(k))
            Loaded(k, protector.name, "new")
        } catch (_: Throwable) {
            wrapped.delete()
            atomicWrite(plain, k)
            Loaded(k, "file", "new-dpapi-failed")
        }
    }

    // 桌面版实际使用的方案：Windows 且 DSH_DPAPI 不是 off 时用 DPAPI。
    fun loadDefault(): Loaded {
        val env = (System.getProperty("dsh.dpapi") ?: System.getenv("DSH_DPAPI"))?.lowercase()
        val off = env == "off" || env == "0" || env == "false"
        if (!DeskPaths.isWindows) return load(DeskPaths.home, null)
        val p = if (Dpapi.available()) Dpapi else null
        return if (off) { if (p != null) load(DeskPaths.home, p, rollback = true) else load(DeskPaths.home, null) } else load(DeskPaths.home, p)
    }
}
