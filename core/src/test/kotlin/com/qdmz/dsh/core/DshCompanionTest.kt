package com.qdmz.dsh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DshCompanionTest {
    @Test fun totpRfc6238() {
        // RFC 6238 附录 B，SHA-1 密钥 "12345678901234567890"，T=59s → 94287082（取后 6 位）
        val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        assertEquals("287082", Totp.code(secret, 59_000))
        assertEquals("081804", Totp.code(secret, 1_111_111_109_000))
        assertEquals("287082", Totp.code("otpauth://totp/x?secret=$secret&issuer=t", 59_000))
        assertTrue(Totp.valid("JBSWY3DPEHPK3PXP")); assertFalse(Totp.valid("not base32!"))
    }

    @Test fun siteNormalization() {
        assertEquals("github.com", normSite("https://www.GitHub.com/login?x=1"))
        assertEquals("127.0.0.1", normSite("http://127.0.0.1:18080/login"))
        assertEquals("example.org", normSite(" example.org/path "))
    }

    @Test fun installCommandAndStatus() {
        assertEquals("curl -fsSL ${DshCompanion.INSTALL_URL_CDN} | sudo bash", DshCompanion.installCommand())
        assertEquals("curl -fsSL ${DshCompanion.INSTALL_URL_GITHUB} | bash -s -- --terminal", DshCompanion.installCommand(listOf("terminal"), github = true, sudo = false))
        val st = DshCompanion.parseStatus(parseJsonOrNull("""{"service":"dsh-mobile-companion","version":"1.0.7","claimed":true,"modules":{"credentials":true,"connectors":true,"terminal":{"installed":true,"up":true,"port":8933},"browser":{"cdp":false,"mcp":false}},"pendingRequests":2}""").obj())
        assertTrue(st.installed && st.claimed && st.terminalInstalled && !st.browserCdp); assertEquals(2, st.pending)
        assertFalse(DshCompanion.parseStatus(parseJsonOrNull("""{"service":"other"}""").obj()).installed)
        assertFalse(DshCompanion.parseStatus(null).installed)
    }

    /** 对本机跑着的 companion（build/companion.flag 写 base URL，如 http://127.0.0.1:18932）做配对 + 凭据往返；没有 flag 文件则跳过。 */
    @Test fun liveHub() {
        val flag = File("build/companion.flag").takeIf { it.exists() } ?: return
        val c = DshCompanion.Client(flag.readText().trim())
        val st = c.status(); assertTrue(st.installed)
        if (!st.claimed) c.token = c.claim("junit")
        else c.token = File("build/companion.token").readText().trim()
        val saved = c.saveCredential("junit1", "https://junit.example/login", "u", "p@ss-secret", "JBSWY3DPEHPK3PXP", "n", "server")
        assertEquals("junit.example", saved.str("site"))
        val list = c.credentials()
        assertTrue(list.any { it.str("id") == "junit1" && it.bool("hasPassword") && it.bool("hasTotp") })
        assertFalse(list.toString().contains("p@ss-secret"))
        c.deleteCredential("junit1")
        assertTrue(c.connectors().any { it.str("id") == "aliyundrive" })
    }
}
