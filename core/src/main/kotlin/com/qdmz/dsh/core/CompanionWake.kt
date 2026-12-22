package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject

/**
 * 扩展包自动唤醒（App 1.1.8 / 扩展包 companion 1.0.9）。
 *
 * 扩展包页（Agent 管理、协作群、凭据、连接器、终端、服务器浏览器）连 localhost:8932 / 6080 没回应时，先别急着说「未安装」：
 *  1. 若宿主装了 companion 的 DSH 插件（插件形态，或一键安装包旁边只当「唤醒器」），经移动端插件的 extension/data
 *     调 `POST /api/dsh-companion/v1/wake`：插件形态重新起内置 hub；一键安装包则以 DSH 用户身份运行固定命令
 *     `dsh-companion up`（系统服务靠 socket 激活、用户服务 systemctl --user、后台进程模式直接起进程）；
 *  2. 同时按 [BACKOFF_MS] 退避重试状态读取（socket 激活 / 冷启动 / Restart=always 的 2 秒间隔都在这个窗口里）；
 *  3. 仍然不行才显示「可能未安装或未运行」页。只有唤醒器明确说这台宿主既没有一键安装包配置、插件形态也没在跑，
 *     才判为「确定未安装」（[confirmsNotInstalled]）。
 */
object CompanionWake {
    const val SERVICE = "dsh-mobile-companion"
    const val PATH = "/api/dsh-companion/v1/wake"

    /** 首次失败后的重试间隔（毫秒），合计约 13 秒。 */
    val BACKOFF_MS: List<Long> = listOf(500L, 1000L, 1500L, 2000L, 2500L, 2500L, 3000L)
    val BUDGET_MS: Long get() = BACKOFF_MS.sum()

    /** 值得唤醒并重试的失败：宿主说端口没服务（absent）、零字节关闭（eof）、对照证明在跑但不回话（noanswer）。
     *  管道没建立（pipe）、端口被别的服务占（foreign）、HTTP 错误（error）不重试。 */
    fun retryable(reason: String): Boolean = reason in RETRYABLE
    private val RETRYABLE = setOf("absent", "eof", "uncertain", "noanswer")

    data class Result(
        /** 宿主上有唤醒接口（装了 companion 的 DSH 插件，1.0.9+）。 */
        val available: Boolean,
        val ok: Boolean = false,
        val code: String = "",
        /** plugin（插件形态在本进程跑 hub）/ standalone（一键安装包，跑了 dsh-companion up）。 */
        val mode: String = "",
        /** plugin / waker / idle / starting（插件当前角色）。 */
        val role: String = "",
        /** 一键安装包配置在不在；null = 不知道（没有唤醒器）。 */
        val standaloneInstalled: Boolean? = null,
        val standaloneSystem: Boolean = false,
        val hubUp: Boolean = false,
        /** 服务器浏览器装没装（/etc/dsh-browser/config.env）；null = 不知道。 */
        val browserInstalled: Boolean? = null,
        val output: String = "",
        val error: String = "",
    ) {
        /** 给「复制诊断」的一行。 */
        fun summary(): String = if (!available) "wake=unavailable${if (error.isNotBlank()) " ($error)" else ""}"
            else "wake=$code ok=$ok mode=$mode role=$role standalone=$standaloneInstalled hubUp=$hubUp" + (if (output.isNotBlank()) "\n" + output.trim().lines().takeLast(6).joinToString("\n") { "  | $it" } else "")
    }

    /** 唤醒器回包 → [Result]（纯函数）。 */
    fun parse(j: JsonObject?): Result {
        if (j == null) return Result(false, error = "empty")
        val sa = j["standalone"]
        val standalone: Boolean? = when { sa == null -> null; sa is JsonObject -> true; else -> false }
        return Result(
            available = true, ok = j.boolOrNull("ok") ?: false, code = j.str("code"), mode = j.str("mode"), role = j.str("role"),
            standaloneInstalled = standalone, standaloneSystem = j.o("standalone").bool("system"), hubUp = j.bool("hubUp"),
            browserInstalled = j.boolOrNull("browserInstalled"), output = j.str("output"), error = j.str("error").ifBlank { j.o("error").str("code") },
        )
    }

    /**
     * 唤醒器确认「这台宿主确实没装扩展包」：没有一键安装包配置，插件形态也没在跑 hub。
     * 只有这时界面才说「未安装」；其它情况一律说「可能未安装或未运行」。
     */
    fun confirmsNotInstalled(r: Result?): Boolean = r != null && r.available && r.standaloneInstalled == false && r.role != "plugin" && !r.hubUp

    /** 唤醒器确认服务器浏览器没装（没有 /etc/dsh-browser/config.env）。 */
    fun confirmsBrowserNotInstalled(r: Result?): Boolean = r != null && r.available && r.browserInstalled == false

    /** 解 extension/data 外层 {ok,status,body}（纯函数）。外层 ok:false（服务没登记等）→ available=false。 */
    fun unwrapOuter(outer: JsonObject?): Result {
        if (outer == null) return Result(false, error = "empty")
        if (outer.boolOrNull("ok") == false) {
            val code = outer.str("code").ifBlank { parseJsonOrNull(outer.str("body")).obj().str("code") }
            return Result(false, error = code.ifBlank { "extension-data-failed" })
        }
        val status = outer.int("status", 200)
        val inner = parseJsonOrNull(outer.str("body").trim()).obj()
        if (status == 404 || inner == null) return Result(false, error = if (status == 404) "not-found" else "non-json (HTTP $status)")
        if (status >= 400) return parse(inner).copy(ok = false, error = inner.o("error").str("code").ifBlank { "HTTP $status" })
        return parse(inner)
    }

    fun request(method: String): JsonObject = jsonOf("service" to SERVICE, "method" to method, "path" to PATH,
        "body" to (if (method == "GET") null else "{}"), "contentType" to (if (method == "GET") null else "application/json"))

    /** 调唤醒器。raw = 发一条 extension/data 请求、返回外层 JSON；它抛 [ApiError]（service-unknown 等）时视为没有唤醒器。 */
    suspend fun call(method: String, raw: suspend (JsonObject) -> JsonObject): Result = try {
        unwrapOuter(raw(request(method)))
    } catch (e: ApiError) {
        val d = e.details
        if (d != null && d.containsKey("status")) unwrapOuter(d) else Result(false, error = e.code.ifBlank { e.message ?: "error" })
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result(false, error = e.message ?: e.javaClass.simpleName)
    }

    suspend fun wake(api: DshApi): Result = call("POST") { api.raw("POST", "/extension/data", emptyList(), it) }
    suspend fun info(api: DshApi): Result = call("GET") { api.raw("POST", "/extension/data", emptyList(), it) }

    /**
     * 通用退避重试：先立即试一次（[attempt] 第 0 次），失败后按 [delays] 等待再试；attempt 返回非 null 即成功。
     * [cancelled] 为 true 时（用户点了「不等了」）提前结束返回 null；[onWait] 在每次等待前回调（第几次重试、等多少毫秒）。
     */
    suspend fun <T> retry(
        delays: List<Long> = BACKOFF_MS,
        sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
        cancelled: () -> Boolean = { false },
        onWait: (Int, Long) -> Unit = { _, _ -> },
        attempt: suspend (Int) -> T?,
    ): T? {
        attempt(0)?.let { return it }
        for ((i, d) in delays.withIndex()) {
            if (cancelled()) return null
            onWait(i + 1, d)
            // 分段睡，让「不等了」能及时生效
            var left = d
            while (left > 0) { if (cancelled()) return null; val s = minOf(left, 250L); sleep(s); left -= s }
            attempt(i + 1)?.let { return it }
        }
        return null
    }

    // ---- 服务器上的拉起命令（App 页面上显示、可复制）----
    /** 不需要 root：系统服务靠 socket 激活（连一下就起），用户服务 systemctl --user，后台进程模式直接起。 */
    const val UP_COMMAND = "dsh-companion up"
    const val DOCTOR_COMMAND = "dsh-companion doctor"
    const val SYSTEMD_START = "sudo systemctl start dsh-companion.socket dsh-companion.service"
    const val SYSTEMD_RESTART = "sudo systemctl restart dsh-companion.service"
    const val BROWSER_START = "sudo systemctl start dsh-browser-web.socket dsh-browser.target"
    /** 升级到带自动拉起的扩展包：重新运行一键安装命令（保留已装模块、数据与手机配对）。 */
    fun upgradeCommand(github: Boolean = false): String = DshCompanion.installCommand(emptyList(), github)
}
