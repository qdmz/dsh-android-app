package com.qdmz.dsh.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactsTest {
    private fun msg(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

    @Test fun presentedFilesFirst() {
        val m = msg("""{"id":"m1","time":100,"text":"做好了","presentedFiles":[{"path":"/home/u/out/video.mp4","name":"video.mp4","size":12345}]}""")
        val a = artifactsOfMessage(m)
        assertEquals(1, a.size)
        assertEquals(ArtifactRef.Kind.VIDEO, a[0].kind)
        assertEquals(12345L, a[0].size)
        assertTrue(a[0].fromPresented)
    }

    @Test fun textPathsAndLinks() {
        val m = msg("""{"id":"m2","text":"报告在 ~/workspace/report/index.html，视频 /data/clips/demo.mp4，下载 https://example.com/files/a.zip，官网 https://example.com/about 不是文件"}""")
        val paths = artifactsOfMessage(m).map { it.path }
        assertTrue(paths.any { it.endsWith("index.html") })
        assertTrue(paths.any { it == "/data/clips/demo.mp4" })
        assertTrue(paths.any { it == "https://example.com/files/a.zip" })
        assertTrue(paths.none { it.contains("/about") })
    }

    @Test fun markdownLinkLabel() {
        val m = msg("""{"id":"m3","text":"[演示页](https://x.dev/demo.html)"}""")
        val a = artifactsOfMessage(m)
        assertEquals(1, a.size)
        assertEquals("演示页", a[0].name)
        assertEquals(ArtifactRef.Kind.HTML, a[0].kind)
    }

    @Test fun sessionDedup() {
        val a = msg("""{"id":"m1","presentedFiles":[{"path":"/a/b.png"}]}""")
        val b = msg("""{"id":"m2","text":"图在 /a/b.png"}""")
        assertEquals(1, artifactsOfSession(listOf(a, b)).size)
    }
}
