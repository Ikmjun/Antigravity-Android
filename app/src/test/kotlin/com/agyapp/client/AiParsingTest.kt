package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiParsingTest {
    @Test
    fun parseAiCards_singleObject_normalizesAlias() {
        val r = parseAiCards("""{"type":"statistic_card","title":"指标","data":{"items":[{"label":"CPU","value":"42","unit":"%"}]}}""")
        assertTrue(r is AiCardParseResult.Ok)
        val cards = (r as AiCardParseResult.Ok).cards
        assertEquals(1, cards.size)
        assertEquals("statistic", cards[0].type)
        assertEquals("指标", cards[0].title)
    }

    @Test
    fun parseAiCards_array_unknownTypeDegrades() {
        val r = parseAiCards("""[{"type":"foo","title":"X"},{"type":"compare","title":"对比"}]""")
        assertTrue(r is AiCardParseResult.Ok)
        val cards = (r as AiCardParseResult.Ok).cards
        assertEquals(2, cards.size)
        assertEquals("unknown", cards[0].type)
        assertEquals("foo", cards[0].rawType)
        assertEquals("comparison", cards[1].type)
    }

    @Test
    fun parseAiCards_invalidReturnsError() {
        assertTrue(parseAiCards("") is AiCardParseResult.Error)
        assertTrue(parseAiCards("hello") is AiCardParseResult.Error)
        assertTrue(parseAiCards("{\"type\":") is AiCardParseResult.Error)
    }

    @Test
    fun aiCardToText_hero_readableNotRawJson() {
        val c = (parseAiCards("""{"type":"hero","title":"结论","data":{"value":"42","unit":"%","tag":"高","note":"说明"}}""") as AiCardParseResult.Ok).cards[0]
        val t = aiCardToText(c)
        assertTrue(t.contains("结论"))
        assertTrue(t.contains("42%"))
        assertTrue(!t.contains("\"type\""))
    }

    @Test
    fun aiCardToText_table_hasPipeTable() {
        val c = (parseAiCards("""{"type":"table","title":"表","data":{"columns":["A","B"],"rows":[["1","2"],["3","4"]]}}""") as AiCardParseResult.Ok).cards[0]
        val t = aiCardToText(c)
        assertTrue(t.contains("A | B"))
        assertTrue(t.contains("1 | 2"))
    }
}
