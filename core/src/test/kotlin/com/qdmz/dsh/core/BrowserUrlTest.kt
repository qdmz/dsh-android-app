package com.qdmz.dsh.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserUrlTest {
    @Test fun classify() {
        assertEquals(BrowserTarget.Port(5173), BrowserUrl.classify(" 5173 "))
        assertEquals(BrowserTarget.Preview("localhost", 3000, "http", "/a?b=1"), BrowserUrl.classify("localhost:3000/a?b=1"))
        assertEquals(BrowserTarget.Preview("localhost", 8080, "http", "/"), BrowserUrl.classify("http://127.0.0.1:8080"))
        assertEquals(BrowserTarget.Preview("192.168.1.5", 80, "http", "/x"), BrowserUrl.classify("192.168.1.5/x"))
        assertEquals(BrowserTarget.Preview("nas.local", 443, "https", "/"), BrowserUrl.classify("https://nas.local"))
        assertEquals(BrowserTarget.Web("https://example.com/p?q=1"), BrowserUrl.classify("example.com/p?q=1"))
        assertEquals(BrowserTarget.Web("http://example.com"), BrowserUrl.classify("http://example.com"))
        assertEquals(BrowserTarget.Web("https://8.8.8.8/"), BrowserUrl.classify("https://8.8.8.8/"))
        assertEquals(BrowserTarget.DshWeb("/plugins"), BrowserUrl.classify("dsh-web:/plugins"))
        assert(BrowserUrl.classify("ftp://x.com") is BrowserTarget.Invalid)
        assert(BrowserUrl.classify("hello world") is BrowserTarget.Invalid)
        assert(BrowserUrl.classify("99999") is BrowserTarget.Invalid)
        assertEquals("http://localhost:3080/?a=1#h", BrowserUrl.stripToken("http://localhost:3080/?token=abc&a=1#h"))
        assertEquals("http://localhost:3080/", BrowserUrl.stripToken("http://localhost:3080/?token=abc"))
    }
}
