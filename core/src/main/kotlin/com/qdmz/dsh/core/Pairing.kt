package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * 配对（协议 v2，契约 §1）：
 *  1. 扫码 / 粘贴得到 dshpair://v1?data=<urlencoded JSON>，解析出 instanceId 与一次性票据 ticket；
 *  2. pairKey = HKDF-SHA256(ticket, salt=instanceId, info='dsh-pair-v2')；
 *  3. 把 { deviceKey, keyId, device } 用 pairKey + AAD 'pair|v2|<instanceId>' 封成 sealed，POST /pair；
 *  4. 回包 sealed 用同一把 pairKey 解封 —— 必须当密文读，绝不回退明文（契约 §1.7）。
 * v1 六位手输码契约明确「新客户端不应再实现」，手动入口改为粘贴邀请原文，与扫码共用解析路径。
 */
object Pairing {
    const val PAIR_PATH = "/api/mobile/v1/pair"
    private val TICKET_RE = Regex("^[A-Za-z0-9_-]{43}$")

    fun parseInvite(raw: String): PairInvite {
        val text = raw.trim()
        val at = text.indexOf("data=")
        if (!text.startsWith("dshpair://") || at < 0) throw IllegalArgumentException(Tr.t("这不是 DSH 配对二维码", "This is not a DSH pairing QR code"))
        val jsonText = try {
            URLDecoder.decode(text.substring(at + 5).replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            throw IllegalArgumentException(Tr.t("二维码内容损坏（URI 解码失败）", "QR code content is corrupted (URI decoding failed)"))
        }
        val invite = try {
            DshJson.decodeFromString(PairInvite.serializer(), jsonText)
        } catch (e: Exception) {
            throw IllegalArgumentException(Tr.t("二维码内容损坏（JSON 解析失败）", "QR code content is corrupted (JSON parsing failed)"))
        }
        if (invite.type != "dsh-pair" || invite.instanceId.isBlank()) throw IllegalArgumentException(Tr.t("二维码缺少实例号，不是可用的配对码", "QR code has no instance ID; not a usable pairing code"))
        if (!TICKET_RE.matches(invite.ticket)) throw IllegalArgumentException(Tr.t("二维码缺少有效的配对票据（ticket）", "QR code has no valid pairing ticket"))
        if (invite.proto != null && invite.proto != 2) throw IllegalArgumentException(Tr.t("这张二维码的协议版本不受支持，请在电脑上重新生成", "This QR code's protocol version isn't supported; regenerate it on the computer"))
        return invite
    }

    /** 候选排序：局域网/直连在前，服务商 http 线路其次，中转兜底；IPv6 不进配对候选。 */
    fun candidatesOf(invite: PairInvite): List<ConnectCandidate> {
        val out = mutableListOf<ConnectCandidate>()
        val seen = mutableSetOf<String>()
        fun push(url: String?, kind: String) {
            val u = url?.trim()?.trimEnd('/') ?: return
            if (u.isEmpty() || !seen.add(u)) return
            // 明文策略：二维码里的候选是用户扫码确认的配对主机（https 域名 / 局域网 IP / 服务商 http 线路），
            // 明文对配对主机放行；但协议非 http(s) 或地址带账号密码的候选一律丢弃。
            if (!CleartextPolicy.isAllowedHostUrl(u, pairedCandidate = true)) return
            out += ConnectCandidate(u, kind)
        }
        invite.lanUrls?.forEach { push(it, "lan") }
        push(invite.directUrl, "lan")
        invite.routes?.filter { it.transport == "http" }?.forEach { push(it.url, "lan") }
        invite.relayUrls?.forEach { push(it, "relay") }
        push(invite.relayUrl, "relay")
        return out
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /** 执行配对。成功返回可落盘的 [HostSession]；失败抛 [ApiError] 或 [IllegalStateException]。 */
    fun pair(invite: PairInvite, identity: DeviceIdentity, platform: String = "Android", http: OkHttpClient = client): HostSession {
        val candidates = candidatesOf(invite)
        if (candidates.isEmpty()) throw IllegalStateException(Tr.t("二维码没有可用的连接地址：请在电脑插件页配好中转或局域网直连，再重新生成二维码", "QR code has no usable connection address: configure the relay or LAN direct in the computer's plugin page, then regenerate the QR code"))
        val ticket = Bytes.b64urlDecode(invite.ticket)
        if (ticket.size != 32) throw IllegalStateException(Tr.t("二维码票据长度不对，请重新扫码", "QR ticket has the wrong length; please scan again"))
        val pairKey = E2ee.derivePairKey(ticket, invite.instanceId)
        val plain = jsonOf(
            "deviceKey" to identity.deviceKey,
            "keyId" to identity.keyId,
            "device" to mapOf("name" to identity.deviceName, "platform" to platform),
        ).toString()
        val sealed = E2ee.seal(pairKey, Bytes.utf8(plain), E2ee.pairAad(invite.instanceId))
        val payload = jsonOf(
            "instanceId" to invite.instanceId,
            "sealed" to Bytes.b64Encode(sealed),
            "ticketId" to invite.ticketId,
        ).toString()

        var lastNetworkError = ""
        for ((i, cand) in candidates.withIndex()) {
            val req = Request.Builder()
                .url(cand.url + PAIR_PATH)
                .header("X-Dsh-Instance", invite.instanceId)
                .header("X-Dsh-Proto", "2")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            val (status, text) = try {
                http.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
            } catch (e: IOException) {
                lastNetworkError = Tr.t("${cand.url}: ${e.message ?: "网络不通"}", "${cand.url}: ${e.message ?: "network unreachable"}")
                continue
            } catch (e: IllegalArgumentException) {
                lastNetworkError = Tr.t("${cand.url}: 地址无效", "${cand.url}: invalid address")
                continue
            }
            val body = parseJsonOrNull(text).obj()
            if (body == null) {
                lastNetworkError = Tr.t("${cand.url} 回包不是 JSON（HTTP $status）", "${cand.url} replied with non-JSON (HTTP $status)")
                continue
            }
            if (status >= 500 && body.boolOrNull("ok") == null) {
                lastNetworkError = "${cand.url} HTTP $status"
                continue
            }
            if (status != 200) {
                val code = body.str("code").ifEmpty { body.o("error").str("code") }
                val msg = body.strOrNull("error") ?: body.o("error").str("message").ifEmpty { Tr.t("配对失败（HTTP $status）", "Pairing failed (HTTP $status)") }
                if (code == "legacy-pairing-retired") throw ApiError(status, code, Tr.t("这张二维码已过期，请重新扫电脑面板上当前的二维码", "This QR code has expired; scan the QR code currently shown on the computer"))
                throw ApiError(status, code, msg)
            }
            val sealedText = body.str("sealed")
            if (sealedText.isEmpty()) throw ApiError(status, "pair-not-sealed", Tr.t("宿主回包不是 v2 密文，已拒绝按明文读取凭据", "The host reply isn't v2 ciphertext; refused to read credentials as plain text"))
            val opened: JsonObject = try {
                parseJsonOrNull(Bytes.utf8(E2ee.open(pairKey, Bytes.b64Decode(sealedText), E2ee.pairAad(invite.instanceId)))).obj()
                    ?: throw IllegalStateException()
            } catch (e: Exception) {
                throw ApiError(status, "pair-open-failed", Tr.t("配对回包解封失败（票据可能已过期），请重新扫码", "Failed to decrypt the pairing reply (ticket may have expired); please scan again"))
            }
            if (!opened.bool("ok") || opened.str("token").isEmpty()) throw ApiError(status, "pair-bad-payload", Tr.t("配对回包缺少凭据字段", "Pairing reply is missing the credential field"))
            val merged = candidates.toMutableList()
            for (u in opened.strs("lanUrls")) {
                val url = u.trimEnd('/')
                // 宿主回包补的局域网地址按非配对候选校验：明文只放私网/本机，防宿主注入公网明文线路
                if (!CleartextPolicy.isAllowedHostUrl(url, pairedCandidate = false)) continue
                if (merged.none { it.url == url }) merged += ConnectCandidate(url, "lan")
            }
            val serverTime = opened.long("serverTime")
            return HostSession(
                instanceId = opened.str("instanceId").ifEmpty { invite.instanceId },
                hostName = invite.name ?: "",
                proto = opened.int("proto", 2),
                credential = opened.str("token"),
                deviceId = opened.str("deviceId"),
                credentialExpiresAt = opened.long("credentialExpiresAt"),
                hostPlatform = opened.str("hostPlatform"),
                candidates = merged,
                activeCandidate = i,
                clockOffsetMs = if (serverTime > 0) serverTime - System.currentTimeMillis() else 0,
                historyKey = opened.str("historyKey"),
            )
        }
        throw IllegalStateException(Tr.t("所有连接地址都拨不通（最后错误：$lastNetworkError）。请确认电脑上 DSH 开着、中转已连接；手机不在同一 Wi-Fi 时局域网地址不通，需要走中转。", "All connection addresses failed (last error: $lastNetworkError). Make sure DSH is running on the computer and the relay is connected; LAN addresses don't work when the phone isn't on the same Wi-Fi, so the relay is needed."))
    }
}
