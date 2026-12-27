package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 5 批 UI 层修复的解析/纯函数回归（#244 #245–#249 #255–#258）。 */
class UiBatch5Test {

    @Test
    fun headingRequiresSpaceAfterHash() {
        val blocks = parseMarkdown("#话题 不是标题\n\n## 真标题")
        assertTrue(blocks.none { it is MdBlock.Heading && it.text.contains("话题") })
        val h = blocks.filterIsInstance<MdBlock.Heading>().firstOrNull()
        assertNotNull(h)
        assertEquals("真标题", h!!.text)
        assertEquals(2, h.level)
    }

    @Test
    fun consecutiveQuoteLinesMergeIntoOneBlock() {
        val blocks = parseMarkdown("> 第一行\n> 第二行\n>无空格")
        val quotes = blocks.filterIsInstance<MdBlock.Quote>()
        assertEquals(1, quotes.size)
        assertEquals("第一行\n第二行\n无空格", quotes[0].text)
    }

    @Test
    fun tableSupportsEscapedPipeAndStrictSeparator() {
        val md = "| A | B |\n| --- | --- |\n| x \\| y | 2 |"
        val t = parseMarkdown(md).filterIsInstance<MdBlock.Table>().firstOrNull()
        assertNotNull(t)
        assertEquals(listOf("A", "B"), t!!.header)
        assertEquals(listOf("x | y", "2"), t.rows[0])

        // 每列不足 3 个 - 的分隔行不算表格
        val bad = "| A | B |\n| - | - |\n| 1 | 2 |"
        assertTrue(parseMarkdown(bad).none { it is MdBlock.Table })
    }

    @Test
    fun plusMarkerIsBullet() {
        val blocks = parseMarkdown("+ 甲\n+ 乙")
        assertEquals(listOf("甲", "乙"), blocks.filterIsInstance<MdBlock.Bullet>().map { it.text })
    }

    @Test
    fun inlineFenceTildeIsNormalized() {
        val out = normalizeFences("前言~~~kotlin\nval a = 1\n~~~")
        assertEquals("前言\n~~~kotlin\nval a = 1\n~~~", out)
    }

    @Test
    fun looseHtmlOnlyWrapsLineStartHtml() {
        val mention = "怎么用 <html> 标签"
        assertEquals(mention, wrapLooseHtml(mention))
        val doc = "<!doctype html><html><body>x</body></html>"
        val wrapped = wrapLooseHtml(doc)
        assertTrue(wrapped.contains("```webview"))
        assertTrue(wrapped.contains(doc))
    }

    @Test
    fun mathDeepNestingIsBounded() {
        val src = "\\sqrt{".repeat(80) + "x" + "}".repeat(80)
        val out = mathAnnotated(src).text
        assertTrue(out.isNotEmpty())
    }

    @Test
    fun longCodeFallsBackToPlainTokens() {
        val code = "a\n".repeat(30_001)
        val lines = highlightCode(code, "kotlin")
        assertEquals(30_002, lines.size)
        assertTrue(lines.flatten().all { it.kind == CodeTokenKind.Plain })
    }

    @Test
    fun stringEndsAtLineEndUnlessBackslash() {
        val lines = highlightCode("val a = \"x\nval b = \"y\"", "kotlin")
        val firstStrings = lines[0].filter { it.kind == CodeTokenKind.String }
        assertEquals(listOf("\"x"), firstStrings.map { it.text })
        assertTrue(lines[1].any { it.kind == CodeTokenKind.String && it.text == "\"y\"" })
        // 行尾反斜杠续行：第二行仍归同一个字符串（token 按行切分，换行符不进 token）
        val cont = highlightCode("val s = \"a\\\nb\"", "kotlin")
        val l0 = cont[0].filter { it.kind == CodeTokenKind.String }.map { it.text }
        val l1 = cont[1].filter { it.kind == CodeTokenKind.String }.map { it.text }
        assertEquals(listOf("\"a\\"), l0)
        assertEquals(listOf("b\""), l1)
    }

    @Test
    fun markupFamilySkipsQuoteStateMachine() {
        val lines = highlightCode("<div class=\"a\"></div>", "html")
        assertFalse(lines.flatten().any { it.kind == CodeTokenKind.String })
    }

    @Test
    fun multiCopyKeepsLeadingIndent() {
        val text = buildMultiCopyText(listOf("助手" to "  缩进正文  "))
        assertEquals("助手：  缩进正文", text)
    }
}
