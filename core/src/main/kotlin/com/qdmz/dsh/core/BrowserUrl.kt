package com.qdmz.dsh.core

import java.net.URI

/**
 * 内置浏览器地址栏的输入分类（v1.0.5）。纯函数，便于单测。
 *
 * - 纯数字 → 电脑上的端口（经加密预览通道）
 * - `dsh-web:` 前缀 → DSH 网页版里的某个路径
 * - localhost / 127.x / 私网 IP / 保留后缀（.local .lan …），可带端口与路径 → 经加密预览通道走电脑
 *   （判据与 dsh-mobile-plugin lib/relay/preview.js 的 isAllowedPreviewHost 一致）
 * - 其它 http(s) 网址，或没写协议的域名（自动补 https://）→ 普通网页（手机直连，或经宿主 HTTP 代理）
 */
sealed class BrowserTarget {
    data class Port(val port: Int) : BrowserTarget()
    data class DshWeb(val path: String) : BrowserTarget()
    data class Preview(val host: String, val port: Int, val scheme: String, val path: String) : BrowserTarget()
    data class Web(val url: String) : BrowserTarget()
    data class Invalid(val reason: String) : BrowserTarget()
}

object BrowserUrl {
    const val DSH_WEB_PREFIX = "dsh-web:"
    private val LOOPBACK = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1", "::")
    private val RESERVED_SUFFIXES = listOf(".localhost", ".test", ".local", ".internal", ".lan", ".home.arpa")

    private fun ipv4(host: String): Long? {
        val p = host.split('.')
        if (p.size != 4) return null
        var n = 0L
        for (x in p) { val v = x.toIntOrNull() ?: return null; if (v !in 0..255 || x.isEmpty()) return null; n = n * 256 + v }
        return n
    }

    /** 能经宿主预览通道拨过去的主机（本机、私网、保留后缀）。 */
    fun isPreviewHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().trim().removePrefix("[").removeSuffix("]")
        if (host in LOOPBACK) return true
        ipv4(host)?.let { v ->
            return listOf(0x0a000000L..0x0affffffL, 0xac100000L..0xac1fffffL, 0xc0a80000L..0xc0a8ffffL,
                0x64400000L..0x647fffffL, 0xa9fe0000L..0xa9feffffL, 0x7f000000L..0x7fffffffL).any { v in it }
        }
        if (host.contains(':')) return host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8") || host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")
        return RESERVED_SUFFIXES.any { host.length > it.length && host.endsWith(it) }
    }

    fun classify(input: String): BrowserTarget {
        val s = input.trim()
        if (s.isEmpty()) return BrowserTarget.Invalid("empty")
        if (s.all { it.isDigit() }) {
            val p = s.toIntOrNull() ?: return BrowserTarget.Invalid("port")
            return if (p in 1..65535) BrowserTarget.Port(p) else BrowserTarget.Invalid("port")
        }
        if (s.startsWith(DSH_WEB_PREFIX)) return BrowserTarget.DshWeb(s.removePrefix(DSH_WEB_PREFIX).ifBlank { "/" }.let { if (it.startsWith("/")) it else "/$it" })
        if (s.contains(' ') && !s.contains("://")) return BrowserTarget.Invalid("space")
        val lower = s.lowercase()
        val hasScheme = Regex("^[a-z][a-z0-9+.-]*://").containsMatchIn(lower)
        if (hasScheme && !(lower.startsWith("http://") || lower.startsWith("https://"))) return BrowserTarget.Invalid("scheme")
        // 先按 http 解析出主机，判断是不是预览目标，再决定补什么协议
        val probe = try { URI(if (hasScheme) s else "http://$s") } catch (_: Exception) { return BrowserTarget.Invalid("syntax") }
        val host = probe.host ?: return BrowserTarget.Invalid("host")
        if (isPreviewHost(host)) {
            val scheme = probe.scheme?.lowercase() ?: "http"
            val port = if (probe.port > 0) probe.port else if (scheme == "https") 443 else 80
            val path = (probe.rawPath?.ifBlank { null } ?: "/") + (probe.rawQuery?.let { "?$it" } ?: "") + (probe.rawFragment?.let { "#$it" } ?: "")
            val h = host.removePrefix("[").removeSuffix("]").lowercase().let { if (it == "0.0.0.0" || it == "::" || it == "::1" || it == "127.0.0.1") "localhost" else it }
            return BrowserTarget.Preview(h, port, scheme, path)
        }
        if (!host.contains('.') && !hasScheme) return BrowserTarget.Invalid("host")
        return BrowserTarget.Web(if (hasScheme) s else "https://$s")
    }

    /** 去掉地址里的 token 查询参数（网页版登录令牌不进历史、书签、剪贴板）。 */
    fun stripToken(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val hashIdx = url.indexOf('#', q)
        val base = url.substring(0, q)
        val query = if (hashIdx >= 0) url.substring(q + 1, hashIdx) else url.substring(q + 1)
        val frag = if (hashIdx >= 0) url.substring(hashIdx) else ""
        val kept = query.split('&').filter { it.isNotEmpty() && !it.startsWith("token=") }
        return base + (if (kept.isNotEmpty()) "?" + kept.joinToString("&") else "") + frag
    }
}
