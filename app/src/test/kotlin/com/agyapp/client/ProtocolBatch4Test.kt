package com.agyapp.client

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class ProtocolBatch4Test {

    private fun turn(role: Role, text: String, id: String = ""): Turn =
        Turn(role = role, text = text, meta = "", id = id)

    @Test
    fun openAiSseErrorEvent_andToolIndexFallback() {
        val err = parseOpenAiSseLine("""data: {"error":{"message":"quota exceeded"}}""")
        assertEquals("quota exceeded", err?.errorMessage)
        val tool = parseOpenAiSseLine(
            """data: {"choices":[{"delta":{"tool_calls":[{"id":"c1","function":{"name":"read_file","arguments":"{}"}}]}}]}""",
        )
        val tc = tool?.toolCalls?.firstOrNull()
        assertEquals(0, tc?.index)
        assertEquals("read_file", tc?.name)
    }

    @Test
    fun trimHistoryForBudget_keepsRecentAndAtLeastOne() {
        val hist = listOf(
            turn(Role.User, "a".repeat(10), "1"),
            turn(Role.Agent, "b".repeat(10), "2"),
            turn(Role.User, "c".repeat(10), "3"),
        )
        assertEquals(listOf("2", "3"), trimHistoryForBudget(hist, maxChars = 25).map { it.id })
        assertEquals(listOf("3"), trimHistoryForBudget(hist, maxChars = 5).map { it.id })
        assertEquals(hist, trimHistoryForBudget(hist, maxChars = 100))
    }

    @Test
    fun finishReasonHint_mapsTruncationAndSafety() {
        assertEquals("输出被截断", finishReasonHint("length"))
        assertEquals("输出被截断", finishReasonHint("MAX_TOKENS"))
        assertEquals("内容被安全策略拦截", finishReasonHint("SAFETY"))
        assertEquals("内容被安全策略拦截", finishReasonHint("content_filter"))
        assertEquals(null, finishReasonHint("stop"))
        assertEquals(null, finishReasonHint(""))
    }

    @Test
    fun responsesFailed_carriesErrorCodeAndMessage() {
        val d = parseResponsesSseLine(
            """data: {"type":"response.failed","response":{"status":"failed","error":{"code":"server_error","message":"boom"}}}""",
        )
        assertTrue(d?.done == true)
        assertEquals("[server_error] boom", d?.errorMessage)
        val ok = parseResponsesSseLine(
            """data: {"type":"response.completed","response":{"status":"completed"}}""",
        )
        assertEquals("", ok?.errorMessage)
    }

    @Test
    fun geminiThought_promptFeedback_andSignatureScan() {
        val thought = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"text":"思考","thought":true},{"text":"回答"}]}}]}""",
        )
        assertEquals("思考", thought?.reasoning)
        assertEquals("回答", thought?.content)
        val blocked = parseGeminiSseLine("""data: {"promptFeedback":{"blockReason":"SAFETY"}}""")
        assertEquals("Gemini 拦截：SAFETY", blocked?.errorMessage)
        val calls = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"a","args":{}}},{"functionCall":{"name":"b","args":{}}}]}}]}""",
            5,
        )
        assertEquals(listOf(5, 6), calls?.toolCalls?.map { it.index })
        val sig = parseGeminiSseLine(
            """data: {"candidates":[{"content":{"parts":[{"text":"x"},{"thoughtSignature":"gem_s"}]}}]}""",
        )
        assertEquals("gem_s", sig?.thinkingSignature)
    }

    @Test
    fun convertChatTools_anthropicDefaultSchema_andChatDeepCopy() {
        val tools = JSONArray().put(
            JSONObject().put("type", "function").put(
                "function",
                JSONObject().put("name", "no_params").put("description", "d"),
            ),
        )
        val anth = convertChatTools(tools, ProviderProtocol.AnthropicMessages)
        val schema = anth.getJSONObject(0).optJSONObject("input_schema")
        assertNotNull(schema)
        assertEquals("object", schema?.optString("type"))
        val chat = convertChatTools(tools, ProviderProtocol.OpenAiChat)
        chat.getJSONObject(0).put("mutated", true)
        assertFalse(tools.getJSONObject(0).has("mutated"))
    }

    @Test
    fun applyBackendParams_systemEquality_geminiOverwrite_andTemperatureSkip() {
        val cfg = OpenAiConfig(
            baseUrl = "https://api.example.com/v1",
            apiKey = "k",
            model = "m",
            protocol = ProviderProtocol.OpenAiChat,
            systemPrompt = "SYS",
            temperature = 0.7,
            maxTokens = 0,
        )
        val chat = JSONObject().put(
            "messages",
            JSONArray().put(JSONObject().put("role", "system").put("content", "SYS")),
        )
        applyBackendParams(chat, ProviderProtocol.OpenAiChat, cfg)
        assertEquals(1, chat.getJSONArray("messages").length())
        assertEquals("SYS", chat.getJSONArray("messages").getJSONObject(0).getString("content"))

        val gem = JSONObject().put(
            "systemInstruction",
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "OLD"))),
        )
        applyBackendParams(gem, ProviderProtocol.Gemini, cfg)
        val parts = gem.getJSONObject("systemInstruction").getJSONArray("parts")
        assertEquals(1, parts.length())
        assertEquals("SYS", parts.getJSONObject(0).getString("text"))

        val oSeries = cfg.copy(model = "o3-mini")
        val oBody = JSONObject()
        applyBackendParams(oBody, ProviderProtocol.OpenAiChat, oSeries)
        assertFalse(oBody.has("temperature"))

        val thinkingBody = JSONObject()
        applyBackendParams(thinkingBody, ProviderProtocol.AnthropicMessages, cfg.copy(model = "claude"), thinkingEnabled = true)
        assertFalse(thinkingBody.has("temperature"))
    }

    @Test
    fun protoEndpoint_keepsAlreadyStreamingGeminiUrl() {
        assertEquals(
            "https://g.example.com/v1beta/models/gemini-2.5-pro:streamGenerateContent?alt=sse",
            protoEndpoint(
                "https://g.example.com/v1beta/models/gemini-2.5-pro:streamGenerateContent?alt=sse",
                ProviderProtocol.Gemini,
                "gemini-2.5-pro",
            ),
        )
    }

    @Test
    fun estimateTokens_iteratesCodePoints() {
        assertEquals(1, estimateTokens("😀😀😀😀"))
        assertEquals(1, estimateTokens("\uD840\uDC00"))
        assertEquals(0, estimateTokens("   "))
    }

    @Test
    fun executeToolDirect_invalidArgsJsonReturnsArgError() {
        val out = executeToolDirect("read_file", "{not json")
        assertTrue(out.startsWith("[ARG] 参数 JSON 无法解析"))
    }

    @Test
    fun probeCacheKey_sha256Hex_andStatusModelNotFoundRejected() {
        val key = protoProbeCacheKey("https://api.example.com/v1", "gpt-5")
        assertTrue(key.startsWith("proto_probe_"))
        assertEquals("proto_probe_".length + 16, key.length)
        assertFalse(probeStatusSupported(ProbeStatus(400, "端点可达但请求被拒 HTTP 400 The model x does not exist")))
        assertTrue(probeStatusSupported(ProbeStatus(400, "端点可达但请求被拒 HTTP 400 invalid request")))
        assertFalse(probeStatusSupported(ProbeStatus(400, "端点可达但请求被拒 HTTP 400 invalid model")))
        assertFalse(probeStatusSupported(ProbeStatus(400, "端点可达但请求被拒 HTTP 400 model_not_found")))
    }

    @Test
    fun probeBodyFor_withoutMaxTokensDropsField() {
        assertFalse(JSONObject(probeBodyFor(ProviderProtocol.OpenAiChat, "m", includeMaxTokens = false)).has("max_tokens"))
        assertFalse(JSONObject(probeBodyFor(ProviderProtocol.AnthropicMessages, "m", includeMaxTokens = false)).has("max_tokens"))
        assertTrue(JSONObject(probeBodyFor(ProviderProtocol.OpenAiChat, "m")).has("max_tokens"))
    }

    @Test(timeout = 15_000)
    fun probeHttp_retries400WithoutMaxTokens_andEmptyModelsFails() {
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            if (path.endsWith("/models")) {
                val body = """{"data":[]}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                val req = ex.requestBody.readBytes().decodeToString()
                hits.incrementAndGet()
                if (req.contains("max_tokens") || req.contains("max_completion_tokens")) {
                    val body = """{"error":{"message":"max_tokens is not supported"}}""".toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(400, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                } else {
                    val body = """{"choices":[]}""".toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}/v1"
            val st = probeHttp(base, "k", "m", ProviderProtocol.OpenAiChat, 5_000)
            assertEquals(200, st.code)
            assertEquals(2, hits.get())
            val models = probeModelsList(base, "k", ProviderProtocol.OpenAiChat, 5_000, null)
            assertFalse(models.ok)
            assertEquals(0, models.count)
            assertEquals("模型列表为空", models.error)
        } finally {
            server.stop(0)
        }
    }
}
