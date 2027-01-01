package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * DSH Mobile Companion（v1.0.7）：服务器扩展包（host-tools/companion），纯 DSH 环境没有它。
 *  - 127.0.0.1:8932  /api/…（App 管理，x-companion-token）+ /mcp/<name>（凭据、连接器 MCP，给 DSH agent）
 *  - 127.0.0.1:8933  /term/（终端，票据由 8932 签发）
 * App 一律经加密预览管道访问；第一次连接时认领（claim）得到管理令牌，存在手机的加密存储里。
 */
object DshCompanion {
    const val HUB_PORT = 8932
    const val TERM_PORT = 8933
    const val INSTALL_URL_CDN = "https://cdn.jsdelivr.net/gh/qdmz/dsh-android-app@main/host-tools/companion/install.sh"
    const val INSTALL_URL_GITHUB = "https://raw.githubusercontent.com/qdmz/dsh-android-app/main/host-tools/companion/install.sh"
    const val DOCS_URL = "https://github.com/qdmz/dsh-android-app/tree/main/host-tools/companion"
    const val PLUGIN_SPEC = "github:qdmz/dsh-android-app#path:/host-tools/companion/plugin"

    /** 一键安装命令。modules 为空 = 默认（credentials + connectors）。 */
    fun installCommand(modules: List<String> = emptyList(), github: Boolean = false, sudo: Boolean = true): String {
        val url = if (github) INSTALL_URL_GITHUB else INSTALL_URL_CDN
        val args = modules.joinToString(" ") { "--$it" }
        return "curl -fsSL $url | ${if (sudo) "sudo " else ""}bash" + (if (args.isNotBlank()) " -s -- $args" else "")
    }

    /** Agent 管理 / 协作群需要的扩展包最低版本。 */
    const val AGENTS_MIN_VERSION = "1.0.8"

    /** 服务器上生成一次性设备码的命令（扩展包 1.0.11+）。 */
    const val ADD_DEVICE_COMMAND = "sudo dsh-companion add-device"
    /** 升级扩展包并装上 agents 模块（重新运行安装器会保留已装模块）。 */
    fun agentsCommand(github: Boolean = false, sudo: Boolean = true) = installCommand(listOf("agents"), github, sudo)

    /** a ≥ b（数字段逐段比较，忽略 -后缀）。 */
    fun versionAtLeast(a: String, b: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
        return true
    }

    fun mcpUrl(name: String, port: Int = HUB_PORT) = "http://127.0.0.1:$port/mcp/$name"

    fun mcpEntry(url: String): Map<String, Any?> = linkedMapOf("transport" to "streamable-http", "url" to url, "enabled" to true, "toolLoading" to "eager", "startupTimeoutMs" to 60_000)

    data class Status(
        val installed: Boolean,
        val version: String = "",
        val mode: String = "",
        val claimed: Boolean = false,
        val credentials: Boolean = false,
        val connectors: Boolean = false,
        val terminalInstalled: Boolean = false,
        val terminalUp: Boolean = false,
        val terminalPort: Int = TERM_PORT,
        val browserCdp: Boolean = false,
        val browserMcp: Boolean = false,
        val pending: Int = 0,
        val error: String = "",
        val raw: JsonObject? = null,
        val features: List<String> = emptyList(),
        val agentsInstalled: Boolean = false,
        val agentsUp: Boolean = false,
        val agentsUser: String = "",
        /**
         * 没连上时的分类（v1.1.3）：
         *  - "absent"  宿主明确回了「这个端口没有服务」（ECONNREFUSED 失败页）→ 扩展包未安装/未运行，中性提示
         *  - "eof"     管道握手成功，但没有任何 HTTP 响应就断了（中转截断管道尾部，或端口上的进程没回 HTTP）
         *  - "pipe"    App 自己的预览管道没建起来（DSH-PREVIEW-ERROR 页：握手失败/超时）
         *  - "foreign" 8932 上有别的服务
         *  - "error"   其它（HTTP 错误等）
         */
        val reason: String = "",
    ) {
        /** 宿主确认端口没有服务（扩展包未安装或未运行）。 */
        val absent: Boolean get() = reason == "absent"
        /** Agent 管理 + 协作群可用（扩展包 ≥1.0.8 且 agents 模块在线）。 */
        val hasAgents: Boolean get() = "agents" in features || agentsUp
        /** 支持多台设备（扩展包 1.0.11+：设备码加入、设备列表）。 */
        val multiDevice: Boolean get() = "multi-device" in features
        /** 扩展包版本太旧（没有 agents 模块的概念）。 */
        val agentsTooOld: Boolean get() = installed && !versionAtLeast(version, AGENTS_MIN_VERSION) && !agentsInstalled
    }

    fun parseStatus(j: JsonObject?): Status {
        if (j == null || j.str("service") != "dsh-mobile-companion") return Status(false, error = Tr.t("8932 端口上不是 DSH Mobile Companion", "Port 8932 isn't DSH Mobile Companion"), raw = j, reason = "foreign")
        val m = j.o("modules")
        return Status(
            installed = true, version = j.str("version"), mode = j.str("mode"), claimed = j.bool("claimed"),
            credentials = m.bool("credentials"), connectors = m.bool("connectors"),
            terminalInstalled = m.o("terminal").bool("installed"), terminalUp = m.o("terminal").bool("up"), terminalPort = m.o("terminal").int("port", TERM_PORT),
            browserCdp = m.o("browser").bool("cdp"), browserMcp = m.o("browser").bool("mcp"), pending = j.int("pendingRequests"), raw = j,
            features = j.strs("features"), agentsInstalled = m.o("agents").bool("installed"), agentsUp = m.o("agents").bool("up"), agentsUser = m.o("agents").str("user"),
        )
    }

    /** kind：absent / pipe / eof / http（见 [Status.reason]）。 */
    class HttpError(val code: Int, val body: JsonObject?, msg: String, val kind: String = "http") : Exception(msg)

    /**
     * 判断经预览管道拿到的 502 页是谁写的：
     *  - 宿主 dsh-mobile-plugin 的失败页（标题「预览未建立」，h1「电脑上这个端口没有服务」/ ECONNREFUSED）→ "absent"
     *    （宿主连不上目标但不是 ECONNREFUSED，例如超时，也归到 absent：端口上同样没有可用服务）
     *  - App 自己 PreviewProxy 写的诊断页（X-Dsh-Preview-Error 头 / DSH-PREVIEW-ERROR 标题）→ "pipe"
     *  - 其它 → null（真正的上游 502）
     */
    fun classify502(text: String, appHeader: String?): String? = when {
        appHeader != null || text.contains("DSH-PREVIEW-ERROR") -> "pipe"
        text.contains("电脑上这个端口没有服务") || text.contains("预览未建立") || text.contains("ECONNREFUSED") -> "absent"
        else -> null
    }

    /** OkHttp 读响应时对端直接关闭（没有任何 HTTP 响应）的典型异常。 */
    fun isEof(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            if (t is java.io.EOFException) return true
            val m = t.message ?: ""
            if (m.contains("unexpected end of stream", true) || m.contains("\\n not found", true) || m.contains("Connection reset", true)) return true
            // 连接刚建立就被关闭时，Windows 可能返回本地化的 WSAECONNABORTED，Android 也可能先写到断管。
            // 不将连接被拒、超时或用户主动关闭的 socket 归入可重试的 EOF。
            if (t is java.net.SocketException && t !is java.net.ConnectException && listOf(
                    "ECONNABORTED", "ECONNRESET", "Broken pipe", "Software caused connection abort",
                    "aborted an established connection", "established connection was aborted", "forcibly closed by the remote host",
                    "中止了一个已建立的连接", "远程主机强迫关闭了一个现有的连接", "连接被重置",
                ).any { m.contains(it, ignoreCase = true) }) return true
            t = t.cause
        }
        return false
    }

    /** 经预览代理（本机端口）访问 hub。阻塞调用，放 IO 线程。 */
    class Client(private val base: String, @Volatile var token: String? = null) {
        private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).proxy(java.net.Proxy.NO_PROXY).build()
        private val slowHttp = http.newBuilder().readTimeout(200, TimeUnit.SECONDS).build()
        private val jsonType = "application/json; charset=utf-8".toMediaType()

        fun call(method: String, path: String, body: Map<String, Any?>? = null, slow: Boolean = false): JsonObject {
            val rb = if (method == "GET" || method == "DELETE") null else (body?.let { jsonOf(*it.toList().toTypedArray()).toString() } ?: "{}").toRequestBody(jsonType)
            val req = Request.Builder().url(base + path).method(method, rb).apply { token?.let { header("x-companion-token", it) } }.build()
            val resp = try { (if (slow) slowHttp else http).newCall(req).execute() } catch (e: java.io.IOException) {
                if (isEof(e)) throw HttpError(0, null, Tr.t("宿主 localhost:${HUB_PORT} 没有回任何 HTTP 响应就关闭了管道", "Host localhost:${HUB_PORT} closed the pipe without any HTTP response"), "eof")
                throw e
            }
            resp.use { r ->
                val text = try { r.body?.string() ?: "" } catch (e: java.io.IOException) {
                    if (isEof(e)) throw HttpError(r.code, null, Tr.t("宿主 localhost:${HUB_PORT} 的响应没传完管道就断了", "The pipe closed before host localhost:${HUB_PORT} finished its response"), "eof")
                    throw e
                }
                val j = parseJsonOrNull(text).obj()
                if (r.code == 502 && text.contains("<html", true)) when (classify502(text, r.header("X-Dsh-Preview-Error"))) {
                    "absent" -> throw HttpError(502, null, Tr.t("宿主上 ${HUB_PORT} 端口没有服务（扩展包未安装或未启动）", "Nothing on port ${HUB_PORT} on the host (companion not installed or not running)"), "absent")
                    "pipe" -> throw HttpError(502, null, Tr.t("加密预览管道没有建立", "The encrypted preview pipe didn't open") +
                        (Regex("<pre>([\\s\\S]*?)</pre>").find(text)?.groupValues?.get(1)?.lineSequence()?.firstOrNull { it.contains("详情") || it.startsWith("Detail") }?.let { "（${it.trim()}）" } ?: ""), "pipe")
                    else -> {}
                }
                if (!r.isSuccessful) throw HttpError(r.code, j, j.str("message").ifBlank { j.str("error") }.ifBlank { "HTTP ${r.code}" })
                return j ?: jsonOf()
            }
        }

        fun status(): Status = try { parseStatus(call("GET", "/api/status")) }
            catch (e: HttpError) { Status(false, error = e.message ?: "", reason = if (e.kind == "http") "error" else e.kind) }
            catch (e: Exception) { Status(false, error = e.message ?: e.javaClass.simpleName, reason = if (isEof(e)) "eof" else "error") }
        fun claim(device: String): String = call("POST", "/api/claim", mapOf("device" to device)).str("token")

        // ---- 多设备（扩展包 1.0.11+）：一次性设备码加入、设备列表 / 移除 ----
        /** 凭设备码认领（扩展包已被别的设备认领时）；码不对 / 过期抛 HttpError(403)，限流 429。 */
        fun claimWithCode(device: String, code: String): String = call("POST", "/api/claim", mapOf("device" to device, "code" to code)).str("token")
        fun devices(): List<JsonObject> = call("GET", "/api/devices").objs("items")
        /** 签发一次性设备码：{code:"ABCD-EFGH", expiresAt}。 */
        fun inviteDevice(): JsonObject = call("POST", "/api/devices/invite")
        fun removeDevice(id: String) { call("DELETE", "/api/devices/$id") }

        fun credentials(): List<JsonObject> = call("GET", "/api/credentials").objs("items")
        fun saveCredential(id: String, site: String, username: String, password: String?, totp: String?, note: String, mode: String): JsonObject =
            call("POST", "/api/credentials", linkedMapOf("id" to id, "site" to site, "username" to username, "note" to note, "mode" to mode).apply { if (mode != "phone") { if (password != null) put("password", password); if (totp != null) put("totp", totp) } })
        fun deleteCredential(id: String) { try { call("DELETE", "/api/credentials/$id") } catch (e: HttpError) { if (e.code != 404) throw e } }
        fun audit(limit: Int = 200): List<JsonObject> = call("GET", "/api/audit?limit=$limit").objs("items")
        fun requests(): List<JsonObject> = call("GET", "/api/requests").objs("items")
        fun respond(id: String, approve: Boolean, username: String? = null, password: String? = null, totpCode: String? = null) {
            call("POST", "/api/requests/$id", mapOf("approve" to approve, "username" to username, "password" to password, "totpCode" to totpCode))
        }
        fun connectors(): List<JsonObject> = call("GET", "/api/connectors").objs("items")
        fun connector(id: String, action: String, body: Map<String, Any?> = emptyMap()): JsonObject = call("POST", "/api/connectors/$id/$action", body)
        fun terminalTicket(): JsonObject = call("POST", "/api/terminal/ticket")

        // ---- Agent 管理 / 协作群（1.0.8+，见 agents-group-api.md）----
        fun agents(): JsonObject = call("GET", "/api/agents")
        fun scanAgents(): JsonObject = call("POST", "/api/agents/scan", slow = true)
        fun saveAgent(body: Map<String, Any?>): JsonObject = call("POST", "/api/agents" + (body["id"]?.toString()?.takeIf { it.isNotBlank() }?.let { "/$it" } ?: ""), body).o("agent") ?: jsonOf()
        fun deleteAgent(id: String) { call("DELETE", "/api/agents/$id") }
        fun testAgent(id: String, prompt: String? = null): JsonObject = call("POST", "/api/agents/$id/test", mapOf("prompt" to prompt), slow = true)
        fun groups(): List<JsonObject> = call("GET", "/api/groups").objs("items")
        fun group(id: String): JsonObject = call("GET", "/api/groups/$id").o("group") ?: jsonOf()
        fun createGroup(goal: String, mode: String, members: List<Pair<String, String>>, cwd: String?, leadAgentId: String?): JsonObject =
            call("POST", "/api/groups", mapOf("goal" to goal, "mode" to mode, "members" to members.map { mapOf("agentId" to it.first, "permission" to it.second) },
                "cwd" to cwd?.ifBlank { null }, "leadAgentId" to leadAgentId)).o("group") ?: jsonOf()
        fun groupEvents(id: String, since: Long): JsonObject = call("GET", "/api/groups/$id/events?since=$since")
        fun cancelGroup(id: String): JsonObject = call("POST", "/api/groups/$id/cancel").o("group") ?: jsonOf()
        fun approveGroup(id: String, itemId: String, allow: Boolean): JsonObject = call("POST", "/api/groups/$id/approve", mapOf("itemId" to itemId, "allow" to allow)).o("group") ?: jsonOf()
        fun deleteGroup(id: String) { call("DELETE", "/api/groups/$id") }
    }

    /** 对照端口：几乎不可能有服务在听（tcpmux），用来测线路能不能把宿主的失败页送回来。 */
    const val CONTROL_PORT = 1

    /**
     * 8932 得到 eof 时做一次对照（v1.1.3）：经同一条线路开一条到「肯定没服务」的端口的管道。
     *  - "route-ok"        对照端口能收到宿主的「端口没有服务」页 → 线路能送回失败页，8932 上确实有进程但没回 HTTP（扩展包卡住/崩溃）
     *  - "route-truncates" 对照端口也是 eof → 当前线路（多半是中转）把管道尾部截掉了，宿主的失败页送不回来；8932 多半只是没装
     *  - "pipe"            对照管道本身都建不起来
     *  - "unknown"         其它
     */
    fun diagnoseEof(api: DshApi, bindHost: String = "127.0.0.1"): String {
        val p = try { api.previewProxy(CONTROL_PORT, preferredLocalPort = 0, bindHost = bindHost) } catch (_: Exception) { return "unknown" }
        return try {
            if (p.probe(8000) != null) return "pipe"
            val st = Client("http://$bindHost:${p.localPort}").status()
            when (st.reason) { "absent" -> "route-ok"; "eof" -> "route-truncates"; "pipe" -> "pipe"; else -> "unknown" }
        } finally { try { p.close() } catch (_: Exception) {} }
    }

    /**
     * 对照结果 → 页面分类（v1.1.6，鸿蒙 1.1.1 classifySilentClose 同口径）：零字节关闭时「可能未安装或未运行」优先，
     * 只有对照证明线路能送回失败页（route-ok）才判为「在运行但不回应」，对照管道建不起来才算线路故障。
     */
    fun eofKind(diagnosis: String): String = when (diagnosis) { "route-ok" -> "noanswer"; "pipe" -> "pipe"; else -> "uncertain" }

    /** 当前设置里 mcp-manager 的 servers.<name>。null = 没有 mcp-manager。 */
    fun findMcp(settings: JsonObject?, name: String): Pair<JsonObject?, Long?>? {
        val ns = settings.objs("namespaces").firstOrNull { it.str("ns") == ServerBrowser.MCP_NS } ?: return null
        return ns.o("value").o("servers").o(name) to ns.longOrNull("revision")
    }

    /** 一键把扩展包的某个 MCP 加到 DSH（写 mcp-manager servers.<name>，即时生效）。返回 null 表示成功。 */
    suspend fun addMcp(api: DshApi, name: String, url: String = mcpUrl(name)): String? {
        val found = findMcp(api.hostSettings(), name)
            ?: return Tr.t("这台宿主的设置里没有 mcp-manager（MCP 管理器没有加载），请在服务器上运行 sudo dsh-companion register-dsh $name 后重启 DSH。",
                "This host's settings have no mcp-manager; on the server run sudo dsh-companion register-dsh $name and restart DSH.")
        val (cur, rev) = found
        if (cur != null && cur.str("url") == url && cur.boolOrNull("enabled") != false) return null
        api.hostSettingsMutate(ServerBrowser.MCP_NS, listOf(DshApi.opSet(listOf("servers", name), mcpEntry(url))), rev)
        return null
    }

    fun mcpAdded(settings: JsonObject?, name: String): Boolean = findMcp(settings, name)?.first?.let { it.str("url") == mcpUrl(name) && it.boolOrNull("enabled") != false } ?: false
}

/** RFC 6238 TOTP（手机端为「只存手机」的凭据现算验证码，只把 6 位码下发给服务器，不下发密钥）。 */
object Totp {
    private const val A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun base32(s: String): ByteArray {
        var bits = 0; var v = 0
        val out = java.io.ByteArrayOutputStream()
        for (ch in s.uppercase().replace(Regex("[\\s=-]"), "")) {
            val i = A.indexOf(ch); require(i >= 0) { "invalid base32" }
            v = (v shl 5) or i; bits += 5
            if (bits >= 8) { out.write((v ushr (bits - 8)) and 0xff); bits -= 8 }
        }
        return out.toByteArray()
    }

    fun code(secretOrUri: String, nowMs: Long = System.currentTimeMillis()): String {
        var secret = secretOrUri.trim(); var digits = 6; var period = 30; var algo = "HmacSHA1"
        if (secret.startsWith("otpauth://", true)) {
            val q = secret.substringAfter('?', "").split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
            secret = q["secret"] ?: ""; q["digits"]?.toIntOrNull()?.let { digits = it }; q["period"]?.toIntOrNull()?.let { period = it }
            when (q["algorithm"]?.uppercase()) { "SHA256" -> algo = "HmacSHA256"; "SHA512" -> algo = "HmacSHA512" }
        }
        val counter = nowMs / 1000 / period
        val msg = java.nio.ByteBuffer.allocate(8).putLong(counter).array()
        val mac = javax.crypto.Mac.getInstance(algo).apply { init(javax.crypto.spec.SecretKeySpec(base32(secret), algo)) }
        val h = mac.doFinal(msg)
        val off = h[h.size - 1].toInt() and 0x0f
        val bin = ((h[off].toInt() and 0x7f) shl 24) or ((h[off + 1].toInt() and 0xff) shl 16) or ((h[off + 2].toInt() and 0xff) shl 8) or (h[off + 3].toInt() and 0xff)
        var p = 1; repeat(digits) { p *= 10 }
        return (bin % p).toString().padStart(digits, '0')
    }

    fun valid(secret: String): Boolean = try { code(secret); true } catch (_: Exception) { false }
}

/** 站点归一化（与服务器 vault.cjs 的 normSite 一致）。 */
fun normSite(s: String): String {
    var x = s.trim().lowercase()
    if (Regex("^[a-z][a-z0-9+.-]*://").containsMatchIn(x)) x = try { java.net.URI(x).host ?: x } catch (_: Exception) { x }
    return x.removePrefix("www.").replace(Regex("[/:].*$"), "")
}
