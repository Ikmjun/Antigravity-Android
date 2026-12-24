package com.agyapp.client

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 自定义 OpenAI 兼容后端：直接 HTTP 调 /chat/completions（stream=true，SSE），支持工具调用。 */

internal fun openAiEndpoint(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
}

internal fun openAiModelsEndpoint(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    val base = if (trimmed.endsWith("/chat/completions")) trimmed.removeSuffix("/chat/completions") else trimmed
    return "$base/models"
}

internal data class OpenAiToolCallDelta(
    val index: Int,
    val id: String = "",
    val name: String = "",
    val argumentsChunk: String = "",
)

internal data class OpenAiDelta(
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<OpenAiToolCallDelta> = emptyList(),
    val finishReason: String = "",
    val done: Boolean = false,
)

/** JSON null / 缺失 / 空串都返回空串（Android org.json 的 optString 对 JSON null 会返回字面量 "null"）。 */
internal fun JSONObject.optStringOrEmpty(key: String): String =
    if (isNull(key)) "" else optString(key, "")

internal fun parseOpenAiSseLine(raw: String): OpenAiDelta? {
    val line = raw.trim()
    if (!line.startsWith("data:")) return null
    val payload = line.substring(5).trim()
    if (payload.isEmpty()) return null
    if (payload == "[DONE]") return OpenAiDelta(done = true)
    val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return null
    val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return null
    val content = delta.optStringOrEmpty("content")
    val reasoning = delta.optStringOrEmpty("reasoning_content").ifEmpty { delta.optStringOrEmpty("reasoning") }
    val calls = ArrayList<OpenAiToolCallDelta>()
    delta.optJSONArray("tool_calls")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fn = o.optJSONObject("function")
            calls.add(
                OpenAiToolCallDelta(
                    index = o.optInt("index", i),
                    id = o.optStringOrEmpty("id"),
                    name = fn?.optStringOrEmpty("name").orEmpty(),
                    argumentsChunk = fn?.optStringOrEmpty("arguments").orEmpty(),
                ),
            )
        }
    }
    val finish = choice.optStringOrEmpty("finish_reason")
    return OpenAiDelta(content = content, reasoning = reasoning, toolCalls = calls, finishReason = finish)
}

internal val OPENAI_TOOLS_JSON: JSONArray = JSONArray(
    """[
      {"type":"function","function":{"name":"run_command","description":"在设备上执行一条 shell 命令并返回输出","parameters":{"type":"object","properties":{"cmd":{"type":"string","description":"要执行的命令"}},"required":["cmd"]}}},
      {"type":"function","function":{"name":"read_file","description":"读取设备上的文本文件（最多 8000 字）","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件绝对路径"}},"required":["path"]}}},
      {"type":"function","function":{"name":"write_file","description":"把文本写入设备上的文件（覆盖）","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件绝对路径"},"content":{"type":"string","description":"文件内容"}},"required":["path","content"]}}}
    ]""",
)

/** 执行 OpenAI 工具调用；输出截断后作为 tool 消息回填。 */
internal fun AgySession.executeOpenAiTool(name: String, argsJson: String): String {
    val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrElse { JSONObject() }
    return when (name) {
        "run_command" -> {
            val cmd = args.optString("cmd").trim()
            if (cmd.isEmpty()) "缺少 cmd 参数"
            else runSuSafe(cmd, 20L).take(4000).ifBlank { "(无输出)" }
        }
        "read_file" -> {
            val path = args.optString("path").trim()
            if (path.isEmpty()) "缺少 path 参数"
            else runSuSafe("head -c 16000 ${shq(path)} 2>&1", 10L).take(8000).ifBlank { "(空文件或不存在)" }
        }
        "write_file" -> {
            val path = args.optString("path").trim()
            val content = args.optString("content")
            if (path.isEmpty()) "缺少 path 参数"
            else {
                val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val out = runSuSafe(
                    "mkdir -p \"${'$'}(dirname ${shq(path)})\" && printf %s ${shq(b64)} | base64 -d > ${shq(path)} && echo ok",
                    15L,
                )
                if (out.trim().endsWith("ok")) "已写入 $path（${content.length} 字）" else out.ifBlank { "写入失败" }
            }
        }
        else -> "未知工具：$name"
    }
}

/** 拉取 OpenAI 兼容接口的模型列表 GET {base}/models。 */
internal fun fetchOpenAiModels(s: AgySession, cfg: OpenAiConfig): List<String> {
    val url = openAiModelsEndpoint(cfg.baseUrl)
    val c = s.openHttpConnection(url) as HttpURLConnection
    try {
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.requestMethod = "GET"
        c.useCaches = false
        c.setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "agyapp")
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()
            ?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code ${text.take(120)}")
        val arr = JSONObject(text).optJSONArray("data") ?: error("响应缺少 data")
        return buildList {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optStringOrEmpty("id").orEmpty()
                if (id.isNotBlank()) add(id)
            }
        }
    } finally {
        runCatching { c.disconnect() }
    }
}

private class OpenAiToolAcc {
    var id: String = ""
    val name = StringBuilder()
    val args = StringBuilder()
}

internal fun AgySession.runOpenAiCompat(session: Session, prompt: String, imageFiles: List<Pair<String, String>>) {
    val cfg = Backends.openAiConfig(context)
    if (!cfg.configured) {
        fail(session, "OpenAI 兼容后端未配置：请在 设置 → AI 后端 填写 Base URL、API Key、模型名")
        return
    }
    val ctx = runs[session.id] ?: return

    // 历史在主线程拷贝（Compose 状态），去掉尾部「刚加的用户气泡 + 正在跑的 Agent 占位」。
    val latch = CountDownLatch(1)
    var snapshot: List<Turn> = emptyList()
    main.post {
        snapshot = if (session.id == currentId) turns.toList() else session.turns.toList()
        latch.countDown()
    }
    latch.await(2, TimeUnit.SECONDS)
    val hist = snapshot.dropLast(1).let { if (it.lastOrNull()?.role == Role.User) it.dropLast(1) else it }

    val messages = JSONArray()
    for (t in hist) {
        if (t.text.isBlank()) continue
        messages.put(
            JSONObject()
                .put("role", if (t.role == Role.User) "user" else "assistant")
                .put("content", t.text),
        )
    }
    val lastUser = JSONObject().put("role", "user")
    if (imageFiles.isEmpty()) {
        lastUser.put("content", prompt)
    } else {
        val parts = JSONArray()
        parts.put(JSONObject().put("type", "text").put("text", prompt))
        for ((path, mime) in imageFiles) {
            val f = File(path)
            if (!f.exists()) continue
            val bytes = runCatching { f.readBytes() }.getOrNull() ?: continue
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts.put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")),
            )
        }
        lastUser.put("content", parts)
    }
    messages.put(lastUser)

    var conn: HttpURLConnection? = null
    var cancelled = false
    val t0 = System.currentTimeMillis()
    var firstThoughtAt = -1L
    var firstContentAt = -1L
    var lastChunkAt = t0
    var thoughtChunks = 0
    var contentChunks = 0
    try {
        var round = 0
        while (round < 5) {
            if (ctx.cancelRequested) {
                cancelled = true
                break
            }
            round++
            val body = JSONObject()
                .put("model", cfg.model)
                .put("stream", true)
                .put("messages", messages)
                .put("tools", OPENAI_TOOLS_JSON)
                .put("tool_choice", "auto")
                .toString()

            val c = openHttpConnection(openAiEndpoint(cfg.baseUrl)) as HttpURLConnection
            conn = c
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.useCaches = false
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            c.setRequestProperty("Accept", "text/event-stream")
            c.setRequestProperty("Accept-Encoding", "identity")
            c.setRequestProperty("Cache-Control", "no-cache")
            c.setRequestProperty("User-Agent", "agyapp")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = c.responseCode
            if (code !in 200..299) {
                val err = runCatching {
                    (c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }
                }.getOrDefault("")
                runCatching { c.disconnect() }
                val errText = runCatching {
                    val o = JSONObject(err)
                    val e = o.optJSONObject("error")
                    e?.optStringOrEmpty("message").orEmpty().ifEmpty { o.optStringOrEmpty("message") }
                }.getOrNull().orEmpty().ifEmpty { err.trim() }
                fail(session, "OpenAI 接口失败：HTTP $code ${errText.take(200)}")
                return
            }
            val toolAcc = sortedMapOf<Int, OpenAiToolAcc>()
            var finishReason = ""
            val reader = c.inputStream.bufferedReader()
            try {
                while (true) {
                    if (ctx.cancelRequested) {
                        cancelled = true
                        break
                    }
                    val line = reader.readLine() ?: break
                    val d = parseOpenAiSseLine(line) ?: continue
                    if (d.done) break
                    val now = System.currentTimeMillis()
                    if (d.finishReason.isNotEmpty()) finishReason = d.finishReason
                    if (d.reasoning.isNotEmpty()) {
                        if (firstThoughtAt < 0) firstThoughtAt = now
                        thoughtChunks++
                        lastChunkAt = now
                    }
                    if (d.content.isNotEmpty()) {
                        if (firstContentAt < 0) firstContentAt = now
                        contentChunks++
                        lastChunkAt = now
                    }
                    var appended = false
                    if (d.content.isNotEmpty()) {
                        synchronized(ctx) { ctx.acc.append(d.content) }
                        appended = true
                    }
                    if (d.reasoning.isNotEmpty()) {
                        synchronized(ctx) { ctx.thoughtAcc.append(d.reasoning) }
                        appended = true
                    }
                    for (tc in d.toolCalls) {
                        val acc = toolAcc.getOrPut(tc.index) { OpenAiToolAcc() }
                        if (tc.id.isNotEmpty()) acc.id = tc.id
                        if (tc.name.isNotEmpty()) acc.name.append(tc.name)
                        if (tc.argumentsChunk.isNotEmpty()) acc.args.append(tc.argumentsChunk)
                        appended = true
                    }
                    if (appended) scheduleStreamFlush(session.id, ctx)
                }
            } finally {
                runCatching { reader.close() }
                runCatching { c.disconnect() }
                conn = null
            }
            if (ctx.cancelRequested) {
                cancelled = true
                break
            }
            val calls = toolAcc.values.filter { it.name.isNotBlank() }
            if (calls.isEmpty()) break

            val toolCallsArr = JSONArray()
            val prepared = calls.mapIndexed { i, acc ->
                val id = acc.id.ifBlank { "call_${round}_$i" }
                val name = acc.name.toString()
                val args = acc.args.toString().ifBlank { "{}" }
                toolCallsArr.put(
                    JSONObject().put("id", id).put("type", "function")
                        .put("function", JSONObject().put("name", name).put("arguments", args)),
                )
                Triple(id, name, args)
            }
            messages.put(
                JSONObject().put("role", "assistant").put("content", "").put("tool_calls", toolCallsArr),
            )
            for ((id, name, args) in prepared) {
                synchronized(ctx) {
                    ctx.thoughtAcc.append("\n[调用 $name: ${args.take(160)}]\n")
                }
                val out = executeOpenAiTool(name, args)
                messages.put(
                    JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out),
                )
            }
            scheduleStreamFlush(session.id, ctx)
            android.util.Log.i("OpenAiCompat", "round $round tool calls=${prepared.size} finish=$finishReason")
        }
        if (ctx.cancelRequested) cancelled = true
    } catch (t: Throwable) {
        if (ctx.cancelRequested) {
            cancelled = true
        } else {
            fail(session, "OpenAI 兼容请求失败：${t.message ?: t.javaClass.simpleName}")
            return
        }
    } finally {
        runCatching { conn?.disconnect() }
        runCatching {
            val logLine = "t=" + t0 +
                " firstThoughtΔ=" + (if (firstThoughtAt > 0) firstThoughtAt - t0 else -1L) + "ms" +
                " firstContentΔ=" + (if (firstContentAt > 0) firstContentAt - t0 else -1L) + "ms" +
                " total=" + (System.currentTimeMillis() - t0) + "ms" +
                " thoughtChunks=" + thoughtChunks +
                " contentChunks=" + contentChunks +
                " cancelled=" + (cancelled || ctx.cancelRequested)
            val f = File(context.filesDir, "openai_stream.log")
            if (f.length() > 131072) f.delete()
            f.appendText(logLine + "\n")
            android.util.Log.i("OpenAiCompat", logLine)
        }
    }

    val wasCancelled = cancelled || ctx.cancelRequested
    main.post {
        flushToolUpdates(session.id)
        runs.remove(session.id)
        runningSessions.remove(session.id)
        if (runs.isEmpty()) {
            RunService.stop(context)
            (context.applicationContext as? AgyApp)?.setTaskRunning(false)
            releaseVirtualDisplayIfIdle()
        }
        val text = ctx.acc.toString()
        getTurn(session.id, ctx.index)?.let { old ->
            setTurn(
                session.id, ctx.index, old.copy(
                    text = clampStreamText(text),
                    thoughtText = clampStreamText(ctx.thoughtAcc.toString().trim()),
                    meta = if (wasCancelled) "openai · 已停止" else "openai · 完成",
                    status = if (wasCancelled) RunStatus.CANCELLED else RunStatus.FINISHED,
                    snapshotRef = ctx.snapshotRef,
                    snapshotHost = ctx.snapshotHost,
                ),
            )
        }
        save()
        pumpWaiting(session.id)
        if (!wasCancelled && text.isNotBlank()) {
            RunService.notifyDone(context, "agy 回复好了", text.take(120), session.id)
        }
    }
}
