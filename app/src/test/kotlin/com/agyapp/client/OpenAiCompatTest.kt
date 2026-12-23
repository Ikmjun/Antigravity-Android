package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatTest {
    @Test
    fun endpoint_appendsChatCompletions() {
        assertEquals("https://api.openai.com/v1/chat/completions", openAiEndpoint("https://api.openai.com/v1"))
    }

    @Test
    fun endpoint_handlesTrailingSlash() {
        assertEquals("https://api.openai.com/v1/chat/completions", openAiEndpoint("https://api.openai.com/v1/"))
    }

    @Test
    fun endpoint_keepsExistingPath() {
        assertEquals("https://x.y/v1/chat/completions", openAiEndpoint("https://x.y/v1/chat/completions"))
    }

    @Test
    fun sse_contentDelta() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"content":"你好"}}]}""")
        assertEquals("你好", d?.content)
        assertFalse(d?.done == true)
    }

    @Test
    fun sse_reasoningContentAndReasoning() {
        val a = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":"思考"}}]}""")
        assertEquals("思考", a?.reasoning)
        val b = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning":"推理"}}]}""")
        assertEquals("推理", b?.reasoning)
    }

    @Test
    fun sse_doneAndNonDataLines() {
        assertTrue(parseOpenAiSseLine("data: [DONE]")?.done == true)
        assertNull(parseOpenAiSseLine(": keep-alive"))
        assertNull(parseOpenAiSseLine(""))
    }

    @Test
    fun sse_malformedDataDoesNotThrow() {
        val d = parseOpenAiSseLine("data: {not json")
        assertNull(d)
    }

    @Test
    fun sse_reasoningChunkWithNullContent_noNullLeak() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":"思考","content":null}}]}""")
        assertEquals("", d?.content)
        assertEquals("思考", d?.reasoning)
    }

    @Test
    fun sse_contentChunkWithNullReasoning_noNullLeak() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":"回答"}}]}""")
        assertEquals("回答", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_missingReasoningField() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"content":"回答"}}]}""")
        assertEquals("回答", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_bothNullDelta() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":null}}]}""")
        assertEquals("", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_nullReasoningContentFallsBackToReasoning() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"reasoning":"推理"}}]}""")
        assertEquals("推理", d?.reasoning)
        assertEquals("", d?.content)
    }

    @Test
    fun sse_noNullLiteralInConcatenatedStream() {
        val lines = listOf(
            """data: {"choices":[{"delta":{"reasoning_content":"想","content":null}}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":null,"content":"答"}}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":null,"content":null}}]}""",
            "data: [DONE]",
        )
        val content = StringBuilder()
        val reasoning = StringBuilder()
        for (l in lines) {
            val d = parseOpenAiSseLine(l) ?: continue
            if (d.done) break
            content.append(d.content)
            reasoning.append(d.reasoning)
        }
        assertEquals("答", content.toString())
        assertEquals("想", reasoning.toString())
    }

    @Test
    fun sse_messageFallbackWhenDeltaMissing() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"message":{"content":"整段回答","reasoning_content":null}}]}""")
        assertEquals("整段回答", d?.content)
        assertEquals("", d?.reasoning)
    }
}
