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

/** 统一 API 错误：HTTP 状态 + 宿主 code（明文错误响应才有）+ 出错的端点。 */
class ApiError(val httpStatus: Int, val code: String, message: String, val details: kotlinx.serialization.json.JsonObject? = null) : Exception(message) {
    /** 出错的请求路径（/api/mobile/v1 之后的部分），由 ApiClient 填上，用于界面上的诊断标签。 */
    @Volatile var endpoint: String = ""

    /** 原始宿主文案（不加工）。 */
    val hostMessage: String get() = message ?: ""

    /** 「HTTP 503 · plugin-market-unavailable」这样的诊断标签；本地错误（网络/解封）没有 HTTP 码时只给 code。 */
    val chip: String get() = listOfNotNull(
        httpStatus.takeIf { it > 0 }?.let { "HTTP $it" },
        code.ifBlank { null },
    ).joinToString(" · ")

    /** 快照 / Git 拉取是新接口：旧宿主没有注册时回 404，界面降级提示升级宿主，不当普通错误崩。 */
    val isOldHostFeature: Boolean get() = httpStatus == 404 &&
        (endpoint.startsWith("/snapshots/") || endpoint == "/git/pull")

    fun userText(): String = when {
        isOldHostFeature -> Tr.t("宿主没有快照 / Git 拉取接口：官方移动插件不带这两项，请在电脑上装独立扩展 dsh-mobile-devtools（装进 DSH 实际运行的 profile）并重启 DSH 后再试", "The host has no snapshot / Git pull endpoints: the official mobile plugin doesn't include them. Install the standalone extension dsh-mobile-devtools on the computer (into the profile DSH actually runs) and restart DSH, then retry")
        code == "BROWSER_UNAVAILABLE" -> Tr.t("devtools 扩展连不上服务器浏览器的调试端口（CDP）。扩展默认连 127.0.0.1:9223，而本项目的服务器浏览器默认在 9222：在电脑上给 DSH 设环境变量 DSH_BROWSER_CDP=http://127.0.0.1:9222 后重启 DSH；并确认服务器浏览器在运行（dsh-browser status）。${message ?: ""}", "The devtools extension can't reach the server browser's debugging port (CDP). The extension defaults to 127.0.0.1:9223 while this project's server browser uses 9222: set DSH_BROWSER_CDP=http://127.0.0.1:9222 for DSH on the computer and restart DSH, and make sure the server browser is running (dsh-browser status). ${message ?: ""}")
        else -> when (code) {
        "e2ee-clock-skew" -> Tr.t("时钟偏差过大，已自动校准并重试", "Clock skew too large; recalibrated and retried")
        "legacy-pairing-retired" -> Tr.t("这张二维码已过期，请重新扫码", "This QR code has expired; please scan again")
        "pair-not-sealed" -> Tr.t("宿主回包不是 v2 密文，已拒绝按明文读取凭据", "The host reply isn't v2 ciphertext; refused to read credentials as plain text")
        "pair-open-failed" -> Tr.t("配对回包解封失败（票据可能已过期），请重新扫码", "Failed to decrypt the pairing reply (ticket may have expired); please scan again")
        "device-revoked" -> Tr.t("这台设备已被解除绑定，请重新扫码配对", "This device was unpaired; please scan to pair again")
        "device-expired" -> Tr.t("授权已过期，请重新扫码配对", "Authorization expired; please scan to pair again")
        "unauthorized" -> Tr.t("凭据无效，请重新扫码配对", "Invalid credential; please scan to pair again")
        "e2ee-required" -> Tr.t("宿主要求加密请求（已按 v2 发送，请检查中间网络）", "The host requires encrypted requests (sent as v2; check the network in between)")
        "e2ee-replay" -> Tr.t("请求被判为重放，请重试", "Request flagged as replay; please retry")
        "compressed-unsupported" -> Tr.t("宿主返回了无法解压的压缩信封", "The host returned a compressed envelope that can't be decompressed")
        "network" -> Tr.t("网络不通：${message ?: ""}", "Network unreachable: ${message ?: ""}")
        // 宿主插件管理器不可达：dsh-mobile-plugin 对「pluginManager 服务没注册 / 网关不在」一律回这个码，
        // 它自带的文案说「宿主版本太旧」，但实际多半是插件管理器没加载（例如 DSH 不是按 profile 启动），与版本无关。
        "plugin-market-unavailable" -> Tr.t("宿主的插件管理器（pluginManager）当前不可用（${chip}）。常见原因：电脑上的 DSH 没有按 profile 方式启动，或插件管理器没加载 / 仍在启动中；不一定是版本问题。宿主原话：${message ?: ""}", "The host's plugin manager (pluginManager) is unavailable (${chip}). Common causes: DSH on the computer wasn't started with a profile, or the plugin manager isn't loaded / still starting; not necessarily a version issue. Host said: ${message ?: ""}")
        "host-unavailable" -> Tr.t("宿主没有提供这项能力（${chip}）：${message ?: ""}", "The host doesn't provide this capability (${chip}): ${message ?: ""}")
        "catalog-unavailable" -> Tr.t("宿主拉不到社区插件清单（${chip}）。宿主需要能访问 awesome-dsh-plugin.com 或 cdn.jsdelivr.net：${message ?: ""}", "The host can't fetch the community plugin list (${chip}). The host needs access to awesome-dsh-plugin.com or cdn.jsdelivr.net: ${message ?: ""}")
        // Git 拉取（只做 fast-forward，绝不自动合并）：四类错误给可照做的中文提示，宿主原话在后。
        "DIRTY" -> Tr.t("工作区有未提交的改动，拉取已停下（不会覆盖你的改动）：先提交或暂存，再拉取。${message ?: ""}", "The working tree has uncommitted changes, so pull stopped (your changes won't be overwritten): commit or stash first, then pull. ${message ?: ""}")
        "NO_UPSTREAM" -> Tr.t("这条分支还没有上游分支：先在电脑上推送一次建立跟踪，或给分支设置上游。${message ?: ""}", "This branch has no upstream yet: push once from the computer to set up tracking, or set an upstream for the branch. ${message ?: ""}")
        "DIVERGED" -> Tr.t("本地与远端已经分叉，拉取已停下（不会自动合并）：回电脑上合并或变基后再试。${message ?: ""}", "Local and remote have diverged, so pull stopped (no automatic merge): merge or rebase on the computer, then retry. ${message ?: ""}")
        "AUTH_FAILED" -> Tr.t("远端认证失败：电脑上没有可用的远端凭据（SSH 密钥或令牌），回电脑上配好后再试。${message ?: ""}", "Remote authentication failed: the computer has no usable remote credential (SSH key or token); set it up on the computer, then retry. ${message ?: ""}")
        "DETACHED" -> Tr.t("现在不在任何分支上（游离 HEAD）：回电脑上切回一条分支再试。${message ?: ""}", "Not on any branch (detached HEAD): switch back to a branch on the computer, then retry. ${message ?: ""}")
        "REMOTE_UNAVAILABLE" -> Tr.t("连不上远端仓库：检查电脑的网络与远端地址后再试。${message ?: ""}", "Can't reach the remote repository: check the computer's network and remote URL, then retry. ${message ?: ""}")
        // Git 推送（永不强推）：非快进两边码名不同（宿主 REJECTED / 独立扩展 NON_FAST_FORWARD），同义同文案。
        "NON_FAST_FORWARD", "REJECTED" -> Tr.t("远端有你还没拉取的提交，推送已被拒绝（不会强推、不会自动合并）：先拉取，处理好再推送。${message ?: ""}", "The remote has commits you haven't pulled yet, so the push was refused (no force-push, no automatic merge): pull first, sort it out, then push again. ${message ?: ""}")
        "PUSH_REJECTED" -> Tr.t("远端拒绝了这次推送（受保护分支或远端钩子）：回电脑上看一下远端规则。${message ?: ""}", "The remote refused this push (protected branch or a remote hook): check the remote's rules on the computer. ${message ?: ""}")
        else -> when {
            httpStatus == 504 || httpStatus == 502 -> Tr.t("中转没等到宿主回包（${chip}）：宿主可能正忙或首次加载较慢，请稍后重试。${(message ?: "").take(120)}", "The relay didn't get a reply from the host (${chip}): the host may be busy or slow on first load; please retry later. ${(message ?: "").take(120)}")
            (message ?: "").isBlank() -> Tr.t("请求失败（$chip）", "Request failed ($chip)")
            chip.isNotEmpty() && httpStatus > 0 -> Tr.t("${message}（$chip）", "${message} ($chip)")
            else -> message ?: ""
        }
        }
    }

    val needsRepair: Boolean get() = code == "device-revoked" || code == "device-expired" || code == "unauthorized" || code == "e2ee-unknown-device"
}

fun Throwable.userText(): String = when (this) {
    is ApiError -> userText()
    is java.net.SocketTimeoutException -> Tr.t("等待宿主回包超时：${message ?: ""}", "Timed out waiting for the host: ${message ?: ""}")
    is java.io.IOException -> Tr.t("网络错误：${message ?: javaClass.simpleName}", "Network error: ${message ?: javaClass.simpleName}")
    else -> "${javaClass.simpleName}: ${message ?: ""}"
}

/** 诊断用的一行：端点 + HTTP 码 + 宿主 code + 原话，便于用户复制反馈。 */
fun Throwable.diagnostic(): String = when (this) {
    is ApiError -> listOfNotNull(endpoint.ifBlank { null }, chip.ifBlank { null }, hostMessage.ifBlank { null }).joinToString(" | ")
    else -> "${javaClass.name}: ${message ?: ""}"
}
