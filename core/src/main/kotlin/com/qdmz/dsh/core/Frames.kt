package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject

/** 审批卡（approval/requested，宿主 mobile/approvals.js cardFrame）。 */
data class ApprovalCard(
    val sessionId: String, val rpcId: String, val approvalId: String,
    val toolName: String, val reason: String, val fact: String, val factHighlight: Boolean, val command: String,
)

data class QuestionOption(val label: String, val description: String)
data class QuestionItem(
    val id: String, val question: String, val header: String, val detail: String,
    val options: List<QuestionOption>, val multiSelect: Boolean, val intentKind: String, val intentApprove: String,
)
data class QuestionCard(val sessionId: String, val rpcId: String, val questions: List<QuestionItem>)

data class LiveSteps(val full: Boolean, val turn: Int, val steps: List<JsonObject>, val keys: List<String>)

/** SSE 帧 → 强类型对象。形状以宿主源码为准，认不出的字段丢掉。 */
object Frames {
    fun type(p: JsonObject) = p.str("type")
    fun seq(p: JsonObject): Long = p.longOrNull("seq") ?: -1

    fun approval(p: JsonObject): ApprovalCard? {
        val rpcId = p.str("rpcId"); val approvalId = p.str("approvalId")
        if (rpcId.isEmpty() || approvalId.isEmpty()) return null
        return ApprovalCard(p.str("sessionId"), rpcId, approvalId, p.str("toolName"), p.str("reason"), p.str("fact"),
            p.bool("factHighlight"), p.str("command"))
    }

    fun question(p: JsonObject): QuestionCard? {
        val rpcId = p.str("rpcId")
        if (rpcId.isEmpty()) return null
        val qs = p.objs("questions").mapNotNull { r ->
            if (r.str("id").isEmpty() || r["question"].prim()?.isString != true) return@mapNotNull null
            val options = r.a("options").mapNotNull { o ->
                o.prim()?.takeIf { it.isString }?.let { QuestionOption(it.content, "") }
                    ?: o.obj()?.takeIf { it.str("label").isNotEmpty() }?.let { QuestionOption(it.str("label"), it.str("description")) }
            }
            val intent = r.o("intent")
            QuestionItem(r.str("id"), r.str("question"), r.str("header"), r.str("detail"), options, r.bool("multiSelect"),
                intent.str("kind"), intent.str("approve"))
        }
        if (qs.isEmpty()) return null
        return QuestionCard(p.str("sessionId"), rpcId, qs)
    }

    fun liveSteps(p: JsonObject): LiveSteps {
        val steps = mutableListOf<JsonObject>()
        val keys = mutableListOf<String>()
        for (entry in p.objs("steps")) {
            val st = entry.o("step") ?: continue
            steps += st
            keys += entry.str("key").ifEmpty { "${steps.size}" }
        }
        return LiveSteps(p.bool("full"), p.int("turn", -1), steps, keys)
    }

    /** 增量 live-steps 帧按 key 覆盖、新 key 追加。 */
    fun mergeLiveSteps(prev: LiveSteps?, frame: LiveSteps): LiveSteps {
        if (frame.full || prev == null) return frame
        val steps = prev.steps.toMutableList()
        val keys = prev.keys.toMutableList()
        frame.steps.forEachIndexed { i, s ->
            val at = keys.indexOf(frame.keys[i])
            if (at >= 0) steps[at] = s else { steps += s; keys += frame.keys[i] }
        }
        return LiveSteps(false, frame.turn, steps, keys)
    }

    /** assistant/chunk 的文本增量（data.chunk.type === 'text-delta'）。 */
    fun chunkText(p: JsonObject): String {
        val chunk = p.o("data").o("chunk") ?: return ""
        return if (chunk.str("type") == "text-delta") chunk.str("text") else ""
    }

    /** 思考增量（reasoning-delta / thinking-delta），用于「思考中」提示。 */
    fun chunkThinking(p: JsonObject): String {
        val chunk = p.o("data").o("chunk") ?: return ""
        val t = chunk.str("type")
        return if (t == "reasoning-delta" || t == "thinking-delta") chunk.str("text") else ""
    }
}
