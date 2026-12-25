package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/** 统一协议层：OpenAI Chat / Responses / Anthropic Messages / Gemini 的 URL、请求头、工具声明与 SSE 解析。 */

internal data class ProtoToolCall(
    val index: Int,
    val id: String = "",
    val name: String = "",
    val argsChunk: String = "",
)

internal data class ProtoDelta(
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<ProtoToolCall> = emptyList(),
    val finishReason: String = "",
    val done: Boolean = false,
)

internal fun protoEndpoint(baseUrl: String, protocol: ProviderProtocol, model: String = ""): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return when (protocol) {
        ProviderProtocol.OpenAiChat -> openAiEndpoint(trimmed)
        ProviderProtocol.OpenAiResponses ->
            if (trimmed.endsWith("/responses")) trimmed else "$trimmed/responses"
        ProviderProtocol.AnthropicMessages -> when {
            trimmed.endsWith("/messages") -> trimmed
            trimmed.endsWith("/v1") -> "$trimmed/messages"
            else -> "$trimmed/v1/messages"
        }
        ProviderProtocol.Gemini -> {
            val path = if (model.startsWith("models/")) model else "models/$model"
            "$trimmed/$path:streamGenerateContent?alt=sse"
        }
    }
}

internal fun protoModelsEndpoint(baseUrl: String, protocol: ProviderProtocol): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return when (protocol) {
        ProviderProtocol.OpenAiChat, ProviderProtocol.OpenAiResponses -> {
            var b = trimmed
            if (b.endsWith("/chat/completions")) b = b.removeSuffix("/chat/completions")
            else if (b.endsWith("/responses")) b = b.removeSuffix("/responses")
            "$b/models"
        }
        ProviderProtocol.AnthropicMessages -> {
            var b = trimmed
            if (b.endsWith("/messages")) b = b.removeSuffix("/messages")
            if (b.endsWith("/v1")) "$b/models?limit=100" else "$b/v1/models?limit=100"
        }
        ProviderProtocol.Gemini -> "$trimmed/models"
    }
}

internal fun applyProtoHeaders(c: HttpURLConnection, key: String, protocol: ProviderProtocol) {
    c.setRequestProperty("Content-Type", "application/json")
    c.setRequestProperty("Accept-Encoding", "identity")
    c.setRequestProperty("Cache-Control", "no-cache")
    c.setRequestProperty("User-Agent", "agyapp")
    when (protocol) {
        ProviderProtocol.OpenAiChat, ProviderProtocol.OpenAiResponses -> {
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Accept", "text/event-stream")
        }
        ProviderProtocol.AnthropicMessages -> {
            c.setRequestProperty("x-api-key", key)
            c.setRequestProperty("anthropic-version", "2023-06-01")
        }
        ProviderProtocol.Gemini -> {
            c.setRequestProperty("x-goog-api-key", key)
            c.setRequestProperty("Accept", "text/event-stream")
        }
    }
}

private fun ssePayload(raw: String): String? {
    val line = raw.trim()
    if (!line.startsWith("data:")) return null
    val payload = line.substring(5).trim()
    return payload.ifEmpty { null }
}

internal fun parseResponsesSseLine(raw: String): ProtoDelta? {
    val payload = ssePayload(raw) ?: return null
    if (payload == "[DONE]") return ProtoDelta(done = true)
    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    val type = obj.optStringOrEmpty("type")
    return when (type) {
        "response.output_text.delta" -> ProtoDelta(content = obj.optStringOrEmpty("delta"))
        "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
            ProtoDelta(reasoning = obj.optStringOrEmpty("delta"))
        "response.output_item.added" -> {
            val item = obj.optJSONObject("item") ?: return null
            if (item.optStringOrEmpty("type") != "function_call") return null
            val id = item.optStringOrEmpty("call_id").ifEmpty { item.optStringOrEmpty("id") }
            ProtoDelta(
                toolCalls = listOf(
                    ProtoToolCall(
                        index = obj.optInt("output_index", 0),
                        id = id,
                        name = item.optStringOrEmpty("name"),
                    ),
                ),
            )
        }
        "response.function_call_arguments.delta" ->
            ProtoDelta(
                toolCalls = listOf(
                    ProtoToolCall(
                        index = obj.optInt("output_index", 0),
                        argsChunk = obj.optStringOrEmpty("delta"),
                    ),
                ),
            )
        "response.completed", "response.incomplete", "response.failed" -> {
            val status = obj.optJSONObject("response")?.optStringOrEmpty("status").orEmpty()
            ProtoDelta(finishReason = status.ifEmpty { "stop" }, done = true)
        }
        else -> null
    }
}

internal fun parseAnthropicSseLine(raw: String): ProtoDelta? {
    val payload = ssePayload(raw) ?: return null
    if (payload == "[DONE]") return ProtoDelta(done = true)
    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    return when (obj.optStringOrEmpty("type")) {
        "content_block_start" -> {
            val cb = obj.optJSONObject("content_block") ?: return null
            val idx = obj.optInt("index", 0)
            when (cb.optStringOrEmpty("type")) {
                "tool_use" -> ProtoDelta(
                    toolCalls = listOf(
                        ProtoToolCall(
                            index = idx,
                            id = cb.optStringOrEmpty("id"),
                            name = cb.optStringOrEmpty("name"),
                        ),
                    ),
                )
                "thinking" -> ProtoDelta(reasoning = cb.optStringOrEmpty("thinking"))
                else -> null
            }
        }
        "content_block_delta" -> {
            val delta = obj.optJSONObject("delta") ?: return null
            val idx = obj.optInt("index", 0)
            when (delta.optStringOrEmpty("type")) {
                "text_delta" -> ProtoDelta(content = delta.optStringOrEmpty("text"))
                "thinking_delta" -> ProtoDelta(reasoning = delta.optStringOrEmpty("thinking"))
                "input_json_delta" -> ProtoDelta(
                    toolCalls = listOf(
                        ProtoToolCall(index = idx, argsChunk = delta.optStringOrEmpty("partial_json")),
                    ),
                )
                else -> null
            }
        }
        "message_delta" -> {
            val delta = obj.optJSONObject("delta") ?: return null
            ProtoDelta(finishReason = delta.optStringOrEmpty("stop_reason"))
        }
        "message_stop" -> ProtoDelta(done = true)
        else -> null
    }
}

internal fun parseGeminiSseLine(raw: String): ProtoDelta? {
    val payload = ssePayload(raw) ?: return null
    if (payload == "[DONE]") return ProtoDelta(done = true)
    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    val cand = obj.optJSONArray("candidates")?.optJSONObject(0) ?: return null
    val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: return null
    val content = StringBuilder()
    val calls = ArrayList<ProtoToolCall>()
    for (i in 0 until parts.length()) {
        val part = parts.optJSONObject(i) ?: continue
        val text = part.optStringOrEmpty("text")
        if (text.isNotEmpty()) content.append(text)
        val fc = part.optJSONObject("functionCall")
        if (fc != null) {
            val args = fc.optJSONObject("args")?.toString() ?: "{}"
            calls.add(ProtoToolCall(index = i, name = fc.optStringOrEmpty("name"), argsChunk = args))
        }
    }
    val finish = cand.optStringOrEmpty("finishReason")
    val delta = ProtoDelta(content = content.toString(), toolCalls = calls, finishReason = finish)
    return if (delta.content.isEmpty() && delta.toolCalls.isEmpty() && finish.isEmpty()) null else delta
}

internal fun protoToolsJson(
    protocol: ProviderProtocol,
    includeSubagent: Boolean = true,
    sourceTools: JSONArray? = null,
): JSONArray {
    // sourceTools 不为 null 时直接用调用方已过滤好的 Chat 格式工具表（工作模式 / 规划阶段工具集）
    val baseTools = sourceTools
        ?: if (includeSubagent) OPENAI_TOOLS_JSON else filterSubagentTool(OPENAI_TOOLS_JSON, false)
    if (protocol == ProviderProtocol.OpenAiChat) return baseTools
    val out = JSONArray()
    if (protocol == ProviderProtocol.Gemini) {
        val decls = JSONArray()
        for (i in 0 until baseTools.length()) {
            val fn = baseTools.optJSONObject(i)?.optJSONObject("function") ?: continue
            val d = JSONObject()
                .put("name", fn.optStringOrEmpty("name"))
                .put("description", fn.optStringOrEmpty("description"))
            fn.optJSONObject("parameters")?.let { d.put("parameters", it) }
            decls.put(d)
        }
        out.put(JSONObject().put("functionDeclarations", decls))
        return out
    }
    for (i in 0 until baseTools.length()) {
        val fn = baseTools.optJSONObject(i)?.optJSONObject("function") ?: continue
        val o = when (protocol) {
            ProviderProtocol.OpenAiResponses -> JSONObject()
                .put("type", "function")
                .put("name", fn.optStringOrEmpty("name"))
                .put("description", fn.optStringOrEmpty("description"))
            ProviderProtocol.AnthropicMessages -> JSONObject()
                .put("name", fn.optStringOrEmpty("name"))
                .put("description", fn.optStringOrEmpty("description"))
            else -> JSONObject()
        }
        val params = fn.optJSONObject("parameters")
        if (protocol == ProviderProtocol.AnthropicMessages) {
            if (params != null) o.put("input_schema", params)
        } else {
            if (params != null) o.put("parameters", params)
        }
        out.put(o)
    }
    return out
}

/** 把每个后端独立参数（系统提示词 / 温度 / 最大输出 token）注入请求体（纯函数，可单测）。 */
internal fun applyBackendParams(body: JSONObject, protocol: ProviderProtocol, cfg: OpenAiConfig) {
    val sys = cfg.systemPrompt.trim()
    if (sys.isNotEmpty()) {
        when (protocol) {
            ProviderProtocol.OpenAiChat -> {
                val msgs = body.optJSONArray("messages")
                if (msgs == null) {
                    body.put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", sys)))
                } else if (msgs.length() > 0 && msgs.optJSONObject(0)?.optStringOrEmpty("role") == "system") {
                    val first = msgs.optJSONObject(0)!!
                    val cur = first.optStringOrEmpty("content")
                    if (!cur.contains(sys)) first.put("content", if (cur.isBlank()) sys else cur + "\n\n" + sys)
                } else {
                    val next = JSONArray().put(JSONObject().put("role", "system").put("content", sys))
                    for (i in 0 until msgs.length()) next.put(msgs.opt(i))
                    body.put("messages", next)
                }
            }
            ProviderProtocol.OpenAiResponses -> {
                val cur = body.optStringOrEmpty("instructions")
                body.put("instructions", if (cur.isBlank()) sys else if (cur.contains(sys)) cur else cur + "\n\n" + sys)
            }
            ProviderProtocol.AnthropicMessages -> {
                val cur = body.optStringOrEmpty("system")
                body.put("system", if (cur.isBlank()) sys else if (cur.contains(sys)) cur else cur + "\n\n" + sys)
            }
            ProviderProtocol.Gemini -> {
                val inst = body.optJSONObject("systemInstruction")
                    ?: JSONObject().also { body.put("systemInstruction", it) }
                val parts = inst.optJSONArray("parts") ?: JSONArray().also { inst.put("parts", it) }
                parts.put(JSONObject().put("text", sys))
            }
        }
    }
    if (cfg.temperature >= 0) {
        when (protocol) {
            ProviderProtocol.OpenAiChat, ProviderProtocol.OpenAiResponses, ProviderProtocol.AnthropicMessages ->
                body.put("temperature", cfg.temperature)
            ProviderProtocol.Gemini -> {
                val g = body.optJSONObject("generationConfig")
                    ?: JSONObject().also { body.put("generationConfig", it) }
                g.put("temperature", cfg.temperature)
            }
        }
    }
    if (cfg.maxTokens > 0) {
        when (protocol) {
            ProviderProtocol.OpenAiChat -> body.put("max_tokens", cfg.maxTokens)
            ProviderProtocol.OpenAiResponses -> body.put("max_output_tokens", cfg.maxTokens)
            ProviderProtocol.AnthropicMessages -> body.put("max_tokens", cfg.maxTokens)
            ProviderProtocol.Gemini -> {
                val g = body.optJSONObject("generationConfig")
                    ?: JSONObject().also { body.put("generationConfig", it) }
                g.put("maxOutputTokens", cfg.maxTokens)
            }
        }
    }
}
