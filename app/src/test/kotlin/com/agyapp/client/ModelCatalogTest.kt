package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    private val fixture20 = """
        ERROR: logging before google.Init: I1213 22:28:00.000000 1 server_zerog.go:66] Initialized Android local timezone to Asia/Shanghai
        Fetching available models...
        gemini-4-neon-high	Gemini 4 Neon (High)
        gemini-4-neon-xhigh	Gemini 4 Neon (XHigh)
        gemini-4-neon-medium	Gemini 4 Neon (Medium)
        gemini-4-neon-low	Gemini 4 Neon (Low)
        gemini-4-carbon-medium	Gemini 4 Carbon (Medium)
        gemini-4-carbon-high	Gemini 4 Carbon (High)
        gemini-4-carbon-low	Gemini 4 Carbon (Low)
        gemini-4-hydrogen-high	Gemini 4 Hydrogen (High)
        gemini-4-hydrogen-xhigh	Gemini 4 Hydrogen (XHigh)
        gemini-4-hydrogen-medium	Gemini 4 Hydrogen (Medium)
        gemini-4-hydrogen-low	Gemini 4 Hydrogen (Low)
        gemini-pro-orchestrator-neon	Orchestrator (Neon)
        gemini-pro-orchestrator	Orchestrator (Carbon)
        gemini-pro-orchestrator-argon	Orchestrator (Argon)
        claude-opus-5-5-low	Claude Opus 5.5 (Low)
        claude-opus-5-5-medium	Claude Opus 5.5 (Medium)
        claude-opus-5-5-high	Claude Opus 5.5 (High)
        claude-sonnet-5-5-low	Claude Sonnet 5.5 (Low)
        claude-sonnet-5-5-medium	Claude Sonnet 5.5 (Medium)
        claude-sonnet-5-5-high	Claude Sonnet 5.5 (High)
    """.trimIndent()

    @Test
    fun parsesTwentyModelsWithOriginalDisplayNames() {
        val parsed = parseModelsOutput(fixture20)
        assertEquals(20, parsed.size)
        val map = parsed.toMap()
        assertEquals("Claude Opus 5.5 (Low)", map["claude-opus-5-5-low"])
        assertEquals("Gemini 4 Hydrogen (High)", map["gemini-4-hydrogen-high"])
        assertEquals("Claude Opus 5.5 (Low)", formatModelLabel("claude-opus-5-5-low", map))
        assertEquals("Gemini 4 Hydrogen (High)", formatModelLabel("gemini-4-hydrogen-high", map))
    }

    @Test
    fun handlesEmptyAndSingleLineGracefully() {
        assertTrue(parseModelsOutput("").isEmpty())
        assertTrue(parseModelsOutput("   \nFetching available models...\nError: Please sign in").isEmpty())

        val single = parseModelsOutput("claude-opus-5-5-low\tClaude Opus 5.5 (Low)")
        assertEquals(1, single.size)
        assertEquals("claude-opus-5-5-low", single[0].first)
        assertEquals("Claude Opus 5.5 (Low)", single[0].second)
        // 无映射时回落格式化也不应拼出 "5 5"
        assertEquals("Claude Opus 5.5 · 低思考", formatModelLabel("claude-opus-5-5-low", emptyMap()))
    }
}
