package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 协议自动探测与后端连通性测试。
 * 对四种协议各发一个极小的非流式真实请求，按 HTTP 状态码判断该协议是否可用。
 */
internal data class ProtoProbeResult(val protocol: ProviderProtocol?, val detail: String)

/** 协议探测缓存条目（prefs "agy" 中存 "ProtocolName|timestamp"）。 */
internal data class ProbeCacheEntry(val protocol: ProviderProtocol, val savedAtMs: Long)

internal const val PROBE_CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000

internal fun protoProbeCacheKey(baseUrl: String, model: String): String {
    val input = "${baseUrl.trim().trimEnd('/')}|${model.trim()}"
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    val hex = digest.take(8).joinToString("") { "%02x".format(it) }
    return "proto_probe_$hex"
}

internal fun formatProbeCache(protocol: ProviderProtocol, savedAtMs: Long): String =
    "${protocol.name}|$savedAtMs"

internal fun parseProbeCache(raw: String?): ProbeCacheEntry? {
    if (raw.isNullOrBlank()) return null
    val parts = raw.split('|')
    if (parts.size != 2) return null
    val proto = ProviderProtocol.values().firstOrNull { it.name == parts[0] } ?: return null
    val ts = parts[1].toLongOrNull() ?: return null
    return ProbeCacheEntry(proto, ts)
}

internal fun isProbeCacheFresh(
    savedAtMs: Long,
    nowMs: Long,
    ttlMs: Long = PROBE_CACHE_TTL_MS,
): Boolean = savedAtMs > 0 && nowMs >= savedAtMs && nowMs - savedAtMs <= ttlMs

internal fun probeProtocolOrder(): List<ProviderProtocol> = listOf(
    ProviderProtocol.OpenAiChat,
    ProviderProtocol.OpenAiResponses,
    ProviderProtocol.AnthropicMessages,
    ProviderProtocol.Gemini,
)

/** 探测用 URL（Gemini 用非流式 generateContent）。 */
internal fun probeUrlFor(baseUrl: String, protocol: ProviderProtocol, model: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return if (protocol == ProviderProtocol.Gemini) {
        val path = if (model.startsWith("models/")) model else "models/$model"
        "$trimmed/$path:generateContent"
    } else {
        protoEndpoint(trimmed, protocol, model)
    }
}

/** 探测用最小请求体（纯函数，可单测）。 */
internal fun probeBodyFor(protocol: ProviderProtocol, model: String, includeMaxTokens: Boolean = true): String = when (protocol) {
    ProviderProtocol.OpenAiChat -> JSONObject()
        .put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
        .apply { if (includeMaxTokens) put("max_tokens", 1) }
        .put("stream", false)
        .toString()
    ProviderProtocol.OpenAiResponses -> JSONObject()
        .put("model", model)
        .put("input", "hi")
        .apply { if (includeMaxTokens) put("max_output_tokens", 16) }
        .put("stream", false)
        .toString()
    ProviderProtocol.AnthropicMessages -> JSONObject()
        .put("model", model)
        .apply { if (includeMaxTokens) put("max_tokens", 1) }
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
        .toString()
    ProviderProtocol.Gemini -> JSONObject()
        .put(
            "contents",
            JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "hi"))),
            ),
        )
        .toString()
}

private const val PROBE_MAX_BODY_CHARS = 65_536

/** 读取响应体时最多读取 64KB，避免探测拉到大响应把内存撑爆。 */
private fun readLimited(reader: java.io.Reader): String {
    val sb = StringBuilder()
    val buf = CharArray(4096)
    while (sb.length < PROBE_MAX_BODY_CHARS) {
        val r = reader.read(buf, 0, minOf(buf.size, PROBE_MAX_BODY_CHARS - sb.length))
        if (r < 0) break
        sb.append(buf, 0, r)
    }
    return sb.toString()
}

internal data class ProbeStatus(val code: Int, val detail: String)

private fun probeErrorMsg(raw: String): String = runCatching {
    val o = JSONObject(raw)
    val e = o.optJSONObject("error")
    e?.optStringOrEmpty("message").orEmpty().ifEmpty { o.optStringOrEmpty("message") }
}.getOrNull().orEmpty().ifEmpty { raw.trim().take(120) }

/** 发一个极小的非流式探测请求，返回 HTTP 状态码与说明（-1 表示网络层异常）。 */
internal fun probeHttp(
    baseUrl: String,
    apiKey: String,
    model: String,
    protocol: ProviderProtocol,
    timeoutMs: Int = 8_000,
    openConn: ((String) -> HttpURLConnection)? = null,
): ProbeStatus {
    if (baseUrl.isBlank() || model.isBlank()) return ProbeStatus(-1, "缺少 Base URL 或模型名")
    val url = probeUrlFor(baseUrl, protocol, model)
    fun send(includeMaxTokens: Boolean): Pair<ProbeStatus, String> {
        val c = runCatching {
            openConn?.invoke(url) ?: (URL(url).openConnection() as HttpURLConnection)
        }.getOrNull() ?: return ProbeStatus(-1, "无法创建连接") to ""
        return try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.requestMethod = "POST"
            c.doOutput = true
            c.useCaches = false
            applyProtoHeaders(c, apiKey, protocol)
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(probeBodyFor(protocol, model, includeMaxTokens).toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = runCatching {
                (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.bufferedReader()?.use { readLimited(it) }.orEmpty()
            }.getOrDefault("")
            val msg = probeErrorMsg(text)
            val detail = when {
                code in 200..299 -> "HTTP $code 可用"
                code == 401 || code == 403 -> "认证失败 HTTP $code ${msg.take(80)}".trim()
                code == 404 -> "端点不存在 HTTP 404"
                code in 400..499 -> "端点可达但请求被拒 HTTP $code ${msg.take(80)}".trim()
                else -> "HTTP $code ${msg.take(80)}".trim()
            }
            ProbeStatus(code, detail) to msg
        } catch (t: Throwable) {
            ProbeStatus(-1, t.message ?: t.javaClass.simpleName) to ""
        } finally {
            runCatching { c.disconnect() }
        }
    }
    val (first, firstMsg) = send(true)
    if (first.code == 400) {
        val lm = firstMsg.lowercase()
        if (lm.contains("max_tokens") || lm.contains("max_completion_tokens") || lm.contains("max_output_tokens")) {
            // 部分新模型拒绝 max_tokens 字段：去掉后重试一次
            return send(false).first
        }
    }
    return first
}

/** 2xx 视为支持；非 401/403/404 的 4xx 说明端点存在且能通到模型层，也视为支持（模型不存在除外）。 */
internal fun probeStatusSupported(status: ProbeStatus): Boolean {
    if (status.code in 200..299) return true
    if (status.code !in 400..499 || status.code == 401 || status.code == 403 || status.code == 404) return false
    val d = status.detail.lowercase()
    if (d.contains("model_not_found") || d.contains("invalid model")) return false
    if (d.contains("model") && (d.contains("not found") || d.contains("does not exist") ||
            d.contains("not supported") || d.contains("unknown"))
    ) return false
    return true
}

internal fun probeProtocol(
    baseUrl: String,
    apiKey: String,
    model: String,
    protocol: ProviderProtocol,
    timeoutMs: Int = 8_000,
    openConn: ((String) -> HttpURLConnection)? = null,
): Boolean = probeStatusSupported(probeHttp(baseUrl, apiKey, model, protocol, timeoutMs, openConn))

/** 按 [probeProtocolOrder] 依次探测，返回第一个可用协议；都不可用时 detail 汇总各协议失败原因。 */
internal fun probeFirstProtocol(
    baseUrl: String,
    apiKey: String,
    model: String,
    timeoutMs: Int = 8_000,
    openConn: ((String) -> HttpURLConnection)? = null,
): ProtoProbeResult {
    if (baseUrl.isBlank() || model.isBlank()) return ProtoProbeResult(null, "缺少 Base URL 或模型名")
    val notes = ArrayList<String>()
    for (p in probeProtocolOrder()) {
        val st = probeHttp(baseUrl, apiKey, model, p, timeoutMs, openConn)
        if (probeStatusSupported(st)) return ProtoProbeResult(p, st.detail)
        notes.add("${p.label}: ${st.detail}")
    }
    return ProtoProbeResult(null, notes.joinToString("；"))
}

internal data class ModelsProbe(val ok: Boolean, val count: Int, val error: String)

internal fun probeModelsList(
    baseUrl: String,
    apiKey: String,
    protocol: ProviderProtocol,
    timeoutMs: Int,
    openConn: ((String) -> HttpURLConnection)?,
): ModelsProbe {
    val url = protoModelsEndpoint(baseUrl, protocol)
    val c = runCatching {
        openConn?.invoke(url) ?: (URL(url).openConnection() as HttpURLConnection)
    }.getOrNull() ?: return ModelsProbe(false, 0, "无法创建连接")
    return try {
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.requestMethod = "GET"
        c.useCaches = false
        applyProtoHeaders(c, apiKey, protocol)
        c.setRequestProperty("Accept", "application/json")
        val code = c.responseCode
        val text = runCatching {
            (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { readLimited(it) }.orEmpty()
        }.getOrDefault("")
        if (code !in 200..299) {
            ModelsProbe(false, 0, "HTTP $code ${probeErrorMsg(text).take(100)}".trim())
        } else {
            val root = runCatching { JSONObject(text) }.getOrNull()
            if (root == null) {
                ModelsProbe(false, 0, "模型列表响应不是 JSON")
            } else {
                val arr = if (protocol == ProviderProtocol.Gemini) root.optJSONArray("models") else root.optJSONArray("data")
                if (arr == null) ModelsProbe(false, 0, "响应缺少模型列表字段")
                else if (arr.length() == 0) ModelsProbe(false, 0, "模型列表为空")
                else ModelsProbe(true, arr.length(), "")
            }
        }
    } catch (t: Throwable) {
        ModelsProbe(false, 0, t.message ?: t.javaClass.simpleName)
    } finally {
        runCatching { c.disconnect() }
    }
}

/** 一键测试后端连通性：先列模型，失败再发最小对话请求。 */
internal fun testProviderConnectivity(
    baseUrl: String,
    apiKey: String,
    model: String,
    protocol: ProviderProtocol,
    timeoutMs: Int = 8_000,
    openConn: ((String) -> HttpURLConnection)? = null,
): String {
    if (baseUrl.isBlank() || model.isBlank()) return "失败：缺少 Base URL 或模型名"
    val models = probeModelsList(baseUrl, apiKey, protocol, timeoutMs, openConn)
    if (models.ok) return "连通 ✓ 模型 ${models.count} 个"
    val st = probeHttp(baseUrl, apiKey, model, protocol, timeoutMs, openConn)
    if (probeStatusSupported(st)) return "连通 ✓（模型列表不可用，对话接口可用）"
    val reason = st.detail.ifBlank { models.error }
    return "失败：$reason"
}
