package com.qdmz.dsh.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.qdmz.dsh.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** 会话 ID 只在宿主和父会话内有效。旧版草稿没有宿主，不能猜测归属或自动发送。 */
data class DraftTarget(val instanceId: String, val sessionId: String, val parentSessionId: String?) {
    val valid: Boolean get() = instanceId.isNotBlank() && sessionId.isNotBlank() && (parentSessionId == null || parentSessionId.isNotBlank())
}

enum class SendResult { SENT, OFFLINE, FAILED }

data class OfflineDraft(
    val id: String,
    val target: DraftTarget,
    val text: String,
    val mode: String,
    val clientMessageId: String,
    val createdAt: Long,
    val modelSelection: JsonObject? = null,
    val attempts: Int = 0,
    val manualOnly: Boolean = false,
) {
    fun isLegacyFor(destination: DraftTarget) = target.instanceId.isBlank() && target.sessionId == destination.sessionId
}

/** 只持久化文本消息。首发前就确定 clientMessageId；任何重试都不能另生成一个。 */
class OfflineDraftQueue internal constructor(raw: String?, private val save: (String) -> Unit) {
    private val flushMutex = Mutex()
    private val _drafts = MutableStateFlow(load(raw))
    val drafts: StateFlow<List<OfflineDraft>> = _drafts

    @Synchronized
    fun enqueue(target: DraftTarget, text: String, mode: String, clientMessageId: String, modelSelection: JsonObject?) {
        require(target.valid && clientMessageId.isNotBlank())
        if (_drafts.value.any { it.target == target && it.clientMessageId == clientMessageId }) return
        update(_drafts.value + OfflineDraft(UUID.randomUUID().toString(), target, text, mode,
            clientMessageId, System.currentTimeMillis(), modelSelection))
    }

    @Synchronized
    fun remove(id: String) = update(_drafts.value.filterNot { it.id == id })

    @Synchronized
    fun clearHost(instanceId: String) {
        if (instanceId.isNotBlank()) update(_drafts.value.filterNot { it.target.instanceId == instanceId })
    }

    @Synchronized
    private fun markFailed(id: String, manualOnly: Boolean) = update(_drafts.value.map {
        if (it.id == id) it.copy(attempts = it.attempts + 1, manualOnly = manualOnly) else it
    })

    /** 每次只处理本轮开始时已有的消息。失败停在队首，宿主明确拒绝后只允许手动再试。 */
    suspend fun flush(target: DraftTarget, manual: Boolean = false, send: suspend (OfflineDraft) -> SendResult): Int =
        flushMutex.withLock {
            if (!target.valid) return@withLock 0
            var sent = 0
            for (draft in _drafts.value.filter { it.target == target }) {
                currentCoroutineContext().ensureActive()
                if (draft !in _drafts.value) continue
                if (draft.manualOnly && !manual) break
                val result = try {
                    send(draft)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    SendResult.FAILED
                }
                if (result != SendResult.SENT) {
                    markFailed(draft.id, result == SendResult.FAILED)
                    break
                }
                remove(draft.id)
                sent++
            }
            sent
        }

    private fun load(raw: String?): List<OfflineDraft> {
        val arr = raw?.let { parseJsonOrNull(it) } as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id")
            val sessionId = o.str("sessionId")
            if (id.isBlank() || sessionId.isBlank()) return@mapNotNull null
            val cm = o.str("clientMessageId")
            // 未记录宿主或原始消息 ID 的旧数据只能手动恢复到输入框。
            val host = if (cm.isBlank()) "" else o.str("instanceId")
            OfflineDraft(
                id = id,
                target = DraftTarget(host, sessionId, o.strOrNull("parentSessionId")),
                text = o.str("text"), mode = o.str("mode").ifBlank { "queue" },
                clientMessageId = cm, createdAt = o.long("createdAt"),
                modelSelection = o.o("modelSelection"), attempts = o.int("attempts"),
                manualOnly = o.bool("manualOnly"),
            )
        }
    }

    private fun update(next: List<OfflineDraft>) {
        if (next == _drafts.value) return
        val arr = JsonArray(next.map { d ->
            jsonOf(
                "id" to d.id, "instanceId" to d.target.instanceId, "sessionId" to d.target.sessionId,
                "parentSessionId" to d.target.parentSessionId, "text" to d.text, "mode" to d.mode,
                "clientMessageId" to d.clientMessageId, "createdAt" to d.createdAt,
                "modelSelection" to d.modelSelection, "attempts" to d.attempts, "manualOnly" to d.manualOnly,
            )
        })
        save(DshJson.encodeToString(JsonArray.serializer(), arr))
        _drafts.value = next
    }

    companion object {
        internal fun open(context: Context): OfflineDraftQueue {
            val prefs = context.applicationContext.getSharedPreferences("dsh_offline_drafts", Context.MODE_PRIVATE)
            return OfflineDraftQueue(prefs.getString("queue", null)) { prefs.edit().putString("queue", it).apply() }
        }
    }
}

/** 注册时若已有默认网络，系统会立刻回调，不再额外触发一次重试。 */
fun OfflineDraftQueue.observeConnectivity(
    context: Context, scope: CoroutineScope, target: DraftTarget, send: suspend (OfflineDraft) -> SendResult,
): () -> Unit {
    val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    fun retry() { scope.launch { flush(target, send = send) } }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = retry()
    }
    if (cm == null) { retry(); return {} }
    try {
        cm.registerDefaultNetworkCallback(callback)
    } catch (_: RuntimeException) {
        retry()
        return {}
    }
    return { try { cm.unregisterNetworkCallback(callback) } catch (_: RuntimeException) {} }
}
