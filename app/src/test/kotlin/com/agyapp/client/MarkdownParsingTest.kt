package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParsingTest {
    @Test
    fun uiFence_validJson_becomesUiCards() {
        val md = "前言\n```ui\n{\"type\":\"hero\",\"title\":\"T\",\"data\":{\"value\":\"1\"}}\n```"
        val blocks = parseMarkdown(md)
        assertTrue(blocks.any { it is MdBlock.UiCards })
    }

    @Test
    fun uiFence_unclosed_becomesUiPending() {
        val blocks = parseMarkdown("```ui\n{\"type\":\"hero\"")
        assertTrue(blocks.any { it is MdBlock.UiPending })
    }

    @Test
    fun uiFence_badJson_becomesUiCardError() {
        val blocks = parseMarkdown("```ui\n{not json}\n```")
        assertTrue(blocks.any { it is MdBlock.UiCardError })
    }

    @Test
    fun calloutFence_parses() {
        val blocks = parseMarkdown("```callout\n标题\n@标签\n说明\n```")
        val c = blocks.filterIsInstance<MdBlock.Callout>().firstOrNull()
        assertTrue(c != null)
        assertEquals("标题", c!!.title)
        assertEquals("标签", c.tag)
        assertEquals("说明", c.note)
    }

    @Test
    fun compareFence_withTitle_parses() {
        val blocks = parseMarkdown("```compare 方案对比\nA | 摘要 | 推荐 | green\nB | 摘要 | 备选 | blue\n```")
        val c = blocks.filterIsInstance<MdBlock.Compare>().firstOrNull()
        assertTrue(c != null)
        assertEquals("方案对比", c!!.title)
        assertEquals(2, c.items.size)
        assertEquals("A", c.items[0].name)
    }

    @Test
    fun webviewFence_heightAndTitle_parses() {
        val blocks = parseMarkdown("```webview 320 我的图表\n<html><body>x</body></html>\n```")
        val w = blocks.filterIsInstance<MdBlock.WebView>().firstOrNull()
        assertTrue(w != null)
        assertEquals(320, w!!.heightDp)
        assertEquals("我的图表", w.title)
    }

    @Test
    fun inlineFenceAtLineEnd_isNormalized() {
        val md = "我再查一下。```callout\n标题\n@标签\n说明\n```"
        val blocks = parseMarkdown(md)
        assertTrue(blocks.any { it is MdBlock.Callout })
    }

    @Test
    fun bareHtml_isWrappedAsWebView() {
        val md = "前言\n<!doctype html><html><head></head><body><h1>x</h1></body></html>"
        val blocks = parseMarkdown(md)
        assertTrue(blocks.any { it is MdBlock.WebView })
    }

    @Test
    fun table_parsesRows() {
        val blocks = parseMarkdown("| A | B |\n|---|---|\n| 1 | 2 |\n")
        val t = blocks.filterIsInstance<MdBlock.Table>().firstOrNull()
        assertTrue(t != null)
        assertEquals(listOf("A", "B"), t!!.header)
        assertEquals(listOf(listOf("1", "2")), t.rows)
    }

    @Test
    fun ruleLine_becomesRuleBlock() {
        val blocks = parseMarkdown("上文\n\n---\n\n下文")
        assertTrue(blocks.any { it is MdBlock.Rule })
    }

    @Test
    fun mathBoxed_isUnwrapped() {
        val t = mathAnnotated("\\boxed{y'=-\\sin x \\cdot e^{\\cos x}}").text
        assertTrue(t.contains("y'"))
        assertTrue(!t.contains("boxed"))
    }

    @Test
    fun mathNodes_boxed_keepsFrac() {
        val nodes = parseMathNodes("\\boxed{\\frac{1}{2}}")
        val boxed = nodes.filterIsInstance<MathNode.Boxed>().firstOrNull()
        assertTrue(boxed != null)
        assertTrue(boxed!!.child is MathNode.Frac)
    }

    @Test
    fun math_moreCommands_rendered() {
        assertEquals("1/2", mathAnnotated("\\dfrac{1}{2}").text)
        assertEquals("ℝ", mathAnnotated("\\mathbb{R}").text)
        assertEquals("x", mathAnnotated("\\textcolor{red}{x}").text)
        assertEquals("C(n,k)", mathAnnotated("\\binom{n}{k}").text)
    }
}
