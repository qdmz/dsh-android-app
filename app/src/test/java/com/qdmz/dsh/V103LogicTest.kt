package com.qdmz.dsh

import com.qdmz.dsh.core.jsonOf
import com.qdmz.dsh.ui.components.HostVoice
import com.qdmz.dsh.ui.screens.ChatController
import com.qdmz.dsh.ui.screens.findDefaultTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.0.3 新增的纯逻辑：默认模型落点查找、排队条正文、WAV 打包。 */
class V103LogicTest {
    private val cur = jsonOf("provider" to "deepseek", "model" to "deepseek-chat")

    @Test fun defaultTargetUniqueNested() {
        val ns = listOf(
            jsonOf("ns" to "agent-default-model", "revision" to 3, "value" to mapOf("defaultModel" to mapOf("provider" to "deepseek", "model" to "deepseek-chat", "reasoningEffort" to "high"))),
            jsonOf("ns" to "ui", "revision" to 1, "value" to mapOf("theme" to "dark")),
        )
        val t = findDefaultTarget(ns, cur)!!
        assertEquals("agent-default-model", t.ns)
        assertEquals(listOf("defaultModel"), t.path)
        assertEquals(3L, t.revision)
        assertEquals(true, t.hasEffort)
    }

    @Test fun defaultTargetAmbiguousPrefersModelNamespace() {
        val ns = listOf(
            jsonOf("ns" to "subagent", "value" to mapOf("provider" to "deepseek", "model" to "deepseek-chat")),
            jsonOf("ns" to "llm-default-model", "value" to mapOf("provider" to "deepseek", "model" to "deepseek-chat")),
        )
        assertEquals("llm-default-model", findDefaultTarget(ns, cur)!!.ns)
    }

    @Test fun defaultTargetRefusesToGuess() {
        val ns = listOf(
            jsonOf("ns" to "a-model", "value" to mapOf("provider" to "deepseek", "model" to "deepseek-chat")),
            jsonOf("ns" to "b-model", "value" to mapOf("default" to mapOf("provider" to "deepseek", "model" to "deepseek-chat"))),
        )
        assertNull(findDefaultTarget(ns, cur))
        assertNull(findDefaultTarget(listOf(jsonOf("ns" to "x", "value" to mapOf("provider" to "other", "model" to "m"))), cur))
    }

    @Test fun queueTextAndEdit() {
        val item = jsonOf("id" to "q1", "placement" to "queued", "message" to mapOf("id" to "q1", "content" to listOf(mapOf("type" to "text", "text" to "你好"))))
        assertEquals("你好", ChatController.queueText(item))
        assertEquals("改过", ChatController.queueText(ChatController.withQueueText(item, "改过")))
    }

    @Test fun wavHeader() {
        val pcm = ByteArray(32000)
        val w = HostVoice.wav(pcm)
        assertEquals(44 + 32000, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4)); assertEquals("data", String(w, 36, 4))
        val rate = (w[24].toInt() and 0xff) or ((w[25].toInt() and 0xff) shl 8) or ((w[26].toInt() and 0xff) shl 16)
        assertEquals(16000, rate)
    }
}
