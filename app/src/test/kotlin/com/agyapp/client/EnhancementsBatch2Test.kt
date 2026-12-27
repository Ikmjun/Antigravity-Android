package com.agyapp.client

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class EnhancementsBatch2Test {

    // ---- 19 模型能力标注 ----
    @Test fun modelCapabilities_visionModels() {
        assertTrue("vision" in ProviderStore.modelCapabilities("qwen-vl-max"))
        assertTrue("vision" in ProviderStore.modelCapabilities("gemini-2.5-pro"))
        assertTrue("vision" in ProviderStore.modelCapabilities("gpt-4o"))
        assertTrue("vision" in ProviderStore.modelCapabilities("claude-sonnet-4-5"))
        assertTrue("vision" in ProviderStore.modelCapabilities("glm-4.5v"))
        assertFalse("vision" in ProviderStore.modelCapabilities("deepseek-chat"))
        assertFalse("vision" in ProviderStore.modelCapabilities("deepseek-reasoner"))
        // 新命名：gpt-6 / o4 也标 vision
        assertTrue("vision" in ProviderStore.modelCapabilities("gpt-6"))
        assertTrue("vision" in ProviderStore.modelCapabilities("gpt-5.2"))
        assertTrue("vision" in ProviderStore.modelCapabilities("o4-mini"))
        assertTrue("vision" in ProviderStore.modelCapabilities("gemini-3-pro"))
    }

    @Test fun modelCapabilities_reasoningAndTools() {
        val r = ProviderStore.modelCapabilities("deepseek-reasoner")
        assertTrue("reasoning" in r)
        assertTrue("tools" in r)
        assertTrue("reasoning" in ProviderStore.modelCapabilities("qwq-plus"))
        assertTrue("reasoning" in ProviderStore.modelCapabilities("o4-mini"))
        assertTrue("reasoning" in ProviderStore.modelCapabilities("mimo-v2-thinking"))
        assertTrue("reasoning" in ProviderStore.modelCapabilities("gpt-6"))
        assertTrue("reasoning" in ProviderStore.modelCapabilities("gemini-3-pro"))
        assertTrue("reasoning" in ProviderStore.modelCapabilities("o3"))
        assertFalse("reasoning" in ProviderStore.modelCapabilities("qwen-plus"))
        assertFalse("tools" in ProviderStore.modelCapabilities("o1-mini"))
        assertTrue("tools" in ProviderStore.modelCapabilities("deepseek-chat"))
    }

    @Test fun modelsCapabilities_union() {
        val caps = ProviderStore.modelsCapabilities(listOf("deepseek-chat", "qwen-vl-max"))
        assertTrue("vision" in caps)
        assertTrue("tools" in caps)
        assertFalse("reasoning" in caps)
    }

    // ---- 20 协议探测 ----
    @Test fun probeProtocolOrder_isFixedFour() {
        assertEquals(
            listOf(
                ProviderProtocol.OpenAiChat,
                ProviderProtocol.OpenAiResponses,
                ProviderProtocol.AnthropicMessages,
                ProviderProtocol.Gemini,
            ),
            probeProtocolOrder(),
        )
    }

    @Test fun probeBodyFor_eachProtocolHasExpectedFields() {
        val chat = JSONObject(probeBodyFor(ProviderProtocol.OpenAiChat, "m1"))
        assertEquals("m1", chat.getString("model"))
        assertEquals(1, chat.getJSONArray("messages").length())
        assertEquals("user", chat.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertFalse(chat.getBoolean("stream"))

        val resp = JSONObject(probeBodyFor(ProviderProtocol.OpenAiResponses, "m2"))
        assertEquals("hi", resp.getString("input"))
        assertEquals(16, resp.getInt("max_output_tokens"))

        val anth = JSONObject(probeBodyFor(ProviderProtocol.AnthropicMessages, "m3"))
        assertEquals(1, anth.getInt("max_tokens"))
        assertEquals("user", anth.getJSONArray("messages").getJSONObject(0).getString("role"))

        val gem = JSONObject(probeBodyFor(ProviderProtocol.Gemini, "m4"))
        val parts = gem.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals("hi", parts.getJSONObject(0).getString("text"))
    }

    @Test fun probeUrlFor_geminiUsesNonStreamEndpoint() {
        assertEquals(
            "https://g.example.com/v1beta/models/gemini-2.5-pro:generateContent",
            probeUrlFor("https://g.example.com/v1beta/", ProviderProtocol.Gemini, "gemini-2.5-pro"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            probeUrlFor("https://api.example.com/v1", ProviderProtocol.OpenAiChat, "m"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            probeUrlFor("https://api.anthropic.com", ProviderProtocol.AnthropicMessages, "m"),
        )
    }

    @Test fun probeStatusSupported_statusRules() {
        assertTrue(probeStatusSupported(ProbeStatus(200, "ok")))
        assertTrue(probeStatusSupported(ProbeStatus(400, "bad request")))
        assertTrue(probeStatusSupported(ProbeStatus(422, "unprocessable")))
        assertFalse(probeStatusSupported(ProbeStatus(401, "auth")))
        assertFalse(probeStatusSupported(ProbeStatus(403, "forbidden")))
        assertFalse(probeStatusSupported(ProbeStatus(404, "missing")))
        assertFalse(probeStatusSupported(ProbeStatus(500, "server")))
        assertFalse(probeStatusSupported(ProbeStatus(-1, "network")))
    }

    // ---- 22 每后端独立参数 ----
    private fun baseCfg(sys: String = "你是助手", temp: Double = 0.7, maxTokens: Int = 512) =
        OpenAiConfig(
            baseUrl = "https://api.example.com/v1",
            apiKey = "k",
            model = "m",
            protocol = ProviderProtocol.OpenAiChat,
            systemPrompt = sys,
            temperature = temp,
            maxTokens = maxTokens,
        )

    @Test fun applyBackendParams_openAiChat() {
        val body = JSONObject()
            .put("model", "m")
            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
        applyBackendParams(body, ProviderProtocol.OpenAiChat, baseCfg())
        val msgs = body.getJSONArray("messages")
        assertEquals(2, msgs.length())
        assertEquals("system", msgs.getJSONObject(0).getString("role"))
        assertEquals("你是助手", msgs.getJSONObject(0).getString("content"))
        assertEquals("user", msgs.getJSONObject(1).getString("role"))
        assertEquals(0.7, body.getDouble("temperature"), 1e-6)
        assertEquals(512, body.getInt("max_tokens"))
    }

    @Test fun applyBackendParams_defaultsAreNoOp() {
        val body = JSONObject()
            .put("model", "m")
            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
        applyBackendParams(body, ProviderProtocol.OpenAiChat, baseCfg(sys = "", temp = -1.0, maxTokens = 0))
        assertEquals(1, body.getJSONArray("messages").length())
        assertFalse(body.has("temperature"))
        assertFalse(body.has("max_tokens"))
    }

    @Test fun applyBackendParams_responses() {
        val body = JSONObject().put("model", "m")
        applyBackendParams(body, ProviderProtocol.OpenAiResponses, baseCfg())
        assertEquals("你是助手", body.getString("instructions"))
        assertEquals(0.7, body.getDouble("temperature"), 1e-6)
        assertEquals(512, body.getInt("max_output_tokens"))
    }

    @Test fun applyBackendParams_anthropic() {
        val body = JSONObject().put("model", "m").put("max_tokens", 8192)
        applyBackendParams(body, ProviderProtocol.AnthropicMessages, baseCfg())
        assertEquals("你是助手", body.getString("system"))
        assertEquals(0.7, body.getDouble("temperature"), 1e-6)
        assertEquals(512, body.getInt("max_tokens"))
    }

    @Test fun applyBackendParams_gemini() {
        val body = JSONObject().put("generationConfig", JSONObject().put("maxOutputTokens", 8192))
        applyBackendParams(body, ProviderProtocol.Gemini, baseCfg())
        val parts = body.getJSONObject("systemInstruction").getJSONArray("parts")
        assertEquals("你是助手", parts.getJSONObject(0).getString("text"))
        val g = body.getJSONObject("generationConfig")
        assertEquals(0.7, g.getDouble("temperature"), 1e-6)
        assertEquals(512, g.getInt("maxOutputTokens"))
    }

    // ---- 23 用量按天聚合与预算 ----
    private fun rec(ts: Long) = UsageRecord(ts, "openai-compat", "OpenAI", "gpt-5", 100L, 1, 1)

    @Test fun groupByDay_bucketsAndFillsZeroDays() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 24, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val yesterday = now - 86_400_000L
        val twoDaysAgo = now - 2 * 86_400_000L
        val out = UsageStats.groupByDay(
            listOf(rec(now), rec(now - 3_600_000L), rec(yesterday), rec(twoDaysAgo), rec(twoDaysAgo)),
            7, now, tz,
        )
        assertEquals(7, out.size)
        assertEquals("2026-12-18", out.first().first)
        assertEquals("2026-12-24", out.last().first)
        assertEquals(2, out.last().second)
        assertEquals(1, out[5].second)
        assertEquals(2, out[4].second)
        assertEquals(0, out[0].second)
    }

    @Test fun todayCount_countsOnlyToday() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 24, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val records = listOf(
            rec(now),
            rec(now - 3_600_000L), // 今天 11:00
            rec(now - 13 * 3_600_000L), // 昨天 23:00
        )
        assertEquals(2, UsageStats.todayCount(records, now, tz))
    }

    // ---- 24 手机能力 MCP ----
    @Test fun summarizeUiXml_extractsTextDescBounds() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            |<hierarchy rotation="0">
            |<node index="0" text="" resource-id="" class="android.widget.FrameLayout" content-desc="" bounds="[0,0][1080,2400]">
            |<node index="1" text="设置" resource-id="com.x:id/title" class="android.widget.TextView" content-desc="设置描述" bounds="[10,20][200,80]">
            |<node index="2" text="" resource-id="" class="android.widget.ImageView" content-desc="" bounds="[0,0][10,10]">
            |</node></node></hierarchy>""".trimMargin()
        val out = LocalMcpServer.summarizeUiXml(xml)
        assertTrue(out.contains("TextView"))
        assertTrue(out.contains("text=\"设置\""))
        assertTrue(out.contains("desc=\"设置描述\""))
        assertTrue(out.contains("[10,20][200,80]"))
        assertFalse(out.contains("ImageView"))
    }

    @Test fun summarizeUiXml_emptyWhenNoTextNodes() {
        val xml = """<hierarchy><node text="" content-desc="" class="android.widget.FrameLayout" bounds="[0,0][10,10]"/></hierarchy>"""
        assertEquals("(UI 树中没有带文本的节点)", LocalMcpServer.summarizeUiXml(xml))
    }
}
