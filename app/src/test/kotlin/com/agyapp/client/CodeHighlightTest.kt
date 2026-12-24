package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHighlightTest {

    @Test
    fun kotlinKeywordsAndFunction() {
        val lines = highlightCode("fun main() { val x = 1 }", "kotlin")
        assertEquals(1, lines.size)
        val tokens = lines[0]
        assertTrue(tokens.any { it.kind == CodeTokenKind.Keyword && it.text == "fun" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.Keyword && it.text == "val" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.Function && it.text == "main" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.Number && it.text == "1" })
    }

    @Test
    fun pythonComments() {
        val lines = highlightCode("# note\nx = 2  # tail", "python")
        assertEquals(2, lines.size)
        assertEquals(CodeTokenKind.Comment, lines[0].single().kind)
        assertEquals("# note", lines[0].single().text)
        assertTrue(lines[1].any { it.kind == CodeTokenKind.Comment && it.text == "# tail" })
        assertTrue(lines[1].any { it.kind == CodeTokenKind.Number && it.text == "2" })
    }

    @Test
    fun stringsWithEscapes() {
        val lines = highlightCode("val s = \"a\\\"b\" + 'c'", "kotlin")
        val strings = lines[0].filter { it.kind == CodeTokenKind.String }.map { it.text }
        assertEquals(listOf("\"a\\\"b\"", "'c'"), strings)
    }

    @Test
    fun numbersAndComments() {
        val lines = highlightCode("x = 42 // answer\n/* multi\nline */ y = 3.14", "javascript")
        assertEquals(3, lines.size)
        assertTrue(lines[0].any { it.kind == CodeTokenKind.Number && it.text == "42" })
        assertTrue(lines[0].any { it.kind == CodeTokenKind.Comment && it.text == "// answer" })
        assertTrue(lines[1].any { it.kind == CodeTokenKind.Comment && it.text == "/* multi" })
        assertTrue(lines[2].any { it.kind == CodeTokenKind.Comment && it.text == "line */" })
        assertTrue(lines[2].any { it.kind == CodeTokenKind.Number && it.text == "3.14" })
    }

    @Test
    fun unknownLanguageAllPlain() {
        val code = "hello foo 123\nbar"
        val lines = highlightCode(code, "")
        assertEquals(2, lines.size)
        assertTrue(lines.flatten().all { it.kind == CodeTokenKind.Plain })
        assertEquals(code, lines.joinToString("\n") { line -> line.joinToString("") { it.text } })

        val unknown = highlightCode(code, "brainfuck")
        assertTrue(unknown.flatten().all { it.kind == CodeTokenKind.Plain })
    }

    @Test
    fun lineSplittingPreservesLineCount() {
        val lines = highlightCode("a\n\nb\n", "bash")
        assertEquals(4, lines.size)
        assertEquals("a", lines[0].joinToString("") { it.text })
        assertTrue(lines[1].isEmpty())
        assertEquals("b", lines[2].joinToString("") { it.text })
        assertTrue(lines[3].isEmpty())
    }

    @Test
    fun sqlCaseInsensitiveKeywords() {
        val lines = highlightCode("SELECT id FROM users WHERE id = 1", "sql")
        val kw = lines[0].filter { it.kind == CodeTokenKind.Keyword }.map { it.text }
        assertTrue(kw.contains("SELECT"))
        assertTrue(kw.contains("FROM"))
        assertTrue(kw.contains("WHERE"))
    }

    @Test
    fun jsonKeywords() {
        val lines = highlightCode("{\"a\": true, \"b\": null}", "json")
        val kinds = lines[0].map { it.kind }
        assertTrue(kinds.contains(CodeTokenKind.String))
        assertTrue(lines[0].any { it.kind == CodeTokenKind.Keyword && it.text == "true" })
        assertTrue(lines[0].any { it.kind == CodeTokenKind.Keyword && it.text == "null" })
    }
}
