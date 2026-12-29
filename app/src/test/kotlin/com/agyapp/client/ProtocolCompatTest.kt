package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCompatTest {
    // ---- Responses ----
    @Test
    fun responses_textDelta() {
        val d = parseResponsesSseLine("""data: {"type":"response.output_text.delta","delta":"你好"}""")
        assertEquals("你好", d?.content)
        assertFalse(d?.done == true)
    }

    @Test
    fun responses_reasoningDelta() {
        val a = parseResponsesSseLine("""data: {"type":"response.reasoning_summary_text.delta","delta":"想"}""")
        assertEquals("想", a?.reasoning)
        val b = parseResponsesSseLine("""data: {"type":"response.reasoning_text.delta","delta":"推理"}""")
        assertEquals("推理", b?.reasoning)
    }

    @Test
    fun responses_functionCallAddedAndArgs() {
        val add = parseResponsesSseLine(
            """data: {"type":"response.output_item.added","output_index":2,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"run_command"}}""",
        )
        val tc = add?.toolCalls?.firstOrNull()
        assertNotNull(tc)
        assertEquals(2, tc?.index)
        assertEquals("call_1", tc?.id)
        assertEquals("run_command", tc?.name)
        val args = parseResponsesSseLine(
            """data: {"type":"response.function_call_arguments.delta","output_index":2,"delta":"{\"cmd\":\"ls\"}"}""",
        )
        assertEquals(2, args?.toolCalls?.firstOrNull()?.index)
        assertEquals("{\"cmd\":\"ls\"}", args?.toolCalls?.firstOrNull()?.argsChunk)
    }

    @Test
    fun responses_completedAndDone() {
        val d = parseResponsesSseLine("""data: {"type":"response.completed","response":{"status":"completed"}}""")
        assertTrue(d?.done == true)
        assertEquals("completed", d?.finishReason)
        assertTrue(parseResponsesSseLine("data: [DONE]")?.done == true)
    }

    @Test
    fun responses_completedUsage() {
        val d = parseResponsesSseLine(
            """data: {"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":10,"output_tokens":20,"total_tokens":30}}}""",
        )
        assertEquals(10, d?.promptTokens)
        assertEquals(20, d?.completionTokens)
        assertEquals(30, d?.totalTokens)
    }

    @Test
    fun responses_endpoint() {
        assertEquals(
            "https://api.openai.com/v1/responses",
            protoEndpoint("https://api.openai.com/v1/", ProviderProtocol.OpenAiResponses),
        )
        assertEquals(
            "https://x.y/v1/responses",
            protoEndpoint("https://x.y/v1/responses", ProviderProtocol.OpenAiResponses),
        )
    }

    // ---- Anthropic ----
    @Test
    fun anthropic_textDelta() {
        val d = parseAnthropicSseLine(
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"回答"}}""",
        )
        assertEquals("回答", d?.content)
    }

    @Test
    fun anthropic_thinkingStartAndDelta() {
        val start = parseAnthropicSseLine(
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"先想"}}""",
        )
        assertEquals("先想", start?.reasoning)
        val d = parseAnthropicSseLine(
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"再想"}}""",
        )
        assertEquals("再想", d?.reasoning)
    }

    @Test
    fun anthropic_toolUseStartAndInputJson() {
        val start = parseAnthropicSseLine(
            """data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"read_file"}}""",
        )
        val tc = start?.toolCalls?.firstOrNull()
        assertEquals(1, tc?.index)
        assertEquals("toolu_1", tc?.id)
        assertEquals("read_file", tc?.name)
        val args = parseAnthropicSseLine(
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"path\":"}}""",
        )
        assertEquals(1, args?.toolCalls?.firstOrNull()?.index)
        assertEquals("{\"path\":", args?.toolCalls?.firstOrNull()?.argsChunk)
    }

    @Test
    fun anthropic_messageDeltaAndStop() {
        val d = parseAnthropicSseLine(
            """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}""",
        )
        assertEquals("tool_use", d?.finishReason)
        assertTrue(parseAnthropicSseLine("""data: {"type":"message_stop"}""")?.done == true)
    }

    @Test
    fun anthropic_signatureDelta() {
        val d = parseAnthropicSseLine(
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig_abc"}}""",
        )
        assertEquals("sig_abc", d?.thinkingSignature)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun anthropic_usage_messageStartAndDelta() {
        val start = parseAnthropicSseLine(
            """data: {"type":"message_start","message":{"usage":{"input_tokens":123,"output_tokens":1}}}""",
        )
        assertEquals(123, start?.promptTokens)
        assertEquals(1, start?.completionTokens)
        val delta = parseAnthropicSseLine(
            """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":45}}""",
        )
        assertEquals(45, delta?.completionTokens)
        assertEquals("end_turn", delta?.finishReason)
    }

    @Test
    fun anthropic_endpoint() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            protoEndpoint("https://api.anthropic.com", ProviderProtocol.AnthropicMessages),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            protoEndpoint("https://api.anthropic.com/v1/", ProviderProtocol.AnthropicMessages),
        )
        assertEquals(
            "https://proxy.local/v1/messages",
            protoEndpoint("https://proxy.local/v1/messages", ProviderProtocol.AnthropicMessages),
        )
    }

    // ---- Gemini ----
    @Test
    fun gemini_textDelta() {
        val d = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"text":"你好"}]}}]}""",
        )
        assertEquals("你好", d?.content)
        assertFalse(d?.done == true)
    }

    @Test
    fun gemini_functionCall() {
        val d = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"write_file","args":{"path":"/a","content":"x"}}}]}}]}""",
        )
        val tc = d?.toolCalls?.firstOrNull()
        assertEquals("write_file", tc?.name)
        assertTrue(tc?.argsChunk?.contains("\"path\"") == true)
    }

    @Test
    fun gemini_finishReason() {
        val d = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"text":"完"}]},"finishReason":"STOP"}]}""",
        )
        assertEquals("STOP", d?.finishReason)
        assertEquals("完", d?.content)
    }

    @Test
    fun gemini_thoughtSignatureOnFunctionCall() {
        val d = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"run_command","args":{"cmd":"ls"}},"thoughtSignature":"gem_sig_1"}]}}]}""",
        )
        val tc = d?.toolCalls?.firstOrNull()
        assertEquals("run_command", tc?.name)
        assertEquals("gem_sig_1", tc?.thoughtSignature)
    }

    @Test
    fun gemini_usageMetadata() {
        val d = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"text":"答"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":11,"candidatesTokenCount":22,"totalTokenCount":33}}""",
        )
        assertEquals(11, d?.promptTokens)
        assertEquals(22, d?.completionTokens)
        assertEquals(33, d?.totalTokens)
        val only = parseGeminiSseLine(
            """data: {"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":6,"totalTokenCount":11}}""",
        )
        assertEquals(11, only?.totalTokens)
    }

    @Test
    fun gemini_endpoint() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:streamGenerateContent?alt=sse",
            protoEndpoint(
                "https://generativelanguage.googleapis.com/v1beta/",
                ProviderProtocol.Gemini,
                "gemini-2.5-pro",
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            protoEndpoint(
                "https://generativelanguage.googleapis.com/v1beta",
                ProviderProtocol.Gemini,
                "models/gemini-2.5-flash",
            ),
        )
    }

    @Test
    fun gemini_nonDataLineAndMalformed() {
        assertNull(parseGeminiSseLine(": keep-alive"))
        assertNull(parseGeminiSseLine("data: {not json"))
        assertNull(parseGeminiSseLine(""))
    }

    // ---- 工具声明结构 ----
    @Test
    fun tools_chatStructure() {
        val arr = protoToolsJson(ProviderProtocol.OpenAiChat)
        val first = arr.optJSONObject(0)
        assertEquals("function", first?.optString("type"))
        assertEquals("run_command", first?.optJSONObject("function")?.optString("name"))
    }

    @Test
    fun tools_responsesStructure() {
        val arr = protoToolsJson(ProviderProtocol.OpenAiResponses)
        val first = arr.optJSONObject(0)
        assertEquals("function", first?.optString("type"))
        assertEquals("run_command", first?.optString("name"))
        assertNotNull(first?.optJSONObject("parameters"))
        assertNull(first?.optJSONObject("function"))
    }

    @Test
    fun tools_anthropicStructure() {
        val arr = protoToolsJson(ProviderProtocol.AnthropicMessages)
        val first = arr.optJSONObject(0)
        assertEquals("run_command", first?.optString("name"))
        assertNotNull(first?.optJSONObject("input_schema"))
        assertTrue(first?.optString("type").isNullOrEmpty())
    }

    @Test
    fun tools_geminiStructure() {
        val arr = protoToolsJson(ProviderProtocol.Gemini)
        val decls = arr.optJSONObject(0)?.optJSONArray("functionDeclarations")
        assertNotNull(decls)
        assertEquals(13, decls?.length())
        assertEquals("run_command", decls?.optJSONObject(0)?.optString("name"))
        assertNotNull(decls?.optJSONObject(0)?.optJSONObject("parameters"))
    }

    @Test
    fun modelsEndpoint_perProtocol() {
        assertEquals(
            "https://api.openai.com/v1/models",
            protoModelsEndpoint("https://api.openai.com/v1", ProviderProtocol.OpenAiResponses),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            protoModelsEndpoint("https://api.openai.com/v1/chat/completions", ProviderProtocol.OpenAiChat),
        )
        assertEquals(
            "https://api.anthropic.com/v1/models?limit=100",
            protoModelsEndpoint("https://api.anthropic.com", ProviderProtocol.AnthropicMessages),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models",
            protoModelsEndpoint("https://generativelanguage.googleapis.com/v1beta", ProviderProtocol.Gemini),
        )
    }
}
