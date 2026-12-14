package com.qdmz.dsh

import com.qdmz.dsh.ui.components.LineDiff
import com.qdmz.dsh.ui.components.MarkdownParser
import com.qdmz.dsh.ui.components.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    @Test fun blocks() {
        val b = MarkdownParser.parse("# 标题\n\n段落 **粗体**\n\n```kotlin\nval a = 1\n```\n- [x] 完成\n- 普通\n1. 第一\n> 引用\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n---")
        assertTrue(b[0] is MdBlock.Heading)
        assertTrue(b[1] is MdBlock.Para)
        assertEquals("val a = 1", (b[2] as MdBlock.Code).code)
        assertEquals(true, (b[3] as MdBlock.Item).checked)
        assertTrue(b.any { it is MdBlock.Table && it.rows.size == 1 })
        assertTrue(b.last() is MdBlock.Rule)
    }

    @Test fun diff() {
        val d = LineDiff.diff("a\nb\nc", "a\nB\nc")
        assertEquals(listOf(' ', '-', '+', ' '), d.map { it.kind })
    }
}
