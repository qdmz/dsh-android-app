package com.qdmz.dsh.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qdmz.dsh.core.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** 待发送附件：图片（内联 base64 或已上传的 uploadId）或已落到宿主收件箱的文件路径。 */
data class Outgoing(val id: String, val name: String, val mediaType: String, val size: Long, val base64: String? = null,
                    val uploadId: String? = null, val hostPath: String? = null, val preview: ByteArray? = null) {
    val isImage get() = mediaType.startsWith("image/") && (base64 != null || uploadId != null)
}

/**
 * 聊天页状态机：消息快照 + 增量（afterSeq）+ 会话流（/session/stream）。
 * 流断时退回 3 秒轮询并指数退避重连；45 秒没收到任何帧（宿主 15 秒心跳）视为流死。
 */
class ChatController(val api: DshApi, val sessionId: String, private val scope: CoroutineScope,
                     private val parentSessionId: String? = null, private val subMode: String? = null) {
    var messages by mutableStateOf<List<JsonObject>>(emptyList())
    var hasMore by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var loadError by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
    var stopping by mutableStateOf(false)
    var streamingText by mutableStateOf("")
    var thinking by mutableStateOf(false)
    var liveSteps by mutableStateOf<LiveSteps?>(null)
    var approvals by mutableStateOf<List<ApprovalCard>>(emptyList())
    var questions by mutableStateOf<List<QuestionCard>>(emptyList())
    var connLive by mutableStateOf(false)
    var models by mutableStateOf<JsonObject?>(null)
    var pendingSelection by mutableStateOf<JsonObject?>(null)
    var interactionError by mutableStateOf<String?>(null)
    var tailVersion by mutableStateOf(0)
    /** 后台任务（session/jobs 整帧）与工作流运行（session/workflow-runs）。空数组 = 都结束了。 */
    var jobs by mutableStateOf<List<JsonObject>>(emptyList())
    var workflowRuns by mutableStateOf<List<JsonObject>>(emptyList())

    private var lastSeq = 0L
    private var stream: ApiClient.StreamHandle? = null
    private var lastFrameAt = 0L
    private var pollJob: Job? = null
    private var watchdog: Job? = null
    private var reconnectJob: Job? = null
    private var attempt = 0
    private var pullJob: Job? = null
    private var active = false
    private val isSub get() = parentSessionId != null

    fun start() {
        active = true
        scope.launch { initialLoad() }
        if (!isSub) scope.launch { loadModels() }
    }

    fun stop() {
        active = false
        stream?.close(); stream = null
        pollJob?.cancel(); watchdog?.cancel(); reconnectJob?.cancel()
    }

    private suspend fun fetch(afterSeq: Long? = null, beforeSeq: Long? = null, limit: Int? = null): JsonObject =
        api.messages(sessionId, afterSeq, beforeSeq, limit, parentSessionId, subMode)

    private suspend fun initialLoad() {
        loading = true
        try {
            val r = fetch(limit = 60)
            messages = r.objs("items")
            lastSeq = r.long("lastSeq")
            hasMore = r.bool("hasMore")
            loadError = null
            tailVersion++
        } catch (e: Exception) {
            loadError = e.userText()
        }
        loading = false
        if (!isSub) try { api.markRead(sessionId) } catch (_: Exception) {}
        openStream()
        startWatchdog()
    }

    suspend fun loadOlder() {
        val first = messages.firstNotNullOfOrNull { it.longOrNull("seq") } ?: return
        try {
            val r = fetch(beforeSeq = first, limit = 50)
            val older = r.objs("items")
            val ids = messages.map { it.str("id") }.toSet()
            messages = older.filter { it.str("id") !in ids } + messages
            hasMore = r.bool("hasMore")
        } catch (_: Exception) {}
    }

    fun schedulePull() {
        if (pullJob?.isActive == true) return
        pullJob = scope.launch { delay(250); pullIncremental() }
    }

    suspend fun pullIncremental() {
        try {
            val r = fetch(afterSeq = lastSeq)
            if (r.bool("resyncRequired")) {
                val full = fetch(limit = 60)
                messages = full.objs("items"); lastSeq = full.long("lastSeq"); hasMore = full.bool("hasMore")
                tailVersion++
                return
            }
            if (merge(r.objs("items"))) tailVersion++
            lastSeq = maxOf(lastSeq, r.long("lastSeq"))
        } catch (_: Exception) {}
    }

    /** 合并增量：按 id 覆盖、追加；宿主回放了本地乐观行（同 clientMessageId）就收掉乐观行。 */
    fun merge(items: List<JsonObject>): Boolean {
        if (items.isEmpty()) return false
        val list = messages.toMutableList()
        var changed = false
        for (m in items) {
            val id = m.str("id")
            val cm = m.str("clientMessageId")
            if (cm.isNotEmpty()) list.removeAll { it.str("localState").isNotEmpty() && it.str("clientMessageId") == cm }
            val at = list.indexOfFirst { it.str("id") == id }
            if (at >= 0) { if (list[at] != m) { list[at] = m; changed = true } } else { list += m; changed = true }
        }
        messages = list
        return changed
    }

    private fun openStream() {
        if (!active) return
        stream?.close()
        val q = mutableListOf("sessionId" to sessionId)
        if (lastSeq > 0) q += "lastSeq" to lastSeq.toString()
        if (isSub) { q += "parentSessionId" to parentSessionId!!; subMode?.let { q += "mode" to it } }
        val gen = Any()
        currentGen = gen
        stream = api.client.openStream("$API_PREFIX/session/stream", q, object : ApiClient.StreamHandler {
            override fun onPayload(payload: JsonObject) { scope.launch(Dispatchers.Main) { if (currentGen === gen) { onAlive(); handle(payload) } } }
            override fun onError(message: String) { scope.launch(Dispatchers.Main) { if (currentGen === gen) onDown() } }
            override fun onClose() { scope.launch(Dispatchers.Main) { if (currentGen === gen) onDown() } }
        })
    }
    @Volatile private var currentGen: Any? = null

    private fun onAlive() {
        lastFrameAt = System.currentTimeMillis()
        if (!connLive) {
            val wasDown = attempt > 0
            connLive = true; attempt = 0
            pollJob?.cancel(); pollJob = null
            if (wasDown) schedulePull()
        }
    }

    private fun onDown() {
        stream?.close(); stream = null
        connLive = false
        if (!active) return
        if (pollJob?.isActive != true) pollJob = scope.launch { while (isActive) { pullIncremental(); delay(3000) } }
        if (reconnectJob?.isActive == true) return
        val base = minOf(30_000L, 1000L * (1L shl minOf(attempt, 5)))
        attempt++
        reconnectJob = scope.launch { delay((base * (0.7 + Math.random() * 0.6)).toLong()); if (active) openStream() }
    }

    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (isActive) {
                delay(5000)
                if (connLive && System.currentTimeMillis() - lastFrameAt > 45_000) onDown()
            }
        }
    }

    private suspend fun handle(p: JsonObject) {
        val type = Frames.type(p)
        val seq = Frames.seq(p)
        when (type) {
            "session/heartbeat" -> {}
            "assistant/chunk" -> {
                val t = Frames.chunkText(p)
                if (t.isNotEmpty()) { running = true; thinking = false; streamingText += t; tailVersion++ }
                else if (Frames.chunkThinking(p).isNotEmpty()) { running = true; thinking = true }
            }
            "session/live-steps" -> {
                val merged = Frames.mergeLiveSteps(liveSteps, Frames.liveSteps(p))
                liveSteps = merged
                if (merged.steps.isNotEmpty()) { running = true; tailVersion++ }
            }
            "approval/requested", "approval/asked" -> Frames.approval(p)?.let { card ->
                approvals = if (approvals.any { it.approvalId == card.approvalId }) approvals.map { if (it.approvalId == card.approvalId) card else it } else approvals + card
                interactionError = null
            }
            "approval/resolved", "approval/decided" -> { val id = p.str("approvalId"); approvals = approvals.filter { it.approvalId != id } }
            "question/requested" -> Frames.question(p)?.let { q -> if (questions.none { it.rpcId == q.rpcId }) questions = questions + q; interactionError = null }
            "question/resolved" -> { val id = p.str("questionRpcId").ifEmpty { p.str("rpcId") }; questions = questions.filter { it.rpcId != id } }
            "session/question-reply" -> p.o("item")?.let { if (merge(listOf(it))) tailVersion++ }
            "turn/start" -> { running = true; liveSteps = null; schedulePull() }
            "turn/end" -> {
                running = false; stopping = false; streamingText = ""; thinking = false; liveSteps = null
                pullIncremental()
                if (!isSub) try { api.markRead(sessionId) } catch (_: Exception) {}
            }
            "assistant/message" -> { streamingText = ""; schedulePull() }
            "session/resync-required" -> pullIncremental()
            "session/jobs" -> jobs = p.objs("jobs")
            "session/workflow-runs" -> workflowRuns = p.objs("runs")
            "session/turn-facts", "session/queue", "session/event", "session/projection" -> {}
            else -> if (seq >= 0) schedulePull()
        }
    }

    suspend fun loadModels() {
        try { models = api.models(sessionId) } catch (_: Exception) {}
    }

    /** 发送（首次与重试共用同一个 clientMessageId，宿主按它去重）。 */
    suspend fun send(text: String, attachments: List<Outgoing>, mode: String, retryOf: JsonObject? = null): Boolean {
        val cm = retryOf?.str("clientMessageId") ?: DshApi.newClientMessageId()
        var body = text
        attachments.filter { it.hostPath != null }.forEach { body = (if (body.isBlank()) "" else "$body\n") + "@${it.hostPath}" }
        val blocks = mutableListOf<JsonObject>()
        attachments.filter { it.isImage }.forEach { blocks += DshApi.imageBlock(it.mediaType, it.base64, it.uploadId, it.name) }
        if (body.isNotBlank()) blocks += DshApi.textBlock(body)
        if (blocks.isEmpty()) return false
        if (retryOf == null) {
            val optimistic = buildJsonObject {
                put("id", JsonPrimitive("local-$cm")); put("role", JsonPrimitive("user")); put("text", JsonPrimitive(body))
                put("clientMessageId", JsonPrimitive(cm)); put("time", JsonPrimitive(System.currentTimeMillis())); put("localState", JsonPrimitive("sending"))
                put("localBlocks", kotlinx.serialization.json.JsonArray(blocks))
            }
            messages = messages + optimistic
        } else setLocalState(cm, "sending")
        tailVersion++
        return try {
            if (isSub) api.subagentPrompt(parentSessionId!!, sessionId, blocks, cm)
            else api.send(sessionId, blocks, cm, mode, pendingSelection)
            pendingSelection = null
            running = true
            setLocalState(cm, "sent")
            pullIncremental()
            true
        } catch (e: Exception) {
            setLocalState(cm, "failed:" + e.userText())
            false
        }
    }

    fun setLocalState(cm: String, state: String) {
        messages = messages.map {
            if (it.str("clientMessageId") == cm && it.str("localState").isNotEmpty())
                JsonObject(it.toMutableMap().apply { put("localState", JsonPrimitive(state)) }) else it
        }
    }

    suspend fun stopTurn() {
        stopping = true
        try {
            if (isSub) api.subagentInterrupt(parentSessionId!!, sessionId) else api.stop(sessionId)
        } catch (e: Exception) { stopping = false; throw e }
    }

    suspend fun answerApproval(card: ApprovalCard, allow: Boolean, reason: String?) {
        try {
            api.respondApproval(card.rpcId, card.sessionId.ifEmpty { sessionId }, card.approvalId, if (allow) "allowed-once" else "rejected", reason)
            approvals = approvals.filter { it.approvalId != card.approvalId }
            interactionError = null
        } catch (e: Exception) { interactionError = e.userText() }
    }

    suspend fun answerQuestion(card: QuestionCard, answers: List<JsonObject>) {
        try {
            api.respondQuestion(card.rpcId, card.sessionId.ifEmpty { sessionId }, answers)
            questions = questions.filter { it.rpcId != card.rpcId }
            interactionError = null
        } catch (e: Exception) { interactionError = e.userText() }
    }
}
