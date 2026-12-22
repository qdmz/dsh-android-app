package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 「服务器浏览器」（v1.0.6）：DSH 宿主所在 Linux 服务器上常驻的有界面 Chromium。
 * 服务器端由仓库 host-tools/server-browser/install.sh 安装，全部只绑 127.0.0.1：
 *  - 6080 查看页（noVNC + /websockify + /api/status 等），App 经加密预览管道打开；
 *  - 9222 Chromium CDP；8931 Playwright MCP（经 CDP 操作同一个浏览器，给 DSH agent 用）。
 */
object ServerBrowser {
    const val WEB_PORT = 6080
    const val CDP_PORT = 9222
    const val MCP_PORT = 8931
    const val MCP_NAME = "browser"
    const val MCP_NS = "mcp-manager"
    const val INSTALL_URL_CDN = "https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/server-browser/install.sh"
    const val INSTALL_URL_GITHUB = "https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/server-browser/install.sh"
    const val DOCS_URL = "https://github.com/qdmz/dsh-android-app/tree/main/host-tools/server-browser"

    fun installCommand(github: Boolean = false, withProxy: Boolean = false): String =
        "curl -fsSL ${if (github) INSTALL_URL_GITHUB else INSTALL_URL_CDN} | sudo bash" + (if (withProxy) " -s -- --with-proxy" else "")

    fun mcpUrl(port: Int = MCP_PORT) = "http://127.0.0.1:$port/mcp"

    /** 写进 mcp-manager 设置 servers.browser 的条目（Streamable HTTP，宿主本机）。 */
    fun mcpEntry(port: Int = MCP_PORT): Map<String, Any?> = linkedMapOf(
        "transport" to "streamable-http",
        "url" to mcpUrl(port),
        "enabled" to true,
        "toolLoading" to "eager",
        "startupTimeoutMs" to 60_000,
    )

    data class Status(
        val reachable: Boolean,
        val ok: Boolean = false,
        val version: String = "",
        val resolution: String = "",
        val scale: String = "",
        val vnc: Boolean = false,
        val vncPassword: Boolean = false,
        val cdp: Boolean = false,
        val browser: String = "",
        val tabs: Int = 0,
        val activeTitle: String = "",
        val activeUrl: String = "",
        val mcp: Boolean = false,
        val mcpUrl: String = "",
        val proxyPort: Int = 0,
        val proxy: Boolean = false,
        val error: String = "",
        val raw: JsonObject? = null,
        /** 没连上时的分类（v1.1.3，同 DshCompanion.Status.reason）：absent / eof / pipe / foreign / error。 */
        val reason: String = "",
    )

    fun parseStatus(j: JsonObject?): Status {
        if (j == null || j.str("service") != "dsh-server-browser") return Status(false, error = Tr.t("6080 端口上不是 DSH 服务器浏览器", "Port 6080 isn't the DSH server browser"), raw = j, reason = "foreign")
        val cdp = j.o("cdp")
        return Status(
            reachable = true, ok = j.bool("ok"), version = j.str("version"), resolution = j.str("resolution"), scale = j.str("scale"),
            vnc = j.o("vnc").bool("up"), vncPassword = j.o("vnc").bool("password"),
            cdp = cdp.bool("up"), browser = cdp.str("browser"), tabs = cdp.int("tabs"), activeTitle = cdp.str("activeTitle"), activeUrl = cdp.str("activeUrl"),
            mcp = j.o("mcp").bool("up"), mcpUrl = j.o("mcp").str("url"),
            proxyPort = j.o("proxy").int("port"), proxy = j.o("proxy").bool("up"), raw = j,
        )
    }

    private val http by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).proxy(java.net.Proxy.NO_PROXY).build() }

    /** 经已建立的预览代理读 /api/status（阻塞，放 IO 线程）。 */
    fun fetchStatus(proxy: PreviewProxy, bindHost: String = "127.0.0.1"): Status = try {
        http.newCall(Request.Builder().url("http://$bindHost:${proxy.localPort}/api/status").build()).execute().use { r ->
            val body = r.body?.string() ?: ""
            val k = if (r.code == 502 && body.contains("<html", true)) DshCompanion.classify502(body, r.header("X-Dsh-Preview-Error")) else null
            when {
                k == "absent" -> Status(false, error = Tr.t("宿主上 6080 端口没有服务（服务器浏览器未安装或未启动）", "Nothing is listening on port 6080 on the host (server browser not installed or not running)"), reason = "absent")
                k == "pipe" -> Status(false, error = proxy.lastError ?: Tr.t("加密预览管道没有建立", "The encrypted preview pipe didn't open"), reason = "pipe")
                !r.isSuccessful -> Status(false, error = "HTTP ${r.code}: ${body.take(160)}", reason = "error")
                else -> parseStatus(parseJsonOrNull(body).obj())
            }
        }
    } catch (e: Exception) {
        Status(false, error = (e.message ?: e.javaClass.simpleName), reason = if (DshCompanion.isEof(e)) "eof" else "error")
    }

    /** 当前设置里的 servers.browser（没有则 null）与命名空间 revision。 */
    fun findMcp(settings: JsonObject?): Pair<JsonObject?, Long?>? {
        val ns = settings.objs("namespaces").firstOrNull { it.str("ns") == MCP_NS } ?: return null
        return ns.o("value").o("servers").o(MCP_NAME) to ns.longOrNull("revision")
    }

    /**
     * 一键把 Playwright MCP 加到 DSH：写 mcp-manager 设置 servers.browser（live 配置，宿主即时挂载）。
     * 返回 null 表示成功；否则返回说明文字。已存在且地址相同则不重复写。
     */
    suspend fun addMcp(api: DshApi, port: Int = MCP_PORT): String? {
        val found = findMcp(api.hostSettings())
            ?: return Tr.t("这台宿主的设置里没有 mcp-manager（MCP 管理器没有加载），请在电脑上用 sudo dsh-browser register-dsh 写入 profile。",
                "This host's settings have no mcp-manager (MCP manager not loaded); on the server run sudo dsh-browser register-dsh instead.")
        val (cur, rev) = found
        if (cur != null && cur.str("url") == mcpUrl(port) && cur.boolOrNull("enabled") != false) return null
        api.hostSettingsMutate(MCP_NS, listOf(DshApi.opSet(listOf("servers", MCP_NAME), mcpEntry(port))), rev)
        return null
    }
}
