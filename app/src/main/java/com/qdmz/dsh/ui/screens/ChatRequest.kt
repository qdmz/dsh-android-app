package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.OfflineDraft
import com.qdmz.dsh.data.SendResult
import kotlinx.serialization.json.JsonObject
import java.io.IOException

/** 一次发送的不可变快照。点按重试必须重放原始图文块，而不是重新读取输入框。 */
internal data class ChatRequest(
    val id: String,
    val text: String,
    val blocks: List<JsonObject>,
    val mode: String,
    val selection: JsonObject?,
    val canQueue: Boolean,
) {
    fun localRow() = jsonOf(
        "id" to "local-$id", "role" to "user", "text" to text,
        "clientMessageId" to id, "time" to System.currentTimeMillis(), "localState" to "sending",
        "localBlocks" to blocks, "localMode" to mode, "localSelection" to selection, "canQueue" to canQueue,
    )

    companion object {
        fun create(text: String, attachments: List<Outgoing>, mode: String, selection: JsonObject?): ChatRequest {
            val paths = attachments.mapNotNull { it.hostPath?.let { path -> "@$path" } }
            val body = if (paths.isEmpty()) text else (listOfNotNull(text.takeIf { it.isNotBlank() }) + paths).joinToString("\n")
            val blocks = buildList {
                attachments.filter { it.isImage }.forEach { add(DshApi.imageBlock(it.mediaType, it.base64, it.uploadId, it.name)) }
                if (body.isNotBlank()) add(DshApi.textBlock(body))
            }
            return ChatRequest(DshApi.newClientMessageId(), body, blocks, mode, selection, attachments.isEmpty())
        }

        fun retry(row: JsonObject) = ChatRequest(
            row.str("clientMessageId"), row.str("text"), row.objs("localBlocks"),
            row.str("localMode").ifBlank { "queue" }, row.o("localSelection"), row.bool("canQueue"),
        )

        fun replay(draft: OfflineDraft) = ChatRequest(
            draft.clientMessageId, draft.text, listOf(DshApi.textBlock(draft.text)), draft.mode, draft.modelSelection, true,
        )
    }
}

internal fun Exception.sendFailure() = when {
    this is IOException || (this is ApiError && httpStatus == 0 && code == "network") -> SendResult.OFFLINE
    else -> SendResult.FAILED
}

/** 快照可能与发送交错，保留还未被服务器确认的本地行，包括待手动重试的图片。 */
internal fun reconcileSnapshot(remote: List<JsonObject>, current: List<JsonObject>): List<JsonObject> {
    val confirmed = remote.mapNotNull { it.strOrNull("clientMessageId") }.toSet()
    return remote + current.filter {
        it.str("localState").isNotEmpty() && it.str("clientMessageId") !in confirmed
    }
}
