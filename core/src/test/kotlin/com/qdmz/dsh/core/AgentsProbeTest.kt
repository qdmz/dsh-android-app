package com.qdmz.dsh.core

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 扩展包 1.0.8 Agent / 协作群能力探测（见 agents-group-api.md）。 */
class AgentsProbeTest {
    private fun st(json: String) = DshCompanion.parseStatus(DshJson.parseToJsonElement(json).jsonObject)

    @Test fun versionCompare() {
        assertTrue(DshCompanion.versionAtLeast("1.0.8", "1.0.8"))
        assertTrue(DshCompanion.versionAtLeast("1.0.10", "1.0.8"))
        assertTrue(DshCompanion.versionAtLeast("v1.1", "1.0.8"))
        assertFalse(DshCompanion.versionAtLeast("1.0.7", "1.0.8"))
        assertFalse(DshCompanion.versionAtLeast("1.0.8-rc.1".substringBefore('x'), "1.0.9"))
    }

    @Test fun newCompanionWithAgents() {
        val s = st("""{"service":"dsh-mobile-companion","version":"1.0.8","claimed":true,"features":["credentials","agents","groups"],"modules":{"credentials":true,"agents":{"installed":true,"up":true,"mode":"inline","user":"ubuntu"}}}""")
        assertTrue(s.hasAgents); assertFalse(s.agentsTooOld); assertEquals("ubuntu", s.agentsUser)
    }

    @Test fun oldCompanion() {
        val s = st("""{"service":"dsh-mobile-companion","version":"1.0.7","claimed":true,"modules":{"credentials":true}}""")
        assertFalse(s.hasAgents); assertTrue(s.agentsTooOld)
    }

    @Test fun newCompanionWithoutModuleOrServiceDown() {
        val a = st("""{"service":"dsh-mobile-companion","version":"1.0.8","features":["credentials"],"modules":{"agents":{"installed":false,"up":false}}}""")
        assertFalse(a.hasAgents); assertFalse(a.agentsTooOld)
        val b = st("""{"service":"dsh-mobile-companion","version":"1.0.8","features":["credentials"],"modules":{"agents":{"installed":true,"up":false,"mode":"service"}}}""")
        assertFalse(b.hasAgents); assertTrue(b.agentsInstalled)
    }

    @Test fun agentsCommand() {
        assertEquals("curl -fsSL ${DshCompanion.INSTALL_URL_CDN} | sudo bash -s -- --agents", DshCompanion.agentsCommand())
        assertEquals("curl -fsSL ${DshCompanion.INSTALL_URL_GITHUB} | bash -s -- --agents", DshCompanion.agentsCommand(github = true, sudo = false))
    }
}
