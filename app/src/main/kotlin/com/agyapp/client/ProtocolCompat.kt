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
    /** Gemini functionCall 对应的 thoughtSignature（工具回合要原样回传）。 */
    val thoughtSignature: String = "",
)

internal data class ProtoDelta(
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<ProtoToolCall> = emptyList(),
    val finishReason: String = "",
    val done: Boolean = false,
    /** Anthropic thinking 块签名（signature_delta）。 */
    val thinkingSignature: String = "",
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    /** 流内错误消息（Responses failed / Gemini promptFeedback 拦截等）。 */
    val errorMessage: String = "",
)

internal fun protoEndpoint(baseUrl: String, protocol: ProviderProtocol, model: String = ""): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return when (protocol) {
        ProviderProtocol.OpenAiChat -> openAiEndpoint(trimmed)
        ProviderProtocol.OpenAiResponses ->
            if (trimmed.endsWith("/responses")) trimmed else "$trimmed/responses"
        ProviderProtocol.AnthropicMessages -> {
            val base = if (trimmed.endsWith("/v1/")) trimmed.trimEnd('/') else trimmed
            when {
                base.endsWith("/messages") -> base
                base.endsWith("/v1") -> "$base/messages"
                else -> "$base/v1/messages"
            }
        }
        ProviderProtocol.Gemini -> {
            if (trimmed.contains(":streamGenerateContent")) {
                when {
                    trimmed.contains("alt=sse") -> trimmed
                    trimmed.contains("?") -> "$trimmed&alt=sse"
                    else -> "$trimmed?alt=sse"
                }
            } else {
                val path = if (model.startsWith("models/")) model else "models/$model"
                "$trimmed/$path:streamGenerateContent?alt=sse"
            }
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
            val resp = obj.optJSONObject("response")
            val status = resp?.optStringOrEmpty("status").orEmpty()
            val u = resp?.optJSONObject("usage")
            val err = resp?.optJSONObject("error")
            val errMsg = if (err != null) {
                val code = err.optStringOrEmpty("code")
                val message = err.optStringOrEmpty("message")
                when {
                    message.isNotEmpty() && code.isNotEmpty() -> "[$code] $message"
                    message.isNotEmpty() -> message
                    else -> err.toString().take(200)
                }
            } else if (type == "response.failed") {
                "response.failed"
            } else {
                ""
            }
            ProtoDelta(
                finishReason = status.ifEmpty { "stop" },
                done = true,
                promptTokens = u?.optInt("input_tokens", 0) ?: 0,
                completionTokens = u?.optInt("output_tokens", 0) ?: 0,
                totalTokens = u?.optInt("total_tokens", 0) ?: 0,
                errorMessage = errMsg,
            )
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
                "signature_delta" -> ProtoDelta(thinkingSignature = delta.optStringOrEmpty("signature"))
                "input_json_delta" -> ProtoDelta(
                    toolCalls = listOf(
                        ProtoToolCall(index = idx, argsChunk = delta.optStringOrEmpty("partial_json")),
                    ),
                )
                else -> null
            }
        }
        "message_start" -> {
            val u = obj.optJSONObject("message")?.optJSONObject("usage") ?: return null
            ProtoDelta(
                promptTokens = u.optInt("input_tokens", 0),
                completionTokens = u.optInt("output_tokens", 0),
            )
        }
        "message_delta" -> {
            val delta = obj.optJSONObject("delta")
            val u = obj.optJSONObject("usage")
            if (delta == null && u == null) return null
            ProtoDelta(
                finishReason = delta?.optStringOrEmpty("stop_reason").orEmpty(),
                promptTokens = u?.optInt("input_tokens", 0) ?: 0,
                completionTokens = u?.optInt("output_tokens", 0) ?: 0,
                totalTokens = u?.optInt("total_tokens", 0) ?: 0,
            )
        }
        "message_stop" -> ProtoDelta(done = true)
        else -> null
    }
}

internal fun parseGeminiSseLine(raw: String, startIndex: Int = 0): ProtoDelta? {
    val payload = ssePayload(raw) ?: return null
    if (payload == "[DONE]") return ProtoDelta(done = true)
    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    val um = obj.optJSONObject("usageMetadata")
    val promptTok = um?.optInt("promptTokenCount", 0) ?: 0
    val compTok = um?.optInt("candidatesTokenCount", 0) ?: 0
    val totalTok = um?.optInt("totalTokenCount", 0) ?: 0
    val cand = obj.optJSONArray("candidates")?.optJSONObject(0)
    val parts = cand?.optJSONObject("content")?.optJSONArray("parts")
    if (cand == null || parts == null) {
        val block = obj.optJSONObject("promptFeedback")?.optStringOrEmpty("blockReason").orEmpty()
        if (block.isNotEmpty()) return ProtoDelta(errorMessage = "Gemini 拦截：$block")
        return if (promptTok > 0 || compTok > 0 || totalTok > 0) {
            ProtoDelta(
                promptTokens = promptTok,
                completionTokens = compTok,
                totalTokens = totalTok,
            )
        } else {
            null
        }
    }
    val content = StringBuilder()
    val reasoning = StringBuilder()
    val calls = ArrayList<ProtoToolCall>()
    var callIndex = startIndex
    var pendingSig = ""
    val standaloneSig = StringBuilder()
    for (i in 0 until parts.length()) {
        val part = parts.optJSONObject(i) ?: continue
        val text = part.optStringOrEmpty("text")
        val sig = part.optStringOrEmpty("thoughtSignature")
            .ifEmpty { part.optStringOrEmpty("thought_signature") }
        if (text.isNotEmpty()) {
            if (part.optBoolean("thought", false)) reasoning.append(text) else content.append(text)
        }
        val fc = part.optJSONObject("functionCall")
        if (fc != null) {
            val args = fc.optJSONObject("args")?.toString() ?: "{}"
            val useSig = sig.ifEmpty { pendingSig }
            if (sig.isNotEmpty()) pendingSig = ""
            calls.add(
                ProtoToolCall(
                    index = callIndex++,
                    name = fc.optStringOrEmpty("name"),
                    argsChunk = args,
                    thoughtSignature = useSig,
                ),
            )
        } else if (sig.isNotEmpty()) {
            if (calls.isNotEmpty()) {
                val last = calls.removeAt(calls.size - 1)
                calls.add(last.copy(thoughtSignature = last.thoughtSignature.ifEmpty { sig }))
            } else {
                pendingSig = sig
                standaloneSig.append(sig)
            }
        }
    }
    val finish = cand.optStringOrEmpty("finishReason")
    val delta = ProtoDelta(
        content = content.toString(),
        reasoning = reasoning.toString(),
        toolCalls = calls,
        finishReason = finish,
        thinkingSignature = standaloneSig.toString(),
        promptTokens = promptTok,
        completionTokens = compTok,
        totalTokens = totalTok,
    )
    val empty = delta.content.isEmpty() && delta.reasoning.isEmpty() && delta.toolCalls.isEmpty() &&
        finish.isEmpty() && promptTok == 0 && compTok == 0 && totalTok == 0
    return if (empty) null else delta
}

/** 把 Chat 格式（OpenAI function 数组）工具表按协议转换成 Responses / Anthropic / Gemini 格式（主循环与子代理共用）。 */
internal fun convertChatTools(tools: JSONArray, protocol: ProviderProtocol): JSONArray {
    if (protocol == ProviderProtocol.OpenAiChat) return JSONArray(tools.toString())
    val out = JSONArray()
    if (protocol == ProviderProtocol.Gemini) {
        val decls = JSONArray()
        for (i in 0 until tools.length()) {
            val fn = tools.optJSONObject(i)?.optJSONObject("function") ?: continue
            val d = JSONObject()
                .put("name", fn.optStringOrEmpty("name"))
                .put("description", fn.optStringOrEmpty("description"))
            fn.optJSONObject("parameters")?.let { d.put("parameters", it) }
            decls.put(d)
        }
        out.put(JSONObject().put("functionDeclarations", decls))
        return out
    }
    for (i in 0 until tools.length()) {
        val fn = tools.optJSONObject(i)?.optJSONObject("function") ?: continue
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
            o.put("input_schema", params ?: JSONObject().put("type", "object").put("properties", JSONObject()))
        } else {
            if (params != null) o.put("parameters", params)
        }
        out.put(o)
    }
    return out
}

internal fun protoToolsJson(
    protocol: ProviderProtocol,
    includeSubagent: Boolean = true,
    sourceTools: JSONArray? = null,
): JSONArray {
    // sourceTools 不为 null 时直接用调用方已过滤好的 Chat 格式工具表（工作模式 / 规划阶段工具集）
    val baseTools = sourceTools
        ?: if (includeSubagent) OPENAI_TOOLS_JSON else filterSubagentTool(OPENAI_TOOLS_JSON, false)
    return convertChatTools(baseTools, protocol)
}

/** 把每个后端独立参数（系统提示词 / 温度 / 最大输出 token）注入请求体（纯函数，可单测）。 */
internal fun applyBackendParams(
    body: JSONObject,
    protocol: ProviderProtocol,
    cfg: OpenAiConfig,
    thinkingEnabled: Boolean = false,
) {
    val sys = cfg.systemPrompt.trim()
    if (sys.isNotEmpty()) {
        when (protocol) {
            ProviderProtocol.OpenAiChat -> {
                val msgs = body.optJSONArray("messages")
                if (msgs == null) {
                    body.put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", sys)))
                } else {
                    var lastSys: JSONObject? = null
                    for (i in 0 until msgs.length()) {
                        val m = msgs.optJSONObject(i) ?: continue
                        if (m.optStringOrEmpty("role") == "system") lastSys = m
                    }
                    if (lastSys != null) {
                        val cur = lastSys.optStringOrEmpty("content")
                        if (cur != sys) lastSys.put("content", if (cur.isBlank()) sys else cur + "\n\n" + sys)
                    } else {
                        val next = JSONArray().put(JSONObject().put("role", "system").put("content", sys))
                        for (i in 0 until msgs.length()) next.put(msgs.opt(i))
                        body.put("messages", next)
                    }
                }
            }
            ProviderProtocol.OpenAiResponses -> {
                val cur = body.optStringOrEmpty("instructions")
                if (cur != sys) body.put("instructions", if (cur.isBlank()) sys else cur + "\n\n" + sys)
            }
            ProviderProtocol.AnthropicMessages -> {
                val cur = body.optStringOrEmpty("system")
                if (cur != sys) body.put("system", if (cur.isBlank()) sys else cur + "\n\n" + sys)
            }
            ProviderProtocol.Gemini -> {
                val inst = body.optJSONObject("systemInstruction")
                    ?: JSONObject().also { body.put("systemInstruction", it) }
                val parts = JSONArray()
                parts.put(JSONObject().put("text", sys))
                inst.put("parts", parts)
            }
        }
    }
    val isOSeries = Regex("(^|[^a-z0-9])o[134]([^a-z0-9]|$)").containsMatchIn(cfg.model.lowercase())
    if (cfg.temperature >= 0 && !thinkingEnabled && !isOSeries) {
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

// ---- 请求重试 / 取消 / 协议回放纯函数 ----

internal const val PROTO_MAX_RETRIES = 3

/** 可重试的传输层异常（IOException；URL 格式错误、DNS 解析失败、SSL 证书错误不重试）。 */
internal fun protoRetryableError(t: Throwable): Boolean =
    t is java.io.IOException &&
        t !is java.net.MalformedURLException &&
        t !is java.net.UnknownHostException &&
        t !is javax.net.ssl.SSLException

/** 可重试的 HTTP 状态码：408 / 425 / 429 与 5xx 网关/服务端错误（与 fetchUrlText 一致）。 */
internal fun protoRetryableHttp(code: Int): Boolean =
    code == 408 || code == 425 || code == 429 || code == 500 || code == 502 || code == 503 || code == 504

/** 重试退避（第 1 次 1s，之后 2s）。 */
internal fun protoBackoffMs(attempt: Int): Long = if (attempt <= 1) 1000L else 2000L

/** 可取消的等待：sleep 期间检查 cancelRequested；返回 true 表示被取消。 */
internal fun sleepCancelable(ctx: RunCtx, ms: Long): Boolean {
    var left = ms
    while (left > 0) {
        if (ctx.cancelRequested) return true
        val step = minOf(left, 100L)
        try {
            Thread.sleep(step)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return true
        }
        left -= step
    }
    return ctx.cancelRequested
}

/** 是否需要回放 reasoning_content（DeepSeek reasoner / deepseek 模型有思考内容时）。 */
internal fun shouldReplayReasoning(model: String, reasoning: String): Boolean =
    model.contains("reasoner", ignoreCase = true) ||
        (model.startsWith("deepseek", ignoreCase = true) && reasoning.isNotEmpty())

/** Responses 请求是否加 include: reasoning.encrypted_content（推理模型）。 */
internal fun responsesIncludeReasoning(model: String): Boolean {
    val m = model.lowercase()
    if (m.contains("gpt-5") || m.contains("gpt-6")) return true
    return Regex("(^|[^a-z0-9])o[134]([^a-z0-9]|$)").containsMatchIn(m)
}

/** 本地估算 token 数：按 Unicode 码点遍历，CJK 1 码点≈1 token，其余非空白码点按 4 个≈1 token（向上取整）。 */
internal fun estimateTokens(text: String): Int {
    if (text.isEmpty()) return 0
    var cjk = 0
    var other = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        if (Character.isWhitespace(cp)) continue
        if (isCjkCodePoint(cp)) cjk++ else other++
    }
    return cjk + (other + 3) / 4
}

private fun isCjkCodePoint(cp: Int): Boolean =
    cp in 0x4E00..0x9FFF ||
        cp in 0x3400..0x4DBF ||
        cp in 0xF900..0xFAFF ||
        cp in 0x3000..0x303F ||
        cp in 0xFF00..0xFFEF ||
        cp in 0x3040..0x30FF ||
        cp in 0xAC00..0xD7AF ||
        cp in 0x20000..0x2EBEF
