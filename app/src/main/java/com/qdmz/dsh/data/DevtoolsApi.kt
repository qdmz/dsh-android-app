package com.qdmz.dsh.data

import com.qdmz.dsh.core.ApiError
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.Tr
import com.qdmz.dsh.core.boolOrNull
import com.qdmz.dsh.core.display
import com.qdmz.dsh.core.int
import com.qdmz.dsh.core.jsonOf
import com.qdmz.dsh.core.o
import com.qdmz.dsh.core.objs
import com.qdmz.dsh.core.obj
import com.qdmz.dsh.core.parseJsonOrNull
import com.qdmz.dsh.core.str
import kotlinx.serialization.json.JsonObject

/**
 * 独立扩展 dsh-mobile-devtools 的客户端（一期第二版：数据库 / 代码搜索 / 服务器浏览器增强）。
 *
 * 与消息通道同口径：App 不直连扩展，经移动端插件的 extension/data 转发，
 * service = dsh-mobile-devtools，path = 扩展自己的路由（前缀见 [PREFIX]），
 * 回包外层是 { ok, status, headers, body }，body 是扩展响应的 JSON 文本；
 * 业务错误形状 { ok: false, error: { code, message } }，通道错误（扩展没装 =
 * service-unknown、设备缺权限 = permission-denied）在外层 code。
 * 失败统一抛 [ApiError]，界面用 code == "service-unknown" 判「宿主未装 devtools 扩展」降级。
 */
class DevtoolsApi(private val api: DshApi) {

    /** 发一条请求，返回扩展回的 JSON 对象；失败抛 [ApiError]（endpoint = "devtools " + 路径）。 */
    suspend fun call(method: String, path: String, body: JsonObject? = null): JsonObject {
        val full = if (path.startsWith("/")) path else "$PREFIX/$path"
        val req = jsonOf(
            "service" to SERVICE, "method" to method, "path" to full,
            "body" to if (method == "GET") null else (body ?: JsonObject(emptyMap())).toString(),
            "contentType" to if (method == "GET") null else "application/json",
        )
        val outer = try {
            api.raw("POST", "/extension/data", emptyList(), req)
        } catch (e: ApiError) {
            // ApiClient 见到外层 ok:false 就抛错；把原包交给 unwrap 取出 status / code / message
            val d = e.details
            if (d != null && d.boolOrNull("ok") == false && d.containsKey("status")) unwrap(d, path)
            e.endpoint = "extension/data → $path"; throw e
        }
        return unwrap(outer, path)
    }

    /* ── 数据库 ── */

    /** 连接清单：{ connections: [{ id, name, type, path?, host?, port?, database?, user?, credentialRef? }] }（不回密码）。 */
    suspend fun dbConnections() = call("GET", "db/connections")

    /** 新增连接。密码不经手机：只传 credentialRef（宿主 Companion 凭据库里的引用名），宿主连接时自己取。 */
    suspend fun dbConnectionCreate(
        name: String, type: String, path: String? = null, host: String? = null, port: Int? = null,
        database: String? = null, user: String? = null, credentialRef: String? = null,
    ) = call("POST", "db/connections", jsonOf(
        "name" to name, "type" to type,
        "path" to path?.trim()?.ifBlank { null }, "host" to host?.trim()?.ifBlank { null },
        "port" to port, "database" to database?.trim()?.ifBlank { null },
        "user" to user?.trim()?.ifBlank { null }, "credentialRef" to credentialRef?.trim()?.ifBlank { null },
    ))

    suspend fun dbConnectionDelete(id: String) = call("POST", "db/connections/delete", jsonOf("id" to id))

    /** 表清单：{ tables: [{ name, … }] }。 */
    suspend fun dbTables(connectionId: String) = call("POST", "db/tables", jsonOf("connectionId" to connectionId))

    /** 表结构：{ columns: [{ name, type, nullable?, primaryKey?, … }] }。 */
    suspend fun dbSchema(connectionId: String, table: String) =
        call("POST", "db/schema", jsonOf("connectionId" to connectionId, "table" to table))

    /** 执行 SQL：回 { columns, rows, truncated }。 */
    suspend fun dbQuery(connectionId: String, sql: String, limit: Int) =
        call("POST", "db/query", jsonOf("connectionId" to connectionId, "sql" to sql, "limit" to limit))

    /** 导出 CSV：回 { csv }。 */
    suspend fun dbExport(connectionId: String, sql: String, limit: Int? = null) =
        call("POST", "db/export", jsonOf("connectionId" to connectionId, "sql" to sql, "limit" to limit))

    /* ── 代码搜索 ── */

    /** 回 { results: [{ path, line, text }], truncated }。type = 文件类型/扩展名过滤，dir = 子目录过滤，空 = 不过滤。 */
    suspend fun search(workspaceId: String, q: String, type: String = "", dir: String = "", limit: Int = 200): JsonObject {
        val query = listOf(
            "workspaceId" to workspaceId, "q" to q,
            "type" to type.trim().ifBlank { null }, "dir" to dir.trim().ifBlank { null },
            "limit" to limit.toString(),
        ).mapNotNull { (k, v) -> v?.let { "$k=${enc(it)}" } }.joinToString("&")
        return call("GET", "search?$query")
    }

    /* ── 服务器浏览器增强 ── */

    /** 在服务器浏览器当前页执行 JS：回 { result }（形状以宿主为准，界面宽松显示）。 */
    suspend fun browserEval(expression: String) = call("POST", "browser/eval", jsonOf("expression" to expression))

    /** 控制台日志：{ entries: [{ level, text, … }] }。 */
    suspend fun browserConsole() = call("GET", "browser/console")

    /** 网络请求：{ entries: [{ method, url, status, … }] }。 */
    suspend fun browserNetwork() = call("GET", "browser/network")

    /** Cookie 清单：{ cookies: [{ name, value, domain, path, … }] }。 */
    suspend fun browserCookies() = call("GET", "browser/cookies")

    suspend fun browserCookieDelete(name: String, domain: String, path: String) =
        call("POST", "browser/cookies/delete", jsonOf("name" to name, "domain" to domain, "path" to path))

    /* ── Gitee / GitHub 一键克隆 + SSH 密钥（扩展 0.3.3） ── */

    /** 克隆到宿主机 ~/code/<repo>：成功回 { path, via, head }；已存在抛 ALREADY_CLONED（details 带 path），私有仓抛 AUTH_FAILED（details 带 publicKey/settingsUrl）。 */
    suspend fun giteeClone(owner: String, repo: String) =
        call("POST", "gitee/clone", jsonOf("owner" to owner, "repo" to repo))

    suspend fun githubClone(owner: String, repo: String) =
        call("POST", "github/clone", jsonOf("owner" to owner, "repo" to repo))

    /** 两平台钥匙状态：{ platforms: { gitee: { exists, publicKey, fingerprint, settingsUrl }, github: {...} } }。 */
    suspend fun sshStatus() = call("GET", "ssh/status")

    suspend fun sshGenerate(platform: String) =
        call("POST", "ssh/generate", jsonOf("platform" to platform))

    /** 回 { authorized, detail, settingsUrl }。 */
    suspend fun sshTest(platform: String) =
        call("POST", "ssh/test", jsonOf("platform" to platform))

    companion object {
        const val SERVICE = "dsh-mobile-devtools"
        const val PREFIX = "/api/dsh-mobile-devtools"

        /** 宿主没装 devtools 扩展（或装了没重启 DSH）：界面降级提示，不当网络错误重试。 */
        fun isNotInstalled(e: Throwable?): Boolean = (e as? ApiError)?.code == "service-unknown"

        /** 解外层 { ok, status, body } 与上游 { ok: false, error: { code, message } }。纯函数，便于单测。 */
        fun unwrap(outer: JsonObject, path: String): JsonObject {
            val tag = "devtools $path"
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
                val code = eo.str("code").ifBlank { inner.str("code") }
                    .ifBlank { if (status == 404) "not-found" else if (status == 0) "upstream-unreachable" else "" }
                val msg = eo.str("message").ifBlank { inner.str("message") }
                    .ifBlank { if (inner == null && text.isNotEmpty()) text.take(160) else Tr.t("请求失败（HTTP $status）", "Request failed (HTTP $status)") }
                // details 带上整个 error 对象：克隆的 path / publicKey / settingsUrl 在里面（扩展 0.3.3 起）。
                throw ApiError(status, code, msg, eo).also { it.endpoint = tag; if (inner == null) it.endpoint += " (non-JSON)" }
            }
            return inner
        }

        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}

/** 宽松取清单：依次认几个常见键名（connections / tables / entries / cookies / items / results），都没有回空。 */
fun JsonObject?.devtoolsList(vararg keys: String): List<JsonObject> {
    for (k in keys) {
        val v = objs(k)
        if (v.isNotEmpty()) return v
    }
    return emptyList()
}

/** 任意 JSON 值转单行显示文本（对象/数组压成 JSON 文本，NULL 回空串由调用方区分）。 */
fun devtoolsCellText(v: kotlinx.serialization.json.JsonElement?): String =
    v.display().replace('\n', ' ').replace('\r', ' ')
