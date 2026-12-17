package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelsInspectTest {
    private fun items(vararg rows: String): List<JsonObject> = rows.map { DshJson.parseToJsonElement(it) as JsonObject }

    @Test fun absentWithProfileFromMobileHostPath() {
        val (p, prof) = MobileChannels.inspectPlugins(items(
            """{"entryId":"mobile-api","moduleName":"/home/u/.dsh/profiles/mobile/node_modules/dsh-mobile-plugin/lib/index.js","enabled":true,"fiberPhase":"active"}""",
            """{"entryId":"settings","moduleName":"@deepseek-ai/dsh-settings","enabled":true,"fiberPhase":"active"}"""))
        assertEquals(PluginPresence.Absent, p); assertEquals("mobile", prof)
    }

    @Test fun loadedViaBareNameOrPatchPath() {
        assertEquals(PluginPresence.Loaded, MobileChannels.inspectPlugins(items("""{"entryId":"dsh-mobile-channels","moduleName":"dsh-mobile-channels","enabled":true,"fiberPhase":"active"}""")).first)
        val (p, prof) = MobileChannels.inspectPlugins(items("""{"entryId":"x","moduleName":"/h/.dsh/profiles/web/node_modules/dsh-mobile-channels/src/plugin.js","enabled":true,"fiberPhase":"active"}"""))
        assertEquals(PluginPresence.Loaded, p); assertEquals(null, prof)
    }

    @Test fun failedAndCommands() {
        assertEquals(PluginPresence.Failed, MobileChannels.inspectPlugins(items("""{"entryId":"dsh-mobile-channels","moduleName":"dsh-mobile-channels","enabled":true,"fiberPhase":"failed"}""")).first)
        assertTrue(MobileChannels.manualCommand("mobile").startsWith("dsh plugin --profile mobile add https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.2/"))
        assertTrue(MobileChannels.manualCommand("a b;rm").contains("--profile <profile>"))
        assertEquals("curl -fsSL https://github.com/qdmz/dsh-mobile-channels/releases/download/v0.2.2/install.sh | bash", MobileChannels.INSTALL_COMMAND)
    }
}
