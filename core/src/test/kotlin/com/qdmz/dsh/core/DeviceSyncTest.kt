package com.qdmz.dsh.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** v1.1.6：换机同步文本识别/新旧格式归一，与零字节关闭的分类（鸿蒙 1.1.1 同口径）。 */
class DeviceSyncTest {
    private fun obj(t: String) = parseJsonOrNull(t).obj()

    @Test fun recognizesSyncText() {
        assertTrue(DeviceSync.isSyncText("""{"type":"dsh-device-sync","v":2,"prefs":{}}"""))
        assertTrue(DeviceSync.isSyncText("  {\"type\":\"dsh-device-sync\"}\n"))
        assertFalse(DeviceSync.isSyncText("dshpair://v1?data=%7B%7D"))
        assertFalse(DeviceSync.isSyncText("""{"type":"dsh-sync-ticket"}"""))
        assertFalse(DeviceSync.isSyncText("{broken"))
        assertFalse(DeviceSync.isSyncText(null))
    }

    @Test fun androidV1() {
        val r = obj("""{"type":"dsh-device-sync","v":1,"prefs":{"theme":"dark","dynamicColor":false,"lang":"en","notify":true,"fontScale":1.1},"hosts":[{"name":"","instanceId":"abcdefghijklmnop"}],"favorites":4}""")
        val p = DeviceSync.prefsOf(r)
        assertEquals("dark", p.str("theme")); assertEquals(true, p.boolOrNull("notify")); assertEquals("en", p.str("lang")); assertEquals(1.1, p.double("fontScale")!!, 1e-9)
        assertEquals(listOf("abcdefghijkl"), DeviceSync.hostLabels(r)); assertEquals(4, DeviceSync.favoritesOf(r))
    }

    @Test fun harmony110WithDuplicates() {
        val r = obj("""{"type":"dsh-device-sync","v":1,"version":1,"prefs":{"theme":"light","notify":false,"lang":"zh"},"hosts":[{"name":"H1","instanceId":"i1"}],"favorites":2,"theme":"light","notify":"0","hostName":"H1","instanceId":"i1","favoritesCount":2}""")
        val p = DeviceSync.prefsOf(r)
        assertEquals("light", p.str("theme")); assertEquals(false, p.boolOrNull("notify")); assertEquals("zh", p.str("lang"))
        assertEquals(listOf("H1"), DeviceSync.hostLabels(r)); assertEquals(2, DeviceSync.favoritesOf(r))
    }

    @Test fun harmonyFlatLegacy() {
        val r = obj("""{"type":"dsh-device-sync","theme":"dark","notify":"1","hostName":"Old","instanceId":"i9","favoritesCount":7}""")
        val p = DeviceSync.prefsOf(r)
        assertEquals("dark", p.str("theme")); assertEquals(true, p.boolOrNull("notify"))
        assertEquals(listOf("Old"), DeviceSync.hostLabels(r)); assertEquals(7, DeviceSync.favoritesOf(r))
    }

    @Test fun dynamicAndBadTheme() {
        val p = DeviceSync.prefsOf(obj("""{"type":"dsh-device-sync","prefs":{"theme":"dynamic"}}"""))
        assertEquals("system", p.str("theme")); assertEquals(true, p.boolOrNull("dynamicColor"))
        assertEquals(null, DeviceSync.prefsOf(obj("""{"type":"dsh-device-sync","prefs":{"theme":"neon"}}""")).strOrNull("theme"))
    }

    @Test fun eofKind() {
        assertEquals("noanswer", DshCompanion.eofKind("route-ok"))
        assertEquals("uncertain", DshCompanion.eofKind("route-truncates"))
        assertEquals("uncertain", DshCompanion.eofKind("unknown"))
        assertEquals("pipe", DshCompanion.eofKind("pipe"))
    }
}
