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
}
