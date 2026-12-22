package com.qdmz.dsh.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.1.7：AI 生成标识（复制附标识、文件声明行），与鸿蒙 1.1.1 testai 同口径。 */
class AiMarkTest {
    private val zhNotice = AiMark.FILE_NOTICE_ZH
    private val enNotice = AiMark.FILE_NOTICE_EN

    @Test fun copyMark() {
        assertEquals("（内容由 AI 生成）", AiMark.MARK_ZH)
        assertEquals("(AI-generated)", AiMark.MARK_EN)
        assertEquals("你好\n\n（内容由 AI 生成）", AiMark.withMark("你好", false))
        assertEquals("hello\n\n(AI-generated)", AiMark.withMark("hello", true))
        assertEquals("hi\n\n（内容由 AI 生成）", AiMark.withMark("hi \n\n\t", false))
        assertEquals("", AiMark.withMark("", false))
        assertEquals("  \n", AiMark.withMark("  \n", true))
        assertEquals("x\n\n（内容由 AI 生成）", AiMark.withMark(AiMark.withMark("x", false), false))
        assertEquals("x\n\n(AI-generated)", AiMark.withMark("x\n\n(AI-generated)\n", false))
        assertTrue(AiMark.hasMark("a（内容由 AI 生成）  "))
        assertFalse(AiMark.hasMark("AI 生成 a"))
        assertEquals("## 标题\n\n```js\nx()\n```\n\n（内容由 AI 生成）", AiMark.withMark("## 标题\n\n```js\nx()\n```", false))
    }

    @Test fun headerLines() {
        assertEquals(listOf("md", "gz", "", "", ""), listOf("a/b/README.MD", "x.tar.gz", "Makefile", ".env", "a.").map { AiMark.extOf(it) })
        assertEquals("> 【AI 生成】$zhNotice", AiMark.headerLine("notes.md", false))
        assertEquals("# 【AI 生成】$zhNotice", AiMark.headerLine("x.py", false))
        assertEquals("// [AI-generated] $enNotice", AiMark.headerLine("src/x.kt", true))
        assertEquals("/* [AI-generated] $enNotice */", AiMark.headerLine("a.css", true))
        assertEquals("<!-- 【AI 生成】$zhNotice -->", AiMark.headerLine("index.html", false))
        assertTrue(AiMark.headerLine("q.sql", false)!!.startsWith("-- "))
        assertTrue(AiMark.headerLine("p.tex", false)!!.startsWith("% "))
        assertEquals("【AI 生成】$zhNotice", AiMark.headerLine("a.txt", false))
        assertEquals("【AI 生成】$zhNotice", AiMark.headerLine("LICENSE", false))
        assertTrue(AiMark.headerLine("Dockerfile", false)!!.startsWith("# "))
        assertTrue(AiMark.headerLine(".env", false)!!.startsWith("# "))
        listOf("a.json", "a.csv", "a.tsv", "a.jsonl", "a.png", "a.php", "a.ipynb", "a.pdf", "a.docx", "a.zip", "a.mp4")
            .forEach { assertNull(it, AiMark.headerLine(it, false)) }
    }

    @Test fun stampText() {
        assertEquals("> 【AI 生成】$zhNotice\n# 标题\n正文\n", AiMark.stampTextFile("r.md", "# 标题\n正文\n", false))
        assertEquals("#!/bin/bash\n# 【AI 生成】$zhNotice\necho hi\n", AiMark.stampTextFile("run.sh", "#!/bin/bash\necho hi\n", false))
        assertEquals("#!/usr/bin/env python3\n# [AI-generated] $enNotice\n", AiMark.stampTextFile("run.py", "#!/usr/bin/env python3", true))
        assertEquals("<?xml version=\"1.0\"?>\n<!-- 【AI 生成】$zhNotice -->\n<svg/>", AiMark.stampTextFile("a.svg", "<?xml version=\"1.0\"?>\n<svg/>", false))
        assertEquals("<!DOCTYPE html>\n<!-- [AI-generated] $enNotice -->\n<html></html>", AiMark.stampTextFile("i.html", "<!DOCTYPE html>\n<html></html>", true))
        assertEquals("\uFEFF【AI 生成】$zhNotice\r\nline1\r\nline2", AiMark.stampTextFile("a.txt", "\uFEFFline1\r\nline2", false))
        val once = AiMark.stampTextFile("a.js", "x()\n", false)!!
        assertEquals(once, AiMark.stampTextFile("a.js", once, false))
        assertTrue(AiMark.hasHeader(once))
        assertNull(AiMark.stampTextFile("a.json", "{\"a\":1}", false))
        assertNull(AiMark.stampTextFile("a.txt", "PK\u0003\u0004\u0000\u0000", false))
        assertEquals("> 【AI 生成】$zhNotice\n", AiMark.stampTextFile("a.md", "", false))
    }

    @Test fun stampBytesAndNotice() {
        val md = "# 你好\n".toByteArray()
        assertArrayEquals("> 【AI 生成】$zhNotice\n# 你好\n".toByteArray(), AiMark.stampBytes("a.md", md, false))
        // 非 UTF-8（如 GBK / 二进制）不改写，转为提示
        assertNull(AiMark.stampBytes("a.txt", byteArrayOf(0xC4.toByte(), 0xE3.toByte(), 0x0A, 0xFF.toByte()), false))
        assertTrue(AiMark.needsNotice("pic.png", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertTrue(AiMark.needsNotice("data.json", "{}".toByteArray()))
        assertFalse(AiMark.needsNotice("a.md", md))
    }
}
