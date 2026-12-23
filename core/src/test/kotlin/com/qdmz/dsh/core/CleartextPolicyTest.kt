package com.qdmz.dsh.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleartextPolicyTest {
    @Test fun privateHosts() {
        for (h in listOf("192.168.1.5", "10.0.0.8", "172.16.3.4", "172.31.255.1", "127.0.0.1",
            "169.254.1.1", "100.100.1.2", "localhost", "nas.local", "router.lan", "myhost",
            "::1", "fe80::1", "fd00::2"))
            assertTrue(h, CleartextPolicy.isPrivateOrLocalHost(h))
        for (h in listOf("8.8.8.8", "172.32.0.1", "192.169.1.1", "example.com", "100.128.0.1",
            "2606:4700::1", ""))
            assertFalse(h, CleartextPolicy.isPrivateOrLocalHost(h))
    }

    @Test fun hostUrls() {
        // https 任意主机；http 只放私网/本机或配对候选
        assertTrue(CleartextPolicy.isAllowedHostUrl("https://relay.example.com", pairedCandidate = false))
        assertTrue(CleartextPolicy.isAllowedHostUrl("http://192.168.1.5:3080", pairedCandidate = false))
        assertTrue(CleartextPolicy.isAllowedHostUrl("http://nas.local:3080", pairedCandidate = false))
        assertFalse(CleartextPolicy.isAllowedHostUrl("http://relay.example.com", pairedCandidate = false))
        assertTrue(CleartextPolicy.isAllowedHostUrl("http://relay.example.com", pairedCandidate = true))
        // 非 http(s) 协议、带账号密码的一律拒绝
        assertFalse(CleartextPolicy.isAllowedHostUrl("ftp://192.168.1.5", pairedCandidate = true))
        assertFalse(CleartextPolicy.isAllowedHostUrl("http://user:pass@192.168.1.5", pairedCandidate = true))
        assertFalse(CleartextPolicy.isAllowedHostUrl("not a url", pairedCandidate = true))
    }
}
