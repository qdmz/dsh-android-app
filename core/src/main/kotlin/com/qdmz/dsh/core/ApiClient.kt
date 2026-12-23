package com.qdmz.dsh.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

const val API_PREFIX = "/api/mobile/v1"

/** /file/read 等分块信封下载解开后的结果。 */
class FileBytes(val bytes: ByteArray, val mediaType: String, val fileSize: Long, val truncated: Boolean, val fileName: String = "")

/**
 * 协议 v2 业务请求客户端（契约 §2）。每条请求：
 *  1. 明文 JSON 用 up 密钥封成 { v:2, c } 信封（AAD = v2|up|METHOD|PATH）；GET 无 body，签名对空字节算；
 *  2. 私密查询参数（path/query/refs）封进 X-Dsh-Params（AAD = v2|params|ts|nonce），其余留在 URL；
 *  3. 签名对线上密文字节算：HMAC-SHA256(sig, 规范串) → X-Dsh-Sig；
 *  4. 回包信封 { v:2, n, c } 用 down 密钥解，AAD 绑本次请求的 ts/nonce；列表类是外层明文 + 内层 env；
 *  5. 错误响应永远明文，直接解析，不尝试解封。
 * 通道：候选地址按序试（局域网优先、中转兜底），最近成功的记为 activeCandidate。
 */
class ApiClient(
    session: HostSession,
    private val identity: DeviceIdentity,
    private val appVersion: String = "1.0.0",
    private val platform: String = "Android",
    private val onSessionChanged: (HostSession) -> Unit = {},
    httpClient: OkHttpClient? = null,
) {
    @Volatile
    var session: HostSession = session
        private set

    private val keys: E2ee.SessionKeys by lazy { E2ee.deriveSessionKeys(Bytes.b64urlDecode(identity.deviceKey)) }

    private val http: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val streamHttp: OkHttpClient by lazy {
        http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.MILLISECONDS).build()
    }

    private val deviceModel: String = try {
        val c = Class.forName("android.os.Build")
        "${c.getField("MANUFACTURER").get(null)} ${c.getField("MODEL").get(null)}"
    } catch (_: Throwable) { "JVM" }

    private fun now(): Long = System.currentTimeMillis() + session.clockOffsetMs

    private fun updateSession(s: HostSession) {
        session = s
        onSessionChanged(s)
    }

    fun replaceCandidates(list: List<ConnectCandidate>) {
        if (list.isEmpty()) return
        val cur = session.candidates.getOrNull(session.activeCandidate)?.url
        val idx = list.indexOfFirst { it.url == cur }.coerceAtLeast(0)
        updateSession(session.copy(candidates = list, activeCandidate = idx))
    }

    class Built(
        val url: String, val headers: Headers, val body: ByteArray?, val contentType: String?,
        val ts: Long, val nonce: String, val path: String, val method: String,
    )

    /** 组装一条已签名请求（普通请求、SSE、分块下载、二进制上传共用同一口径）。 */
    fun build(
        method: String, path: String, base: String,
        publicQuery: List<Pair<String, String>> = emptyList(),
        privateParams: JsonObject? = null,
        body: JsonObject? = null,
        binary: ByteArray? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Built {
        val query = if (publicQuery.isEmpty()) "" else "?" + publicQuery.joinToString("&") { "${encodeComponent(it.first)}=${encodeComponent(it.second)}" }
        val ts = now()
        val nonce = Bytes.b64urlEncode(E2ee.randomBytes(16))
        var bodyBytes = ByteArray(0)
        var contentType: String? = null
        if (binary != null) {
            bodyBytes = binary
            contentType = "application/octet-stream"
        } else if (body != null) {
            val sealed = E2ee.seal(keys.up, Bytes.utf8(body.toString()), E2ee.upAad(method, path))
            bodyBytes = Bytes.utf8("{\"v\":2,\"c\":\"${Bytes.b64Encode(sealed)}\"}")
            contentType = "application/json"
        }
        val canonical = E2ee.canonicalString(method, path, query, ts, nonce, bodyBytes)
        val sig = E2ee.signRequest(keys.sig, canonical)
        val hb = Headers.Builder()
            .add("X-Dsh-Proto", "2")
            .add("X-Dsh-Instance", session.instanceId)
            .add("X-Dsh-Device-Credential", session.credential)
            .add("X-Dsh-Platform", platform)
            .add("X-Dsh-App-Version", appVersion)
            .add("X-Dsh-Key-Id", identity.keyId)
            .add("X-Dsh-Ts", ts.toString())
            .add("X-Dsh-Nonce", nonce)
            .add("X-Dsh-Sig", sig)
        if (session.deviceId.isNotEmpty()) hb.add("X-Dsh-Device", session.deviceId)
        // 设备名/机型只用于展示；非 ASCII 的值不进头（中转与 Node 对 UTF-8 头的处理不一致）
        if (identity.deviceName.all { it.code in 0x20..0x7e }) hb.add("X-Dsh-Device-Name", identity.deviceName)
        if (deviceModel.all { it.code in 0x20..0x7e }) hb.add("X-Dsh-Device-Model", deviceModel)
        if (privateParams != null) {
            val sp = E2ee.seal(keys.up, Bytes.utf8(privateParams.toString()), E2ee.paramsAad(ts, nonce))
            hb.add("X-Dsh-Params", Bytes.b64Encode(sp))
        }
        extraHeaders.forEach { (k, v) -> hb.add(k, v) }
        return Built(base + path + query, hb.build(), if (binary != null || body != null) bodyBytes else null, contentType, ts, nonce, path, method)
    }

    private fun toRequest(b: Built): Request {
        val rb = Request.Builder().url(b.url.toHttpUrl()).headers(b.headers)
        if (b.method == "GET") rb.get() else rb.method(b.method, (b.body ?: ByteArray(0)).toRequestBody(b.contentType?.toMediaType()))
        return rb.build()
    }

    private fun openEnvelope(env: JsonObject, method: String, path: String, ts: Long, nonce: String): JsonObject {
        if (env["z"] != null) throw ApiError(0, "compressed-unsupported", Tr.t("宿主返回了压缩信封", "The host returned a compressed envelope"))
        val n = env.str("n"); val c = env.str("c")
        if (n.isEmpty() || c.isEmpty()) throw ApiError(0, "bad-envelope", Tr.t("响应信封缺少 n/c 字段", "Response envelope is missing the n/c fields"))
        val plain = try {
            E2ee.open(keys.down, Bytes.b64urlDecode(n) + Bytes.b64Decode(c), E2ee.downAad(method, path, ts, nonce))
        } catch (e: Exception) {
            throw ApiError(0, "e2ee-open-failed", Tr.t("响应解封失败：${e.message ?: e.javaClass.simpleName}", "Failed to decrypt response: ${e.message ?: e.javaClass.simpleName}"))
        }
        return parseJsonOrNull(Bytes.utf8(plain)).obj() ?: throw ApiError(0, "bad-response", Tr.t("响应明文不是 JSON 对象", "Decrypted response is not a JSON object"))
    }

    private fun toApiError(status: Int, json: JsonObject?, raw: String): ApiError {
        if (json != null) {
            val err = json["error"]
            if (err.prim()?.isString == true) return ApiError(status, json.str("code"), err.prim()!!.content, json)
            val eo = err.obj()
            if (eo != null) return ApiError(status, eo.str("code"), eo.str("message").ifEmpty { Tr.t("请求失败（HTTP $status）", "Request failed (HTTP $status)") }, eo)
            if (json.str("code").isNotEmpty()) return ApiError(status, json.str("code"), Tr.t("请求失败（HTTP $status ${json.str("code")}）", "Request failed (HTTP $status ${json.str("code")})"), json)
        }
        return ApiError(status, "", if (raw.isNotBlank()) raw.take(200) else Tr.t("请求失败（HTTP $status）", "Request failed (HTTP $status)"))
    }

    private fun serverTimeOf(json: JsonObject?): Long =
        json.long("serverTime").takeIf { it > 0 } ?: json.o("error").long("serverTime").takeIf { it > 0 }
        ?: json.o("error").o("extra").long("serverTime")

    private inline fun <T> overCandidates(block: (idx: Int, base: String) -> T): T {
        val s = session
        val total = s.candidates.size
        if (total == 0) throw ApiError(0, "network", Tr.t("没有可用的连接地址", "No connection address available"))
        var lastErr = ""
        for (step in 0 until total) {
            val idx = (s.activeCandidate + step) % total
            val base = s.candidates[idx].url
            // 明文策略（CleartextPolicy）：会话候选是配对时登记的地址，明文只对这类配对主机放行；
            // 协议不是 http(s) 或地址带账号密码的候选直接跳过，不发请求。
            if (!CleartextPolicy.isAllowedHostUrl(base, pairedCandidate = true)) {
                lastErr = Tr.t("$base: 地址不合规，已跳过", "$base: address not allowed, skipped")
                continue
            }
            try {
                val r = block(idx, base)
                if (idx != session.activeCandidate) updateSession(session.copy(activeCandidate = idx))
                return r
            } catch (e: IOException) {
                lastErr = Tr.t("${base}: ${e.message ?: "网络不通"}", "${base}: ${e.message ?: "network unreachable"}")
            }
        }
        throw ApiError(0, "network", Tr.t("所有连接地址都拨不通（最后错误：$lastErr）", "All connection addresses failed (last error: $lastErr)"))
    }

    /** 同步发一条业务请求，返回解封后的明文对象。通道不通换下一条；HTTP 错误不换通道。 */
    fun requestBlocking(
        method: String, path: String,
        query: List<Pair<String, String>> = emptyList(),
        privateParams: JsonObject? = null,
        body: JsonObject? = null,
        retriedSkew: Boolean = false,
        retriedTransient: Boolean = false,
    ): JsonObject {
        try {
            return requestOnce(method, path, query, privateParams, body, retriedSkew)
        } catch (e: ApiError) {
            if (e.endpoint.isEmpty()) e.endpoint = path.removePrefix(API_PREFIX)
            // 只读请求遇到中转超时（502/504）或宿主服务刚起来（503）时自动再试一次：
            // 冷启动的宿主第一次 listBundles / settings.describe 可能超过中转的等待上限。
            if (!retriedTransient && method == "GET" && e.httpStatus in setOf(502, 503, 504)) {
                Thread.sleep(1500)
                return requestBlocking(method, path, query, privateParams, body, retriedSkew, true)
            }
            throw e
        }
    }

    private fun requestOnce(
        method: String, path: String,
        query: List<Pair<String, String>>,
        privateParams: JsonObject?,
        body: JsonObject?,
        retriedSkew: Boolean,
    ): JsonObject {
        var built: Built? = null
        val (status, text) = overCandidates { _, base ->
            val b = build(method, path, base, query, privateParams, body)
            built = b
            http.newCall(toRequest(b)).execute().use { it.code to (it.body?.string() ?: "") }
        }
        val b = built!!
        var json = parseJsonOrNull(text).obj()
        if (status >= 400) {
            // 个别业务错误（宿主 handler 回的 4xx）也会被守卫封成信封：先尝试解开再读错误
            if (json != null && json.int("v") == 2 && json.str("c").isNotEmpty()) {
                json = try { openEnvelope(json, method, path, b.ts, b.nonce) } catch (_: Exception) { json }
            }
            val err = toApiError(status, json, text)
            if (err.code == "e2ee-clock-skew" && !retriedSkew) {
                val st = serverTimeOf(json)
                if (st > 0) {
                    updateSession(session.copy(clockOffsetMs = st - System.currentTimeMillis()))
                    return requestOnce(method, path, query, privateParams, body, true)
                }
            }
            throw err
        }
        if (json == null) throw ApiError(status, "bad-response", Tr.t("宿主回包不是合法 JSON（${text.length} 字节）：${text.take(80)}", "The host's response is not valid JSON (${text.length} bytes): ${text.take(80)}"))
        if (json.boolOrNull("ok") == false) throw toApiError(status, json, text)
        val env = json.o("env")
        if (env != null) {
            val inner = openEnvelope(env, method, path, b.ts, b.nonce)
            return buildJsonObject {
                json.forEach { (k, v) -> if (k != "env") put(k, v) }
                inner.forEach { (k, v) -> put(k, v) }
            }
        }
        if (json.int("v") == 2 && json.str("c").isNotEmpty()) return openEnvelope(json, method, path, b.ts, b.nonce)
        return json
    }

    suspend fun request(
        method: String, path: String,
        query: List<Pair<String, String>> = emptyList(),
        privateParams: JsonObject? = null,
        body: JsonObject? = null,
    ): JsonObject = withContext(Dispatchers.IO) { requestBlocking(method, path, query, privateParams, body) }

    suspend fun get(endpoint: String, vararg query: Pair<String, String?>, private: JsonObject? = null): JsonObject =
        request("GET", API_PREFIX + endpoint, query.filter { it.second != null }.map { it.first to it.second!! }, private)

    suspend fun post(endpoint: String, body: JsonObject = JsonObject(emptyMap()), vararg query: Pair<String, String?>): JsonObject =
        request("POST", API_PREFIX + endpoint, query.filter { it.second != null }.map { it.first to it.second!! }, null, body)

    /* ── 分块信封下载（/file/read、/session/file） ── */

    /**
     * 块形状：[4 字节大端长度][12 字节 nonce][密文 + 16 字节 tag]，长度只算「密文 + tag」；
     * 每块 AAD = fileAad(签名路径, 本次请求 nonce, 块序号)，块序号从 1 起。错误响应仍是明文 JSON。
     */
    fun requestFileChunksBlocking(path: String, body: JsonObject?, retriedSkew: Boolean = false,
                                  method: String = "POST", query: List<Pair<String, String>> = emptyList()): FileBytes {
        data class Raw(val status: Int, val bytes: ByteArray, val headers: Headers, val built: Built)
        val raw = overCandidates { _, base ->
            val b = build(method, path, base, query, body = if (method == "GET") null else (body ?: JsonObject(emptyMap())))
            http.newCall(toRequest(b)).execute().use { Raw(it.code, it.body?.bytes() ?: ByteArray(0), it.headers, b) }
        }
        val ct = raw.headers["content-type"] ?: ""
        if (raw.status >= 400 || !ct.contains("application/x-dsh-e2ee-chunks")) {
            val text = Bytes.utf8(raw.bytes)
            val json = parseJsonOrNull(text).obj()
            val err = toApiError(if (raw.status >= 400) raw.status else 0, json, if (raw.status >= 400) text else Tr.t("宿主没有按分块信封回包", "The host didn't reply with chunked envelopes"))
            if (err.code == "e2ee-clock-skew" && !retriedSkew) {
                val st = serverTimeOf(json)
                if (st > 0) {
                    updateSession(session.copy(clockOffsetMs = st - System.currentTimeMillis()))
                    return requestFileChunksBlocking(path, body, true, method, query)
                }
            }
            throw err
        }
        val bytes = raw.bytes
        val out = java.io.ByteArrayOutputStream()
        var pos = 0
        var seq = 0
        while (pos + 4 <= bytes.size) {
            val len = ((bytes[pos].toInt() and 0xff) shl 24) or ((bytes[pos + 1].toInt() and 0xff) shl 16) or
                ((bytes[pos + 2].toInt() and 0xff) shl 8) or (bytes[pos + 3].toInt() and 0xff)
            val start = pos + 4
            val end = start + E2ee.NONCE_BYTES + len
            if (len < E2ee.TAG_BYTES || end > bytes.size || end < start) throw ApiError(0, "bad-response", Tr.t("文件分块被截断", "File chunk truncated"))
            seq += 1
            out.write(E2ee.open(keys.down, bytes.copyOfRange(start, end), E2ee.fileAad(path, raw.built.nonce, seq)))
            pos = end
        }
        val merged = out.toByteArray()
        val size = raw.headers["x-dsh-file-size"]?.toLongOrNull() ?: -1L
        return FileBytes(merged, raw.headers["x-dsh-content-type"] ?: "", size, size > merged.size,
            raw.headers["content-disposition"]?.let { Regex("filename\\*?=\"?([^\";]+)").find(it)?.groupValues?.get(1) } ?: "")
    }

    suspend fun requestFileChunks(path: String, body: JsonObject): FileBytes =
        withContext(Dispatchers.IO) { requestFileChunksBlocking(path, body) }

    suspend fun getFileChunks(path: String, query: List<Pair<String, String>>): FileBytes =
        withContext(Dispatchers.IO) { requestFileChunksBlocking(path, null, method = "GET", query = query) }

    /* ── v3 二进制分片上传 ── */

    /** 发一片 v3 裸密文分片（X-Dsh-Wire: bin），返回宿主已收字节数。 */
    fun uploadBinChunkBlocking(uploadId: String, offset: Long, piece: ByteArray): Long {
        val path = "$API_PREFIX/upload/chunk"
        var built: Built? = null
        val (status, text) = overCandidates { _, base ->
            val sealed = E2ee.seal(keys.up, piece, E2ee.binChunkAad("POST", path, uploadId, offset))
            val b = build("POST", path, base, binary = sealed, extraHeaders = mapOf(
                "X-Dsh-Wire" to "bin", "X-Dsh-Upload-Id" to uploadId, "X-Dsh-Upload-Offset" to offset.toString()))
            built = b
            http.newCall(toRequest(b)).execute().use { it.code to (it.body?.string() ?: "") }
        }
        val b = built!!
        var json = parseJsonOrNull(text).obj()
        if (json != null && json.int("v") == 2 && json.str("c").isNotEmpty()) json = openEnvelope(json, "POST", path, b.ts, b.nonce)
        if (status >= 400) throw toApiError(status, json, text)
        val plain = json
        if (plain.boolOrNull("ok") == false) throw toApiError(status, plain, text)
        return plain.long("received", -1)
    }

    /* ── SSE ── */

    interface StreamHandler {
        fun onPayload(payload: JsonObject)
        fun onError(message: String)
        fun onClose()
    }

    class StreamHandle internal constructor() : Closeable {
        internal val closed = AtomicBoolean(false)
        @Volatile internal var call: okhttp3.Call? = null
        override fun close() {
            closed.set(true)
            try { call?.cancel() } catch (_: Throwable) {}
        }
        val isClosed get() = closed.get()
    }

    /**
     * 打开流（/session/stream、/events/stream）。每帧 data: 一行 JSON；v2 帧是信封，
     * 用 down 解，AAD = v2|down|sse|PATH|流请求ts|流请求nonce|帧序号（从 1 起，按到达顺序）。
     */
    fun openStream(path: String, query: List<Pair<String, String>>, handler: StreamHandler): StreamHandle {
        val handle = StreamHandle()
        val t = Thread({
            val s = session
            val base = s.candidates.getOrNull(s.activeCandidate)?.url ?: s.candidates.firstOrNull()?.url
            if (base == null) { handler.onError(Tr.t("没有可用的连接地址", "No connection address available")); return@Thread }
            try {
                val b = build("GET", path, base, query, extraHeaders = mapOf("Accept" to "text/event-stream"))
                val call = streamHttp.newCall(toRequest(b))
                handle.call = call
                if (handle.isClosed) { call.cancel(); return@Thread }
                call.execute().use { resp ->
                    if (resp.code != 200) {
                        val text = resp.body?.string() ?: ""
                        handler.onError(toApiError(resp.code, parseJsonOrNull(text).obj(), text).userText())
                        return@use
                    }
                    val source = resp.body!!.source()
                    var frameSeq = 0
                    val data = StringBuilder()
                    while (!handle.isClosed) {
                        val line = source.readUtf8Line() ?: break
                        if (line.isEmpty()) {
                            if (data.isNotEmpty()) {
                                val text = data.toString(); data.setLength(0)
                                val frame = parseJsonOrNull(text).obj() ?: continue
                                if (frame.int("v") == 2 && frame.str("c").isNotEmpty()) {
                                    frameSeq += 1
                                    try {
                                        val plain = E2ee.open(keys.down, Bytes.b64urlDecode(frame.str("n")) + Bytes.b64Decode(frame.str("c")),
                                            E2ee.sseAad(path, b.ts, b.nonce, frameSeq))
                                        parseJsonOrNull(Bytes.utf8(plain)).obj()?.let { handler.onPayload(it) }
                                    } catch (e: Exception) {
                                        handler.onError(Tr.t("流帧解封失败：${e.message}", "Failed to decrypt stream frame: ${e.message}"))
                                    }
                                } else handler.onPayload(frame)
                            }
                            continue
                        }
                        if (line.startsWith("data:")) {
                            if (data.isNotEmpty()) data.append('\n')
                            data.append(line.substring(5).trimStart())
                        }
                    }
                }
                if (!handle.isClosed) handler.onClose()
            } catch (e: Exception) {
                if (!handle.isClosed) handler.onError(Tr.t("流连接失败：${e.message ?: e.javaClass.simpleName}", "Stream connection failed: ${e.message ?: e.javaClass.simpleName}"))
            }
        }, "dsh-sse")
        t.isDaemon = true
        t.start()
        return handle
    }

    /**
     * 打开一条 WebSocket 升级路由（/preview 等）：与普通请求同一套签名头，帧是裸字节（不另做信封）。
     * 返回 null 表示当前没有可用地址。
     */
    /** 当前在用的连接候选（诊断用）。 */
    fun activeCandidate(): ConnectCandidate? = session.candidates.getOrNull(session.activeCandidate) ?: session.candidates.firstOrNull()

    fun openWebSocket(path: String, query: List<Pair<String, String>>, listener: okhttp3.WebSocketListener): okhttp3.WebSocket? {
        val s = session
        val base = s.candidates.getOrNull(s.activeCandidate)?.url ?: s.candidates.firstOrNull()?.url ?: return null
        val b = build("GET", path, base, query)
        val req = Request.Builder().url(b.url.toHttpUrl()).headers(b.headers).build()
        return streamHttp.newWebSocket(req, listener)
    }

    companion object {
        /** 只保留 RFC 3986 非保留字符，其余一律 %XX（大写），保证 OkHttp 不再改写、签名与线上一致。 */
        fun encodeComponent(s: String): String {
            val sb = StringBuilder()
            for (b in Bytes.utf8(s)) {
                val c = b.toInt() and 0xff
                val ch = c.toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~') sb.append(ch)
                else sb.append('%').append("0123456789ABCDEF"[c ushr 4]).append("0123456789ABCDEF"[c and 15])
            }
            return sb.toString()
        }

        /** 健康探活（公开、明文）。 */
        fun health(baseUrl: String): JsonObject? = try {
            OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(baseUrl.trimEnd('/') + "$API_PREFIX/health").build()).execute()
                .use { parseJsonOrNull(it.body?.string() ?: "").obj() }
        } catch (_: Exception) { null }
    }
}

fun JsonElement?.asObj(): JsonObject = this.obj() ?: JsonObject(emptyMap())
