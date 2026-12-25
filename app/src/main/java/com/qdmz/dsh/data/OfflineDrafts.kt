package com.qdmz.dsh.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.core.int
import com.qdmz.dsh.core.jsonOf
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.parseJsonOrNull
import com.qdmz.dsh.core.str
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * 离线草稿队列（三期）：断网时发不出去的消息先排队持久化，网络恢复自动发送。
 *
 * 本类只管排队与重试节奏，真正的发送动作由调用方注入 lambda（协调者接 ChatScreen）：
 * 典型接法是 onSend 里调 ChatController.send(draft.text, emptyList(), draft.mode)，
 * 回 true 表示发出去（队列随即删掉这条），回 false 或抛错表示还发不出去（保留并记失败）。
 * clientMessageId 随草稿一起存：发送侧若能透传它，宿主可按它去重，避免「其实发到了、
 * 手机没收到回执」时重试造成重复消息。
 *
 * 持久化：SharedPreferences 文件 dsh_offline_drafts 的 queue 键存 JSON 数组，
 * 进程被杀 / 手机重启后还在。只存文本与会话 id，不存附件（附件离线排队不在本期范围）。
 */
data class OfflineDraft(
    val id: String,
    val sessionId: String,
    val text: String,
    val mode: String,
    val clientMessageId: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String = "",
)

class OfflineDraftQueue(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val flushMutex = Mutex()

    private val _drafts = MutableStateFlow(load())
    /** 全部排队草稿（按入队顺序），界面收集它刷新角标 / 横幅。 */
    val drafts: StateFlow<List<OfflineDraft>> = _drafts

    /** 入队一条草稿并立即持久化。mode 与聊天发送口径一致（queue / steer）。 */
    @Synchronized
    fun enqueue(
        sessionId: String,
        text: String,
        mode: String = "queue",
        clientMessageId: String = DshApi.newClientMessageId(),
    ): OfflineDraft {
        val draft = OfflineDraft(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            text = text,
            mode = mode,
            clientMessageId = clientMessageId,
            createdAt = System.currentTimeMillis(),
        )
        _drafts.value = _drafts.value + draft
        persist()
        return draft
    }

    /** 排队清单；传 sessionId 只看该会话的，不传看全部。 */
    fun list(sessionId: String? = null): List<OfflineDraft> =
        if (sessionId == null) _drafts.value else _drafts.value.filter { it.sessionId == sessionId }

    fun size(sessionId: String? = null): Int = list(sessionId).size

    @Synchronized
    fun remove(id: String) {
        _drafts.value = _drafts.value.filterNot { it.id == id }
        persist()
    }

    @Synchronized
    fun clear(sessionId: String? = null) {
        _drafts.value = if (sessionId == null) emptyList() else _drafts.value.filterNot { it.sessionId == sessionId }
        persist()
    }

    /** 记一次失败（尝试次数 +1、存错误文案），条目保留等下次重试。 */
    @Synchronized
    fun markFailed(id: String, error: String) {
        _drafts.value = _drafts.value.map {
            if (it.id == id) it.copy(attempts = it.attempts + 1, lastError = error) else it
        }
        persist()
    }

    /**
     * 按入队顺序逐条发送（可限定某个会话）。发成功一条删一条；
     * 第一条失败就停（保序，避免后面的消息先到），失败条目记 attempts / lastError。
     * 并发调用会被串行化，不会重复发送。返回本次成功发出的条数。
     */
    suspend fun flush(
        sessionId: String? = null,
        send: suspend (OfflineDraft) -> Boolean,
    ): Int = flushMutex.withLock {
        var sent = 0
        while (true) {
            val next = list(sessionId).firstOrNull() ?: break
            val ok = try {
                send(next)
            } catch (e: Exception) {
                markFailed(next.id, e.message ?: e.javaClass.simpleName)
                break
            }
            if (!ok) {
                markFailed(next.id, "")
                break
            }
            remove(next.id)
            sent++
        }
        sent
    }

    /**
     * 监听网络恢复：有可用网络时自动 flush 一轮。返回注销函数，界面销毁时调用。
     * 需要 ACCESS_NETWORK_STATE 权限（清单里已有）。
     */
    fun observeConnectivity(
        scope: CoroutineScope,
        sessionId: String? = null,
        send: suspend (OfflineDraft) -> Boolean,
    ): () -> Unit {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return {}
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (size(sessionId) > 0) scope.launch { flush(sessionId, send) }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
            return {}
        }
        return {
            try { cm.unregisterNetworkCallback(callback) } catch (_: Exception) {}
        }
    }

    private fun load(): List<OfflineDraft> {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
        val arr = parseJsonOrNull(raw) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id")
            val sessionId = o.str("sessionId")
            if (id.isBlank() || sessionId.isBlank()) null else OfflineDraft(
                id = id,
                sessionId = sessionId,
                text = o.str("text"),
                mode = o.str("mode").ifBlank { "queue" },
                clientMessageId = o.str("clientMessageId"),
                createdAt = o.long("createdAt"),
                attempts = o.int("attempts"),
                lastError = o.str("lastError"),
            )
        }
    }

    private fun persist() {
        val arr = JsonArray(_drafts.value.map { d ->
            jsonOf(
                "id" to d.id, "sessionId" to d.sessionId, "text" to d.text, "mode" to d.mode,
                "clientMessageId" to d.clientMessageId, "createdAt" to d.createdAt,
                "attempts" to d.attempts, "lastError" to d.lastError.ifBlank { null },
            )
        })
        prefs.edit().putString(KEY_QUEUE, DshJson.encodeToString(JsonArray.serializer(), arr)).apply()
    }

    companion object {
        private const val PREFS_NAME = "dsh_offline_drafts"
        private const val KEY_QUEUE = "queue"

        @Volatile
        private var instance: OfflineDraftQueue? = null

        /** 全局单例（聊天页、横幅、后台恢复共用一份队列状态）。 */
        fun get(context: Context): OfflineDraftQueue =
            instance ?: synchronized(this) {
                instance ?: OfflineDraftQueue(context).also { instance = it }
            }
    }
}
