package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathTest {

    @Test
    fun superscriptKeepsBaselineShift() {
        val a = mathAnnotated("x^{\\cos x}")
        assertEquals("xcos x", a.text)
        assertTrue(a.spanStyles.any { it.item.baselineShift != null })
    }

    @Test
    fun subscriptKeepsBaselineShift() {
        val a = mathAnnotated("a_{n+1}")
        assertEquals("an+1", a.text)
        assertTrue(a.spanStyles.any { it.item.baselineShift != null })
    }

    @Test
    fun inlineFracStaysCompact() {
        assertEquals("1/y", mathAnnotated("\\frac{1}{y}").text)
        assertEquals("(cos x)/x", mathAnnotated("\\frac{\\cos x}{x}").text)
    }

    @Test
    fun commandsBecomeUnicode() {
        assertEquals("ln y", mathAnnotated("\\ln y").text)
        assertEquals("α ≤ β", mathAnnotated("\\alpha \\le \\beta").text)
        assertEquals("\u2003", mathAnnotated("\\quad").text)
        assertEquals("(x)", mathAnnotated("\\left(x\\right)").text)
        assertEquals("√2", mathAnnotated("\\sqrt{2}").text)
    }

    @Test
    fun blockFracBecomesRealNode() {
        val nodes = parseMathNodes("\\frac{1}{y} \\cdot y' = x^x (\\ln x + 1)")
        assertEquals(2, nodes.size)
        val frac = nodes[0] as MathNode.Frac
        assertEquals("1", (frac.num as MathNode.Span).annotated.text)
        assertEquals("y", (frac.den as MathNode.Span).annotated.text)
        val tail = nodes[1] as MathNode.Span
        assertEquals(" · y' = xx (ln x + 1)", tail.annotated.text)
    }

    @Test
    fun blockNestedFracAndSqrt() {
        val nodes = parseMathNodes("\\sqrt{\\frac{a}{b}}")
        assertEquals(1, nodes.size)
        val sqrt = nodes[0] as MathNode.Sqrt
        val inner = sqrt.body as MathNode.Frac
        assertEquals("a", (inner.num as MathNode.Span).annotated.text)
        assertEquals("b", (inner.den as MathNode.Span).annotated.text)
        assertNotNull(sqrt)
    }
}
