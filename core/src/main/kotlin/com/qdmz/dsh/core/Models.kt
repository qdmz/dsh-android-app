package com.qdmz.dsh.core

import kotlinx.serialization.Serializable

/** 连接候选：lan = 局域网/直连/服务商线路；relay = 中转。 */
@Serializable
data class ConnectCandidate(val url: String, val kind: String)

/** 本机设备身份：首次启动生成一次，之后固定（宿主凭据库按 keyId 认它）。 */
@Serializable
data class DeviceIdentity(
    val deviceKey: String, // 43 字符 base64url
    val keyId: String,     // 16 位小写 hex
    val deviceName: String,
) {
    companion object {
        fun generate(name: String): DeviceIdentity = DeviceIdentity(
            deviceKey = Bytes.b64urlEncode(E2ee.randomBytes(32)),
            keyId = Bytes.hexEncode(E2ee.randomBytes(8)),
            deviceName = name,
        )
    }
}

/** 已配对的一台宿主（落盘记录）。 */
@Serializable
data class HostSession(
    val instanceId: String,
    val hostName: String = "",
    val proto: Int = 2,
    val credential: String,
    val deviceId: String = "",
    val credentialExpiresAt: Long = 0,
    val hostPlatform: String = "",
    val candidates: List<ConnectCandidate> = emptyList(),
    val activeCandidate: Int = 0,
    val clockOffsetMs: Long = 0,
    val historyKey: String = "",
    val pairedAt: Long = System.currentTimeMillis(),
)

/** 二维码载荷（dshpair://v1?data=...）。 */
@Serializable
data class PairRoute(val url: String = "", val transport: String = "", val name: String = "")

@Serializable
data class PairInvite(
    val type: String = "",
    val version: Int = 1,
    val name: String? = null,
    val instanceId: String = "",
    val code: String? = null,
    val proto: Int? = null,
    val ticket: String = "",
    val relayUrl: String? = null,
    val relayUrls: List<String>? = null,
    val lanUrls: List<String>? = null,
    val directUrl: String? = null,
    val tcpUrl: String? = null,
    val ipv6Candidates: List<String>? = null,
    val routes: List<PairRoute>? = null,
    val ticketId: String? = null,
)

/** 统一 API 错误：HTTP 状态 + 宿主 code（明文错误响应才有）。 */
class ApiError(val httpStatus: Int, val code: String, message: String, val details: kotlinx.serialization.json.JsonObject? = null) : Exception(message) {
    fun userText(): String = when (code) {
        "e2ee-clock-skew" -> "时钟偏差过大，已自动校准并重试"
        "legacy-pairing-retired" -> "这张二维码已过期，请重新扫码"
        "pair-not-sealed" -> "宿主回包不是 v2 密文，已拒绝按明文读取凭据"
        "pair-open-failed" -> "配对回包解封失败（票据可能已过期），请重新扫码"
        "device-revoked" -> "这台设备已被解除绑定，请重新扫码配对"
        "device-expired" -> "授权已过期，请重新扫码配对"
        "unauthorized" -> "凭据无效，请重新扫码配对"
        "e2ee-required" -> "宿主要求加密请求（已按 v2 发送，请检查中间网络）"
        "e2ee-replay" -> "请求被判为重放，请重试"
        "compressed-unsupported" -> "宿主返回了无法解压的压缩信封"
        "network" -> "网络不通：${message ?: ""}"
        else -> (message ?: "").ifBlank { "请求失败（HTTP $httpStatus${if (code.isNotEmpty()) " $code" else ""}）" }
    }

    val needsRepair: Boolean get() = code == "device-revoked" || code == "device-expired" || code == "unauthorized" || code == "e2ee-unknown-device"
}

fun Throwable.userText(): String = when (this) {
    is ApiError -> userText()
    else -> message ?: javaClass.simpleName
}
