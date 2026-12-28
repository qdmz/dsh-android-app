package com.qdmz.dsh.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.DraftTarget
import com.qdmz.dsh.data.SendResult
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
    /** 离线：正在显示本地缓存（值为缓存时间，0 = 在线数据）。 */
    var offlineSince by mutableStateOf(0L)
    /** 打开时要滚回去的阅读位置（消息 id）。 */
    var restoreAnchor by mutableStateOf("")
    /** 排队条（session/queue 帧 placement=queued 的条目）：{ id, placement, message:{ id, content } }。 */
    var queue by mutableStateOf<List<JsonObject>>(emptyList())
    /** 本地消息行标记：clientMessageId → "steer"（已插话注入当前步）/ "queue"（已排队到下一轮）。 */
    var marks by mutableStateOf<Map<String, String>>(emptyMap())
    /** 本轮结束摘要（最后一轮）。 */
    var summary by mutableStateOf<RunSummary?>(null)
    var summaryLoading by mutableStateOf(false)

    private var lastSeq = 0L
    /** 离线时拉取失败的原因（提示条用）。 */
    var offlineError by mutableStateOf<String?>(null)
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
        currentGen = null
        stream?.close(); stream = null
        pollJob?.cancel(); watchdog?.cancel(); reconnectJob?.cancel(); pullJob?.cancel()
    }

    private suspend fun fetch(afterSeq: Long? = null, beforeSeq: Long? = null, limit: Int? = null): JsonObject =
        api.messages(sessionId, afterSeq, beforeSeq, limit, parentSessionId, subMode)

    private val instanceId get() = api.client.session.instanceId

    /** 把当前宿主快照写进离线缓存（不含乐观行）。 */
    private fun persist() {
        if (offlineSince > 0) return
        com.qdmz.dsh.data.OfflineCache.saveMessages(instanceId, cacheKey, messages, lastSeq, hasMore)
    }
    private val cacheKey get() = if (isSub) "$parentSessionId/$sessionId" else sessionId

    fun saveAnchor(messageId: String) {
        if (messageId.isNotEmpty() && !messageId.startsWith("local-")) com.qdmz.dsh.data.OfflineCache.saveAnchor(instanceId, cacheKey, messageId)
    }

    private suspend fun initialLoad() {
        loading = true
        // 先显示离线缓存（有的话），联网拿到后覆盖
        val cached = withContext(Dispatchers.IO) { com.qdmz.dsh.data.OfflineCache.loadMessages(instanceId, cacheKey) }
        if (cached != null && messages.isEmpty() && cached.items.isNotEmpty()) {
            messages = cached.items; hasMore = cached.hasMore; offlineSince = cached.savedAt
            restoreAnchor = cached.anchorId
        }
        try {
            val r = fetch(limit = 60)
            messages = reconcileSnapshot(r.objs("items"), messages)
            lastSeq = r.long("lastSeq")
            hasMore = r.bool("hasMore")
            loadError = null
            offlineSince = 0L
            if (restoreAnchor.isEmpty()) restoreAnchor = cached?.anchorId ?: ""
            tailVersion++
            persist()
            refreshSummaryTurn()
        } catch (e: Exception) {
            if (cached != null && cached.items.isNotEmpty()) { loadError = null; offlineError = e.userText() }
            else loadError = e.userText()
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
            if (offlineSince > 0 || loadError != null || r.bool("resyncRequired")) {
                // 从离线缓存回到在线：缓存与宿主可能对不上，整页重取一次
                val full = if (r.bool("resyncRequired") || lastSeq == 0L || loadError != null) fetch(limit = 60) else null
                if (full != null) { messages = reconcileSnapshot(full.objs("items"), messages); lastSeq = full.long("lastSeq"); hasMore = full.bool("hasMore") }
                else { if (merge(r.objs("items"))) Unit; lastSeq = maxOf(lastSeq, r.long("lastSeq")) }
                offlineSince = 0L; offlineError = null; loadError = null
                tailVersion++
                persist()
                return
            }
            val changed = merge(r.objs("items"))
            lastSeq = maxOf(lastSeq, r.long("lastSeq"))
            if (changed) { tailVersion++; persist() }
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
            if (wasDown || offlineSince > 0 || loadError != null) schedulePull()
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
                marks = emptyMap()
                pullIncremental()
                refreshSummaryTurn(autoLoad = true)
                if (!isSub) try { api.markRead(sessionId) } catch (_: Exception) {}
            }
            "assistant/message" -> { streamingText = ""; schedulePull() }
            "session/resync-required" -> pullIncremental()
            "session/jobs" -> jobs = p.objs("jobs")
            "session/workflow-runs" -> workflowRuns = p.objs("runs")
            "session/queue" -> {
                val items = p.objs("items")
                queue = items.filter { it.str("placement") == "queued" }
                // 宿主回执「已经收下插话」（placement=steering）：按正文把本地行标成已插话
                val steeringTexts = items.filter { it.str("placement") == "steering" }.map { queueText(it) }.toSet()
                if (steeringTexts.isNotEmpty()) {
                    val m = marks.toMutableMap()
                    messages.forEach { msg -> val cm = msg.str("clientMessageId"); if (cm.isNotEmpty() && msg.str("text") in steeringTexts) m[cm] = "steer" }
                    marks = m
                }
            }
            "session/turn-facts", "session/event", "session/projection" -> {}
            else -> if (seq >= 0) schedulePull()
        }
    }

    suspend fun loadModels() {
        try { models = api.models(sessionId) } catch (_: Exception) {}
    }

    val draftTarget = DraftTarget(instanceId, sessionId, parentSessionId)

    /** 首发、手动重试和离线回放共用同一份内容和去重 ID。排队后只保留横幅一个重试入口。 */
    internal suspend fun send(request: ChatRequest, fromQueue: Boolean = false): SendResult {
        val cm = request.id
        if (cm.isBlank() || request.blocks.isEmpty()) return SendResult.FAILED
        fun existing() = messages.firstOrNull { it.str("clientMessageId") == cm }
        val previous = existing()
        if (previous != null) {
            when (previous.str("localState")) {
                "", "sent" -> return SendResult.SENT
                "sending" -> return SendResult.FAILED
            }
            setLocalState(cm, "sending")
        } else {
            messages = messages + request.localRow()
        }
        tailVersion++
        val wasRunning = running
        try {
            if (isSub) api.subagentPrompt(parentSessionId!!, sessionId, request.blocks, cm)
            else api.send(sessionId, request.blocks, cm, request.mode, request.selection)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 若流里已收到宿主回显，丢失 HTTP 回执不算失败。
            if (existing()?.str("localState") == "") return SendResult.SENT
            val result = e.sendFailure()
            if (fromQueue || (request.canQueue && result == SendResult.OFFLINE && draftTarget.valid)) {
                messages = messages.filterNot { it.str("clientMessageId") == cm && it.str("localState").isNotEmpty() }
            } else {
                setLocalState(cm, "failed:" + e.userText())
            }
            return result
        }
        if (!fromQueue && pendingSelection === request.selection) pendingSelection = null
        if (wasRunning && !isSub) marks = marks + (cm to request.mode)
        running = true
        setLocalState(cm, "sent")
        schedulePull()
        return SendResult.SENT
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

    /* ── 排队消息：编辑 / 撤回 / 立即插话（session/queue/update） ── */

    suspend fun queueEdit(item: JsonObject, text: String) {
        api.queueEdit(sessionId, item.str("id"), text)
        queue = queue.map { if (it.str("id") == item.str("id")) withQueueText(it, text) else it }
    }

    suspend fun queueRemove(item: JsonObject) {
        api.queueRemove(sessionId, item.str("id"))
        queue = queue.filter { it.str("id") != item.str("id") }
    }

    suspend fun queueSteer(item: JsonObject) {
        api.queueSteer(sessionId, item.str("id"))
        queue = queue.filter { it.str("id") != item.str("id") }
    }

    /* ── 本轮结束摘要（session/stop-summary + session/changes + session/artifacts） ── */

    /** 最后一轮的轮号与它在消息里带的产出 / 改动清单。 */
    private fun lastTurn(): Pair<Int, JsonObject>? {
        for (m in messages.asReversed()) {
            val t = m.longOrNull("turn") ?: continue
            return t.toInt() to m
        }
        return null
    }

    /** 跟上最后一轮：轮号变了就重置摘要；autoLoad 时直接加载（刚跑完一轮）。 */
    fun refreshSummaryTurn(autoLoad: Boolean = false) {
        if (isSub) return
        val (turn, carrier) = lastTurn() ?: return
        val cur = summary
        if (cur == null || cur.turn != turn) {
            val files = carrier.objs("fileChanges").ifEmpty { carrier.strs("producedFiles").map { jsonOf("path" to it) } }
            summary = RunSummary(turn, fileCounts = files, lifecycle = carrier.o("turnLifecycle"))
        }
        if (autoLoad) scope.launch { loadSummary() }
    }

    suspend fun loadSummary() {
        val s0 = summary ?: return
        if (summaryLoading) return
        summaryLoading = true
        try {
            coroutineScope {
                val stop = async { try { api.stopSummary(sessionId, s0.turn).o("summary") } catch (_: Exception) { null } }
                val changes = async { try { api.sessionChanges(sessionId, s0.turn) } catch (e: Exception) { jsonOf("error" to e.userText()) } }
                val ch = changes.await()
                val paths = (ch.objs("files").map { it.str("path") } + s0.fileCounts.map { it.str("path") }).filter { it.isNotEmpty() }.distinct().take(200)
                val arts = if (paths.isEmpty()) emptyList() else try { api.artifacts(sessionId, paths).objs("items") } catch (_: Exception) { emptyList() }
                summary = s0.copy(loaded = true, stop = stop.await(), changes = ch.objs("files"), changesTruncated = ch.bool("truncated"),
                    changesError = ch.strOrNull("error"), artifacts = arts)
            }
        } finally { summaryLoading = false }
    }

    companion object {
        /** 排队条目的正文（content 里的 text 块拼起来）。 */
        fun queueText(item: JsonObject): String {
            val msg = item.o("message")
            val blocks = msg.objs("content")
            val t = blocks.filter { it.str("type") == "text" }.joinToString("\n") { it.str("text") }
            return t.ifEmpty { msg.str("text") }
        }

        fun withQueueText(item: JsonObject, text: String): JsonObject {
            val msg = item.o("message") ?: JsonObject(emptyMap())
            val newMsg = JsonObject(msg.toMutableMap().apply { put("content", kotlinx.serialization.json.JsonArray(listOf(DshApi.textBlock(text)))) })
            return JsonObject(item.toMutableMap().apply { put("message", newMsg) })
        }
    }
}

/** 一轮结束后的摘要卡数据。 */
data class RunSummary(
    val turn: Int,
    /** 消息上带的轻量清单：{ path, added?, removed? }。 */
    val fileCounts: List<JsonObject> = emptyList(),
    val lifecycle: JsonObject? = null,
    val loaded: Boolean = false,
    val stop: JsonObject? = null,
    val changes: List<JsonObject> = emptyList(),
    val changesTruncated: Boolean = false,
    val changesError: String? = null,
    val artifacts: List<JsonObject> = emptyList(),
)
