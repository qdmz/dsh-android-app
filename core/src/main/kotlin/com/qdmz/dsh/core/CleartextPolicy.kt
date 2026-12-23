package com.qdmz.dsh.core

import java.net.URI

/**
 * 明文 HTTP 策略（v1.1.11 收紧）。
 *
 * Android 的 network_security_config 只能按域名放行，表达不了「局域网地址段」
 * （192.168.0.0/16 等 CIDR）和「配对时才知道的宿主地址」；若在配置里把明文全关，
 * 局域网 IP 直连（http://192.168.x.x，链路本身有 v2 端到端加密信封）会被系统直接拦掉。
 * 因此配置层保留明文通道（见 res/xml/network_security_config.xml 的说明），
 * 真正的放行判定在代码层：App 自己发起的宿主连接只允许
 *   - https / wss：任意主机；
 *   - http / ws：仅局域网 / 本机 / 内网主机名，或配对二维码 / 已配对会话里登记的候选地址
 *     （用户扫码确认过的配对主机，如服务商提供的 http 线路）。
 * 其它明文地址（公网 http）一律拒绝，不发请求。
 */
object CleartextPolicy {

    /** 主机是否为本机 / 私网 / 链路本地 / 内网主机名（不需要 DNS 解析，纯字面判定）。 */
    fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').lowercase().trimEnd('.')
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".localhost")) return true
        // mDNS / 常见内网后缀 / 无点主机名（路由器或 NAS 的短名）
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home") ||
            host.endsWith(".internal") || host.endsWith(".intranet")) return true
        if (!host.contains('.') && !host.contains(':')) return true
        ipv4(host)?.let { return isPrivateV4(it) }
        if (host.contains(':')) return isPrivateV6(host)
        return false
    }

    private fun ipv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val n = parts[i].toIntOrNull() ?: return null
            if (n !in 0..255 || parts[i].length > 1 && parts[i].startsWith("0")) return null
            out[i] = n
        }
        return out
    }

    private fun isPrivateV4(o: IntArray): Boolean = when {
        o[0] == 10 -> true                                    // 10.0.0.0/8
        o[0] == 172 && o[1] in 16..31 -> true                 // 172.16.0.0/12
        o[0] == 192 && o[1] == 168 -> true                    // 192.168.0.0/16
        o[0] == 127 -> true                                   // 回环
        o[0] == 169 && o[1] == 254 -> true                    // 链路本地
        o[0] == 100 && o[1] in 64..127 -> true                // CGNAT / Tailscale 100.64.0.0/10
        o[0] == 0 -> true                                     // 0.0.0.0/8 本机网段
        else -> false
    }

    private fun isPrivateV6(host: String): Boolean {
        val h = host.substringBefore('%') // 去掉 zone id
        if (h == "::1" || h == "::") return true
        val first = h.split(':').firstOrNull { it.isNotEmpty() }?.toIntOrNull(16) ?: return false
        return when {
            first in 0xfe80..0xfebf -> true                   // fe80::/10 链路本地
            first in 0xfc00..0xfdff -> true                   // fc00::/7 唯一本地
            else -> false
        }
    }

    /**
     * 宿主候选地址是否允许连接。[pairedCandidate] = 地址来自配对二维码或已配对会话的登记清单
     * （用户扫码确认过的配对主机），此时明文 http 也放行（信封加密兜底）；否则明文只放私网/本机。
     */
    fun isAllowedHostUrl(url: String, pairedCandidate: Boolean): Boolean {
        val uri = try { URI(url.trim()) } catch (_: Exception) { return false }
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host ?: return false
        if (uri.userInfo != null) return false // 地址里不许带账号密码
        return when (scheme) {
            "https", "wss" -> true
            "http", "ws" -> pairedCandidate || isPrivateOrLocalHost(host)
            else -> false
        }
    }
}
