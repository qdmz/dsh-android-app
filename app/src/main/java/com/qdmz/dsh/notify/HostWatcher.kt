package com.qdmz.dsh.notify


import com.qdmz.dsh.ui.L
import android.content.Context
import com.qdmz.dsh.core.ApiClient
import com.qdmz.dsh.core.API_PREFIX
import com.qdmz.dsh.core.bool
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.o
import com.qdmz.dsh.core.objs
import com.qdmz.dsh.core.str
import com.qdmz.dsh.data.AppState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

/**
 * 设备事件流守望（GET /events/stream）：收到「列表变了 / 某会话有动静」就重拉会话列表，
 * 比对状态变化弹本地通知（需要审批 / 提问、完成、出错），并把信号广播给会话列表页即时刷新。
 */
object HostWatcher {
    private var scope: CoroutineScope? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)

    private val _signals = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** 事件类型（device/list-changed、device/session-activity:<id> …），页面据此刷新。 */
    val signals: SharedFlow<String> = _signals

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    /** 最近一次拉到的会话列表（给通知比对与列表页复用）。 */
    val sessions = MutableStateFlow<List<JsonObject>>(emptyList())
    private var revision: String? = null
    private val lastState = HashMap<String, String>()
    private var primed = false
    @Volatile private var appCtx: Context? = null

    @Synchronized
    fun start(ctx: Context) {
        if (scope != null) return
        val app = ctx.applicationContext
        appCtx = app
        val s = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = s
        s.launch { streamLoop() }
        s.launch { refreshLoop(app) }
        s.launch { while (isActive) { delay(60_000); kick.trySend(Unit) } }
    }

    @Synchronized
    fun stop() {
        scope?.cancel()
        scope = null
        _connected.value = false
    }

    fun refreshNow() { kick.trySend(Unit) }

    fun resetForHost() {
        revision = null; lastState.clear(); primed = false; sessions.value = emptyList()
        kick.trySend(Unit)
    }

    private suspend fun streamLoop() {
        var attempt = 0
        var hostId: String? = null
        while (currentCoroutineContext().isActive) {
            val api = AppState.api
            if (api == null) { delay(3000); continue }
            if (hostId != api.client.session.instanceId) { hostId = api.client.session.instanceId; resetForHost() }
            val closed = CompletableDeferred<Unit>()
            val handle = api.client.openStream("$API_PREFIX/events/stream", emptyList(), object : ApiClient.StreamHandler {
                override fun onPayload(payload: JsonObject) {
                    if (!_connected.value) { _connected.value = true; appCtx?.let { com.qdmz.dsh.widget.DshWidget.requestUpdate(it) } }
                    attempt = 0
                    val inner = if (payload.str("type") == "device/event") payload.o("payload") ?: payload else payload
                    val type = inner.str("type")
                    when (type) {
                        "device/heartbeat" -> {}
                        "device/session-activity" -> { _signals.tryEmit("$type:${inner.str("sessionId")}"); kick.trySend(Unit) }
                        else -> { _signals.tryEmit(type); if (type.startsWith("device/list") || type.contains("session")) kick.trySend(Unit) }
                    }
                }
                override fun onError(message: String) { closed.complete(Unit) }
                override fun onClose() { closed.complete(Unit) }
            })
            try {
                // 宿主约 15 秒一次心跳；流断了或 AppState 换了宿主就重连
                while (!closed.isCompleted) {
                    delay(2000)
                    if (AppState.api !== api) break
                }
            } finally {
                handle.close()
                if (_connected.value) { _connected.value = false; appCtx?.let { com.qdmz.dsh.widget.DshWidget.requestUpdate(it) } }
            }
            attempt += 1
            delay(minOf(30_000L, 1000L * (1L shl minOf(attempt, 5))))
        }
    }

    private suspend fun refreshLoop(ctx: Context) {
        for (unit in kick) {
            val api = AppState.api ?: continue
            try {
                val r = api.sessions(revision)
                revision = r.str("revision").ifEmpty { revision }
                if (!r.bool("unchanged") && r["items"] != null) {
                    val items = r.objs("items")
                    sessions.value = items
                    com.qdmz.dsh.data.OfflineCache.saveSessions(api.client.session.instanceId, items)
                    diffAndNotify(ctx, items)
                    com.qdmz.dsh.widget.DshWidget.requestUpdate(ctx)
                }
            } catch (_: Exception) {
            }
            delay(800) // 合并短时间内的多次信号
        }
    }

    private fun stateOf(s: JsonObject): String {
        val pending = s.str("pendingInteraction")
        return when {
            pending.isNotEmpty() -> "pending:$pending"
            s.bool("running") -> "running"
            s.o("lastTurnError") != null -> "error:${s.long("updatedAt")}"
            s.bool("completed") -> "done:${s.long("updatedAt")}"
            else -> "idle"
        }
    }

    private fun diffAndNotify(ctx: Context, items: List<JsonObject>) {
        val notify = AppState.store.notifyEnabled
        for (s in items) {
            val id = s.str("sessionId")
            val now = stateOf(s)
            val before = lastState[id]
            lastState[id] = now
            if (!primed || !notify || before == now) continue
            if (AppState.appInForeground && AppState.openSessionId == id) continue
            val title = s.str("title").ifBlank { L.t("会话", "Sessions") }
            val isSub = s.str("parentSessionId").isNotEmpty() || s.str("parentId").isNotEmpty()
            val st = AppState.store
            when {
                now.startsWith("pending:") && !st.notifyApproval -> {}
                (now.startsWith("done:") || now.startsWith("error:")) && isSub && !st.notifySubagent -> {}
                (now.startsWith("done:") || now.startsWith("error:")) && !isSub && !st.notifyDone -> {}
                isSub && now.startsWith("done:") && (before == "running" || before?.startsWith("pending") == true) ->
                    Notifier.notifySession(ctx, id, L.t("子代理已完成 · $title", "Subagent finished · $title"), s.o("lastMessage").str("text").take(120).ifBlank { L.t("点按查看", "Tap to view") } + L.t("（AI 生成）", " (AI generated)"), false, Notifier.CH_SUBAGENT)
                now.startsWith("pending:") -> {
                    val what = when (now.removePrefix("pending:")) { "approval" -> L.t("等待你审批工具调用", "Waiting for your tool-call approval"); "plan-review" -> L.t("计划等你评审", "A plan is waiting for your review"); else -> L.t("有问题等你回答", "A question is waiting for your answer") }
                    Notifier.notifySession(ctx, id, title, what, attention = true)
                }
                now.startsWith("error:") && before == "running" -> Notifier.notifySession(ctx, id, title, L.t("本轮出错：", "This turn failed: ") + s.o("lastTurnError").str("message").ifBlank { L.t("请打开查看", "Open to view") }, false)
                now.startsWith("done:") && (before == "running" || before?.startsWith("pending") == true) -> {
                    val preview = s.o("lastMessage").str("text").take(120)
                    Notifier.notifySession(ctx, id, L.t("$title · 已完成", "$title · done"), preview.ifBlank { L.t("AI 已回复，点按查看", "AI replied, tap to view") } + L.t("（AI 生成）", " (AI generated)"), false)
                }
            }
        }
        primed = true
    }
}
