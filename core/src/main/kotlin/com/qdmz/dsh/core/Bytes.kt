package com.qdmz.dsh.core

import java.util.Base64

/**
 * 字节 / 编码工具。契约里编码口径很死（契约 §3「关键编码陷阱」）：
 *  - ticket、deviceKey、X-Dsh-Nonce、X-Dsh-Sig、响应信封 n：base64url（无填充）；
 *  - 配对 sealed、请求信封 c、X-Dsh-Params：标准 base64（带填充）；
 *  - 签名规范串里的 body 摘要：小写 hex。
 */
object Bytes {
    private val B64_STD = Regex("^[A-Za-z0-9+/]*={0,2}$")
    private val B64_URL = Regex("^[A-Za-z0-9_-]*={0,2}$")

    fun b64Encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun b64Decode(text: String): ByteArray {
        require(B64_STD.matches(text)) { "bad base64 input" }
        val clean = text.trimEnd('=')
        return Base64.getDecoder().decode(padTo4(clean))
    }

    fun b64urlEncode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun b64urlDecode(text: String): ByteArray {
        require(B64_URL.matches(text)) { "bad base64 input" }
        val clean = text.trimEnd('=')
        return Base64.getUrlDecoder().decode(padTo4(clean))
    }

    private fun padTo4(s: String): String {
        val r = s.length % 4
        require(r != 1) { "bad base64 input" }
        return if (r == 0) s else s + "=".repeat(4 - r)
    }

    fun hexEncode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    fun hexDecode(text: String): ByteArray {
        require(text.length % 2 == 0 && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "bad hex input" }
        return ByteArray(text.length / 2) { i -> text.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    fun utf8(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)
    fun utf8(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)

    /** 恒定时间比较。 */
    fun equalsConstantTime(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }

    private const val HEX = "0123456789abcdef"
}
