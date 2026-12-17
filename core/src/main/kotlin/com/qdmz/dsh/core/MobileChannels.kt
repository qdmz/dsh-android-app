package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * 消息通道插件 dsh-mobile-channels（github.com/qdmz/dsh-mobile-channels）的管理 API v1。
 *
 * App 不直连插件：经移动端插件现成的加密转发接口
 *   POST /api/mobile/v1/extension/data  { service, method, path, body: <JSON 字符串> }
 *   → { ok, status, headers, body: <上游 JSON 字符串> }
 * 插件没装（或装了没重启 DSH）时外层 code = service-unknown → [Probe.NotInstalled]，界面显示安装命令而不是报错。
 *
 * 设计成通用：通道类型（kind）全部来自 GET /info 的 kinds[]，新类型（钉钉、Telegram…）自动出现；
 * 已知类型只额外带图标 / 品牌色 / 配置字段表（[ChannelFields]）。
 */
object MobileChannels {
    const val SERVICE = "dsh-mobile-channels"
    const val PREFIX = "/api/dsh-channels/v1"
    /** App 支持的最高管理 API 版本；宿主更高时只读。 */
    const val API_VERSION = 1
    const val REPO_URL = "https://github.com/qdmz/dsh-mobile-channels"
    const val RELEASES_URL = "https://github.com/qdmz/dsh-mobile-channels/releases"
    const val TGZ_URL = "https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.0/dsh-mobile-channels-0.2.0.tgz"
    const val INSTALL_COMMAND = "dsh plugin --profile web add $TGZ_URL --config.strict-dep-builds=false"
}

/** 能力探测结果。 */
sealed interface ChannelsProbe {
    /** 外层 service-unknown：插件没装，或装了没重启 DSH。 */
    data class NotInstalled(val detail: String) : ChannelsProbe
    /** 插件在但 /info 404（旧版或守护进程没跑）。 */
    data class NotRunning(val detail: String) : ChannelsProbe
    data class Ready(val info: ChannelsInfo) : ChannelsProbe
}

data class ChannelKind(
    val kind: String, val label: String, val maturity: String, val login: String,
    val capabilities: Map<String, String>, val externalPackage: String?, val externalIntegration: String?,
    /** 宿主若在 kinds[].fields 里声明了配置字段（将来版本），优先用它。 */
    val declaredFields: List<ChannelField>,
) {
    val external: Boolean get() = externalPackage != null || login == "external"
    val supportsQr: Boolean get() = login == "qr" || login == "both"
    val supportsCredentials: Boolean get() = login == "credentials" || login == "both"
    fun cap(name: String): Boolean = capabilities[name].let { it != null && it != "false" && it != "null" }
}

data class ChannelsInfo(
    val version: String, val apiVersion: Int, val mode: String,
    val kinds: List<ChannelKind>, val features: Set<String>, val pendingApprovals: Int, val approvalMode: String,
    val raw: JsonObject,
) {
    val readOnly: Boolean get() = apiVersion > MobileChannels.API_VERSION
    fun kind(k: String): ChannelKind? = kinds.firstOrNull { it.kind == k }
}

data class ChannelSummary(
    val id: String, val kind: String, val label: String, val enabled: Boolean,
    val state: String, val hint: String, val error: String,
    val windowOpen: Boolean?, val windowExpiresAt: Long,
    val accessMode: String, val owners: Int, val allowed: Int, val pairCodeActive: Boolean,
    val countIn: Long, val countOut: Long, val countErr: Long, val sessions: Int, val pendingApprovals: Int,
    val raw: JsonObject,
)

data class ChannelApproval(
    val id: String, val channelId: String, val sessionId: String, val toolName: String, val reason: String,
    val createdAt: Long, val expiresAt: Long, val outcome: String, val decidedBy: String, val raw: JsonObject,
)

data class ChannelLogin(
    val state: String, val qrContent: String, val expiresAt: Long, val refreshes: Int, val hint: String, val error: String,
) {
    val terminal: Boolean get() = state in setOf("confirmed", "expired", "already_bound", "error", "cancelled")
    val needsPin: Boolean get() = state == "needs_pin"
}

data class ChannelLog(val seq: Long, val ts: Long, val level: String, val channel: String, val event: String, val detail: String)

/** 配置表单里的一个字段。secret = 只写（宿主只回 hasSecrets 字段名，不回明文）。 */
data class ChannelField(
    val key: String, val labelZh: String, val labelEn: String, val secret: Boolean,
    val hintZh: String = "", val hintEn: String = "", val options: List<String> = emptyList(), val required: Boolean = false,
) {
    val label: String get() = Tr.t(labelZh, labelEn)
    val hint: String get() = Tr.t(hintZh, hintEn)
}

/** 已知通道类型的配置字段（来自插件各 adapter 读的 secrets / config 键）。未知类型用通用键值编辑。 */
object ChannelFields {
    private fun s(k: String, zh: String, en: String, hz: String = "", he: String = "", req: Boolean = true) = ChannelField(k, zh, en, true, hz, he, required = req)
    private fun c(k: String, zh: String, en: String, hz: String = "", he: String = "", opts: List<String> = emptyList()) = ChannelField(k, zh, en, false, hz, he, opts)

    private val table: Map<String, List<ChannelField>> = mapOf(
        "wecom" to listOf(
            s("botId", "Bot ID", "Bot ID", "企业微信智能机器人（长连接模式）的 BotID", "WeCom AI bot (long-connection mode) BotID"),
            s("secret", "Secret", "Secret"),
            c("welcome", "进入会话欢迎语", "Welcome message", "可选", "Optional"),
        ),
        "feishu" to listOf(
            s("appId", "App ID", "App ID", "飞书开放平台自建应用凭证", "Feishu/Lark custom app credentials"),
            s("appSecret", "App Secret", "App Secret"),
            c("domain", "区域", "Region", "feishu = 飞书（国内），lark = Lark（海外）", "feishu = China, lark = international", listOf("feishu", "lark")),
        ),
        "wechat" to listOf(
            c("routeTag", "路由标签（可选）", "Route tag (optional)", "一般留空", "Usually empty"),
        ),
        "dingtalk" to listOf(
            s("appKey", "AppKey（Client ID）", "AppKey (Client ID)", "钉钉开放平台应用的 Stream 模式机器人", "DingTalk app robot in Stream mode"),
            s("appSecret", "AppSecret（Client Secret）", "AppSecret (Client Secret)"),
            c("robotCode", "robotCode（可选）", "robotCode (optional)", "默认同 AppKey", "Defaults to AppKey"),
        ),
        "telegram" to listOf(
            s("botToken", "Bot Token", "Bot token", "在 @BotFather 创建机器人得到", "From @BotFather"),
            c("proxy", "代理（可选）", "Proxy (optional)", "http:// https:// socks5:// socks5h://，可带 user:pass@（密码由插件转存为凭据，之后显示为 ***@主机:端口）。中国大陆服务器需要。从未设置时用宿主环境变量 DSH_CHANNELS_TELEGRAM_PROXY；清空后保存 = 直连", "http:// https:// socks5:// socks5h://, user:pass@ allowed (the plugin moves the password into secrets and then shows ***@host:port). Needed on mainland-China servers. Never set = the host's DSH_CHANNELS_TELEGRAM_PROXY; clearing it and saving = direct"),
            c("parseMode", "消息格式", "Message format", "html = 渲染 Markdown（默认），plain = 纯文本", "html = render Markdown (default), plain = plain text", listOf("html", "plain")),
        ),
        "yuanbao" to listOf(
            s("appKey", "AppID", "AppID", "元宝 App「派 → 我的 Bot」里复制", "From the Yuanbao app: Pai → My Bot"),
            s("appSecret", "AppSecret", "AppSecret"),
        ),
    )

    /** 测试推送的接收人字段（第一个为默认）。 */
    fun targetKeys(kind: String): List<String> = when (normalize(kind)) {
        "telegram" -> listOf("chatId", "userId")
        "feishu" -> listOf("chatId", "openId")
        "dingtalk", "wecom" -> listOf("userId", "chatId")
        "wechat" -> listOf("userId")
        else -> listOf("userId", "chatId", "openId")
    }

    fun known(kind: String): Boolean = table.containsKey(normalize(kind))

    /** 宿主声明的优先；否则内置表；都没有返回空（界面改用通用键值编辑）。 */
    fun forKind(k: ChannelKind?, kind: String): List<ChannelField> =
        k?.declaredFields?.takeIf { it.isNotEmpty() } ?: table[normalize(kind)] ?: emptyList()

    fun normalize(kind: String): String = when (kind) { "wechat-clawbot", "wechat-ilink", "clawbot" -> "wechat"; else -> kind }
}

/** 管理 API 客户端（经移动端插件的 extension/data 转发）。 */
class MobileChannelsApi(private val api: DshApi, private val service: String = MobileChannels.SERVICE) {

    /** 发一条请求，返回上游 JSON；失败抛 [ApiError]（endpoint = "channels" + path）。 */
    suspend fun call(method: String, path: String, body: JsonObject? = null): JsonObject {
        val full = if (path.startsWith("/api/")) path else MobileChannels.PREFIX + path
        val req = jsonOf("service" to service, "method" to method, "path" to full,
            "body" to (if (method == "GET" || method == "DELETE" && body == null) null else (body ?: JsonObject(emptyMap())).toString()),
            "contentType" to if (method == "GET") null else "application/json")
        val outer = try { api.raw("POST", "/extension/data", emptyList(), req) } catch (e: ApiError) {
            // ApiClient 见到外层 ok:false 就抛错；把原包交给 unwrap 取出 status / code / message
            val d = e.details
            if (d != null && d.boolOrNull("ok") == false && d.containsKey("status")) unwrap(d, path)
            e.endpoint = "extension/data → $path"; throw e
        }
        return unwrap(outer, path)
    }

    companion object {
        /** 解外层 {ok,status,body} 与上游 {ok:false,error}。纯函数，便于单测。 */
        fun unwrap(outer: JsonObject, path: String): JsonObject {
            val tag = "channels $path"
            if (outer.boolOrNull("ok") == false) {
                val code = outer.str("code").ifBlank { parseJsonOrNull(outer.str("body")).obj().str("code") }
                val msg = outer.str("message").ifBlank { parseJsonOrNull(outer.str("body")).obj().str("message") }
                throw ApiError(outer.int("status"), code, msg.ifBlank { code }).also { it.endpoint = tag }
            }
            val status = outer.int("status", 200)
            val text = outer.str("body").trim()
            val inner = if (text.startsWith("{")) parseJsonOrNull(text).obj() else null
            if (status >= 400 || inner == null || inner.boolOrNull("ok") == false) {
                val eo = inner.o("error")
                val code = eo.str("code").ifBlank { inner.str("code") }.ifBlank { if (status == 404) "not-found" else if (status == 0) "upstream-unreachable" else "" }
                val msg = eo.str("message").ifBlank { inner.str("message") }.ifBlank { if (inner == null && text.isNotEmpty()) text.take(160) else Tr.t("请求失败（HTTP $status）", "Request failed (HTTP $status)") }
                throw ApiError(status, code, msg).also { it.endpoint = tag; if (inner == null) it.endpoint += " (non-JSON)" }
            }
            return inner
        }

        fun parseInfo(j: JsonObject): ChannelsInfo = ChannelsInfo(
            version = j.str("version"), apiVersion = j.int("apiVersion", 1), mode = j.str("mode"),
            kinds = j.objs("kinds").map { parseKind(it) }.filter { it.kind.isNotBlank() && it.kind != "mock" && it.kind != "base" },
            features = j.strs("features").toSet(), pendingApprovals = j.o("approvals").int("pending"), approvalMode = j.o("approvals").str("mode"), raw = j,
        )

        fun parseKind(k: JsonObject): ChannelKind {
            val caps = k.o("capabilities")?.mapValues { (_, v) -> prim(v) } ?: emptyMap()
            val fields = k.objs("fields").mapNotNull { f ->
                val key = f.str("key").ifBlank { f.str("name") }
                if (key.isBlank()) null else {
                    val lz = f.str("label").ifBlank { key }
                    ChannelField(key, f.str("labelZh").ifBlank { lz }, f.str("labelEn").ifBlank { lz }, f.bool("secret"),
                        f.str("hint"), f.str("hintEn").ifBlank { f.str("hint") }, f.strs("options"), f.bool("required"))
                }
            }
            return ChannelKind(k.str("kind"), k.str("label").ifBlank { k.str("kind") }, k.str("maturity"), k.str("login"), caps,
                k.o("external")?.str("package")?.ifBlank { null }, k.o("external")?.str("integration")?.ifBlank { null }, fields)
        }

        fun parseChannel(c: JsonObject): ChannelSummary {
            val st = c.o("status"); val w = st.o("window"); val ac = c.o("access"); val cn = c.o("counters")
            return ChannelSummary(c.str("id"), c.str("kind"), c.str("label").ifBlank { c.str("id") }, c.bool("enabled"),
                st.str("state").ifBlank { "stopped" }, st.str("hint"), st.str("error"),
                w?.boolOrNull("open"), w.long("expiresAt"),
                ac.str("mode"), ac.int("owners"), ac.int("allowed"), ac.bool("pairCodeActive"),
                cn.long("in"), cn.long("out"), cn.long("err"), c.int("sessions"), c.int("pendingApprovals"), c)
        }

        fun parseApproval(a: JsonObject) = ChannelApproval(a.str("id"), a.str("channelId"), a.str("sessionId"), a.str("toolName"), a.str("reason"),
            a.long("createdAt"), a.long("expiresAt"), a.str("outcome"), a.str("decidedBy"), a)

        fun parseLogin(j: JsonObject?): ChannelLogin? {
            val l = j?.o("login") ?: return null
            return ChannelLogin(l.str("state"), l.str("qrContent").ifBlank { l.str("url") }, l.long("expiresAt"), l.int("refreshes"), l.str("hint"), l.str("error"))
        }

        fun parseLog(l: JsonObject): ChannelLog {
            val skip = setOf("seq", "ts", "level", "channel", "event")
            val detail = l.filterKeys { it !in skip }.entries.joinToString("  ") { (k, v) -> "$k=${v.display()}" }
            return ChannelLog(l.long("seq"), l.long("ts"), l.str("level"), l.str("channel"), l.str("event"), detail)
        }

        private fun prim(v: JsonElement): String = when (v) { is JsonPrimitive -> v.booleanOrNull?.toString() ?: v.content; JsonNull -> "null"; else -> v.toString() }
    }

    /* ── 能力探测 ── */
    suspend fun probe(): ChannelsProbe = try {
        ChannelsProbe.Ready(parseInfo(call("GET", "/info")))
    } catch (e: ApiError) {
        when {
            e.code == "service-unknown" -> ChannelsProbe.NotInstalled(e.chip + " " + e.hostMessage)
            e.httpStatus == 404 || e.code == "not-found" || e.code == "upstream-unreachable" -> ChannelsProbe.NotRunning(e.chip + " " + e.hostMessage)
            else -> throw e
        }
    }

    /* ── 通道 ── */
    suspend fun channels(): List<ChannelSummary> = call("GET", "/channels").objs("channels").map { parseChannel(it) }
    suspend fun channel(id: String): JsonObject = call("GET", "/channels/${enc(id)}")
    suspend fun create(kind: String, label: String?, config: Map<String, String>, secrets: Map<String, String>, enable: Boolean): JsonObject =
        call("POST", "/channels", jsonOf("kind" to kind, "label" to label?.ifBlank { null },
            "config" to config.takeIf { it.isNotEmpty() }, "secrets" to secrets.takeIf { it.isNotEmpty() }, "enable" to enable))
    suspend fun update(id: String, label: String?, config: Map<String, String>?, secrets: Map<String, String>?): JsonObject =
        call("PATCH", "/channels/${enc(id)}", jsonOf("label" to label, "config" to config?.takeIf { it.isNotEmpty() }, "secrets" to secrets?.takeIf { it.isNotEmpty() }))
    suspend fun delete(id: String) = call("DELETE", "/channels/${enc(id)}")
    suspend fun setEnabled(id: String, enabled: Boolean) = call("POST", "/channels/${enc(id)}/${if (enabled) "enable" else "disable"}")
    /** targetKey：userId / chatId / openId（各通道支持哪种见 [ChannelFields.targetKeys]）；target 空 = 省略（微信 = 主人）。 */
    suspend fun test(id: String, targetKey: String, target: String?, text: String) =
        call("POST", "/channels/${enc(id)}/test", jsonOf("target" to target?.trim()?.ifBlank { null }?.let { mapOf(targetKey to it) }, "text" to text))

    /* ── 扫码登录 ── */
    suspend fun loginStart(id: String) = parseLogin(call("POST", "/channels/${enc(id)}/login"))
    suspend fun loginPoll(id: String) = parseLogin(call("GET", "/channels/${enc(id)}/login"))
    suspend fun loginPin(id: String, pin: String) = parseLogin(call("POST", "/channels/${enc(id)}/login/pin", jsonOf("pin" to pin)))
    suspend fun loginCancel(id: String) = call("DELETE", "/channels/${enc(id)}/login")

    /* ── 准入 / 配对码 ── */
    suspend fun pairCode(id: String): JsonObject = call("POST", "/channels/${enc(id)}/pair-code", jsonOf()).o("pair") ?: jsonOf()
    /** 回 {mode, groupMode, allow[], ownerIds[], names{}}（宿主外包一层 access）。 */
    suspend fun access(id: String): JsonObject = call("GET", "/channels/${enc(id)}/access").let { it.o("access") ?: it }
    suspend fun setAccess(id: String, access: JsonObject) = call("PUT", "/channels/${enc(id)}/access", access)

    /* ── 审批 / 会话 / 日志 / 集成 ── */
    suspend fun approvals(channel: String? = null): Pair<List<ChannelApproval>, List<ChannelApproval>> {
        val j = call("GET", "/approvals" + (channel?.let { "?channel=${enc(it)}" } ?: ""))
        return j.objs("approvals").map { parseApproval(it) } to j.objs("recent").map { parseApproval(it) }
    }
    suspend fun decide(approvalId: String, approve: Boolean) = call("POST", "/approvals/${enc(approvalId)}", jsonOf("decision" to if (approve) "approve" else "reject"))
    suspend fun sessions(channel: String) = call("GET", "/sessions?channel=${enc(channel)}").objs("sessions")
    suspend fun logs(channel: String? = null, after: Long? = null, limit: Int = 100): List<ChannelLog> {
        val q = listOfNotNull(channel?.let { "channel=${enc(it)}" }, after?.let { "after=$it" }, "limit=$limit").joinToString("&")
        return call("GET", "/logs?$q").objs("logs").map { parseLog(it) }
    }
    suspend fun integration(id: String): JsonObject = call("GET", "/integrations/${enc(id)}").o("integration") ?: jsonOf()

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
