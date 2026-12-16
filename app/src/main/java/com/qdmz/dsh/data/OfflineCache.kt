package com.qdmz.dsh.data

import android.content.Context
import com.qdmz.dsh.core.DshJson
import com.qdmz.dsh.core.bool
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.objs
import com.qdmz.dsh.core.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * 离线缓存（v1.0.3，对齐鸿蒙 ChatCache）：按宿主 instanceId 隔离，存会话列表与每个会话最近的消息，
 * 断网 / 中转断开时先显示缓存，联网后再刷新覆盖。
 *
 * 布局：files/offline/<sha256(instanceId) 前 16 位>/sessions.json、msg/<sha256(sessionId)>.json。
 * 只存宿主回来的消息快照（不含本地乐观行），每个会话最多 [MAX_MESSAGES] 条，总共最多 [MAX_SESSIONS] 个会话文件（按修改时间淘汰）。
 * 写盘走单线程执行器，不阻塞界面；读很小，调用方在 IO 线程读。
 */
object OfflineCache {
    const val MAX_MESSAGES = 200
    const val MAX_SESSIONS = 60

    private lateinit var root: File
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "dsh-offline-cache").apply { isDaemon = true } }

    fun init(ctx: Context) {
        root = File(ctx.filesDir, "offline").apply { mkdirs() }
    }

    private fun h(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    private fun hostDir(instanceId: String) = File(root, h(instanceId))
    private fun msgFile(instanceId: String, sessionId: String) = File(File(hostDir(instanceId), "msg"), h(sessionId) + ".json")

    private fun writeAtomic(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun readObj(f: File): JsonObject? = try {
        if (f.exists()) DshJson.parseToJsonElement(f.readText()) as? JsonObject else null
    } catch (_: Exception) { null }

    /* ── 会话列表 ── */

    class Snapshot(val items: List<JsonObject>, val savedAt: Long)

    fun saveSessions(instanceId: String?, items: List<JsonObject>) {
        if (instanceId.isNullOrEmpty() || !::root.isInitialized) return
        val body = buildJsonObject { put("savedAt", JsonPrimitive(System.currentTimeMillis())); put("items", JsonArray(items)) }.toString()
        writer.execute { try { writeAtomic(File(hostDir(instanceId), "sessions.json"), body) } catch (_: Exception) {} }
    }

    fun loadSessions(instanceId: String?): Snapshot? {
        if (instanceId.isNullOrEmpty() || !::root.isInitialized) return null
        val o = readObj(File(hostDir(instanceId), "sessions.json")) ?: return null
        return Snapshot(o.objs("items"), o.long("savedAt"))
    }

    /* ── 消息 ── */

    class Messages(val items: List<JsonObject>, val lastSeq: Long, val hasMore: Boolean, val savedAt: Long, val anchorId: String)

    fun saveMessages(instanceId: String?, sessionId: String, items: List<JsonObject>, lastSeq: Long, hasMore: Boolean) {
        if (instanceId.isNullOrEmpty() || !::root.isInitialized) return
        val clean = items.filter { it.str("localState").isEmpty() }
        if (clean.isEmpty()) return
        val tail = if (clean.size > MAX_MESSAGES) clean.takeLast(MAX_MESSAGES) else clean
        val f = msgFile(instanceId, sessionId)
        writer.execute {
            try {
                val anchor = readObj(f)?.str("anchorId") ?: ""
                val body = buildJsonObject {
                    put("savedAt", JsonPrimitive(System.currentTimeMillis()))
                    put("sessionId", JsonPrimitive(sessionId))
                    put("lastSeq", JsonPrimitive(lastSeq))
                    put("hasMore", JsonPrimitive(hasMore || clean.size > MAX_MESSAGES))
                    put("anchorId", JsonPrimitive(anchor))
                    put("items", JsonArray(tail))
                }.toString()
                writeAtomic(f, body)
                prune(f.parentFile)
            } catch (_: Exception) {}
        }
    }

    fun loadMessages(instanceId: String?, sessionId: String): Messages? {
        if (instanceId.isNullOrEmpty() || !::root.isInitialized) return null
        val o = readObj(msgFile(instanceId, sessionId)) ?: return null
        return Messages(o.objs("items"), o.long("lastSeq"), o.bool("hasMore"), o.long("savedAt"), o.str("anchorId"))
    }

    /** 阅读位置：记下屏幕顶部那条消息的 id，下次打开时滚回去。 */
    fun saveAnchor(instanceId: String?, sessionId: String, messageId: String) {
        if (instanceId.isNullOrEmpty() || !::root.isInitialized) return
        val f = msgFile(instanceId, sessionId)
        writer.execute {
            try {
                val o = readObj(f) ?: return@execute
                writeAtomic(f, JsonObject(o.toMutableMap().apply { put("anchorId", JsonPrimitive(messageId)) }).toString())
            } catch (_: Exception) {}
        }
    }

    private fun prune(dir: File?) {
        val files = dir?.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_SESSIONS) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_SESSIONS).forEach { it.delete() }
    }

    /** 解绑宿主时清掉它的缓存。 */
    fun clearHost(instanceId: String) {
        if (!::root.isInitialized) return
        writer.execute { try { hostDir(instanceId).deleteRecursively() } catch (_: Exception) {} }
    }

    fun clearAll() {
        if (!::root.isInitialized) return
        writer.execute { try { root.listFiles()?.forEach { it.deleteRecursively() } } catch (_: Exception) {} }
    }

    /** 占用（字节），设置页显示。 */
    fun sizeBytes(): Long = if (!::root.isInitialized) 0 else root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
