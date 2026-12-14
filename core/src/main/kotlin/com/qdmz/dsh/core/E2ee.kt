package com.qdmz.dsh.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 协议 v2 链路加密原语，与宿主 lib/shared/e2ee.js 逐字节等价：
 * AES-256-GCM、HKDF-SHA256、HMAC-SHA256。密文形状恒为 nonce(12) || 密文 || tag(16)；
 * 解封失败整条抛错，绝不返回半截明文。正确性裁判：test/e2ee-vectors.json（见单元测试）。
 */
object E2ee {
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16
    const val KEY_BYTES = 32

    private val random = SecureRandom()

    data class SessionKeys(val up: ByteArray, val down: ByteArray, val sig: ByteArray)

    fun randomBytes(len: Int): ByteArray = ByteArray(len).also { random.nextBytes(it) }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // HMAC 空密钥 ≡ 全零密钥（按块长补零），JCE 不接受空 key，补成 32 个 0。
        val k = if (key.isEmpty()) ByteArray(32) else key
        mac.init(SecretKeySpec(k, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** RFC 5869 HKDF-SHA256，输出 32 字节（单块即可）。 */
    fun hkdf32(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        val prk = hmacSha256(salt, ikm)
        val infoBytes = Bytes.utf8(info)
        val t = hmacSha256(prk, infoBytes + byteArrayOf(1))
        return t.copyOf(KEY_BYTES)
    }

    /** 票据 → 配对密钥：HKDF(ikm=ticket, salt=instanceId UTF-8, info='dsh-pair-v2')。契约 §1.3。 */
    fun derivePairKey(ticket: ByteArray, instanceId: String): ByteArray =
        hkdf32(ticket, Bytes.utf8(instanceId), "dsh-pair-v2")

    /** 设备主密钥 → up/down/sig（salt 为空）。契约 §2.3。 */
    fun deriveSessionKeys(deviceKey: ByteArray): SessionKeys = SessionKeys(
        up = hkdf32(deviceKey, ByteArray(0), "dsh-v2|up"),
        down = hkdf32(deviceKey, ByteArray(0), "dsh-v2|down"),
        sig = hkdf32(deviceKey, ByteArray(0), "dsh-v2|sig"),
    )

    fun sealWithNonce(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: String): ByteArray {
        require(nonce.size == NONCE_BYTES) { "nonce must be 12 bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(Bytes.utf8(aad))
        val ctTag = cipher.doFinal(plain)
        return nonce + ctTag
    }

    fun seal(key: ByteArray, plain: ByteArray, aad: String): ByteArray =
        sealWithNonce(key, randomBytes(NONCE_BYTES), plain, aad)

    /** 入参 nonce || 密文 || tag 整段。认证失败抛 [javax.crypto.AEADBadTagException]。 */
    fun open(key: ByteArray, sealed: ByteArray, aad: String): ByteArray {
        if (sealed.size < NONCE_BYTES + TAG_BYTES) throw IllegalArgumentException("ciphertext too short")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_BYTES * 8, sealed, 0, NONCE_BYTES)
        )
        if (aad.isNotEmpty()) cipher.updateAAD(Bytes.utf8(aad))
        return cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }

    fun sha256Hex(data: ByteArray): String =
        Bytes.hexEncode(MessageDigest.getInstance("SHA-256").digest(data))

    /* ── AAD / 签名口径（与宿主 e2ee.js 的同名函数逐字对应） ── */
    fun pairAad(instanceId: String) = "pair|v2|$instanceId"
    fun upAad(method: String, path: String) = "v2|up|$method|$path"
    fun downAad(method: String, path: String, ts: Long, nonce: String) = "v2|down|$method|$path|$ts|$nonce"
    fun sseAad(path: String, ts: Long, nonce: String, seq: Int) = "v2|down|sse|$path|$ts|$nonce|$seq"
    fun fileAad(path: String, nonce: String, seq: Int) = "v2|down|file|$path|$nonce|$seq"
    fun paramsAad(ts: Long, nonce: String) = "v2|params|$ts|$nonce"
    /** v3 二进制上传分片的 AAD（宿主 e2ee-request.js binChunkAad）。 */
    fun binChunkAad(method: String, path: String, uploadId: String, offset: Long) = "v2|up|$method|$path|$uploadId|$offset"

    /** v2 \n METHOD \n PATH \n QUERY \n TS \n NONCE \n HEX(sha256(body)) —— 线上原样、不规范化。 */
    fun canonicalString(method: String, path: String, query: String, ts: Long, nonce: String, body: ByteArray): String =
        listOf("v2", method.uppercase(), path, query, ts.toString(), nonce, sha256Hex(body)).joinToString("\n")

    /** X-Dsh-Sig：HMAC-SHA256(sig, 规范串) 的 base64url。 */
    fun signRequest(sigKey: ByteArray, canonical: String): String =
        Bytes.b64urlEncode(hmacSha256(sigKey, Bytes.utf8(canonical)))
}
