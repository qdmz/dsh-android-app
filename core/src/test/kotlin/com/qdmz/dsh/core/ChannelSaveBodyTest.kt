package com.qdmz.dsh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** /channels/save 请求体：新建必须带 apiKey（宿主契约），编辑留空不带字段。 */
class ChannelSaveBodyTest {
    private val models = listOf(jsonOf("id" to "m1", "name" to "m1"))

    @Test fun newChannelCarriesApiKey() {
        val b = DshApi.channelSaveBody(null, "n", "openai-completions", "https://api.example.com/v1", models, " sk-x ")
        assertEquals("sk-x", b.str("apiKey"))
        assertFalse(b.containsKey("id"))
        assertEquals("m1", b.objs("models")[0].str("id"))
    }

    @Test fun editBlankKeyOmitsField() {
        val b = DshApi.channelSaveBody("ch1", "n", "openai-completions", "https://api.example.com/v1", models, "  ")
        assertEquals("ch1", b.str("id"))
        assertFalse(b.containsKey("apiKey"))
    }

    @Test fun editWithKeyCarriesIt() {
        val b = DshApi.channelSaveBody("ch1", "n", "anthropic-messages", "https://api.example.com", models, "sk-y")
        assertEquals("sk-y", b.str("apiKey"))
    }
}
