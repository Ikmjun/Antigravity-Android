package com.agyapp.client

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 自定义 OpenAI 兼容后端：直接 HTTP 调 /chat/completions（stream=true，SSE）。 */

internal fun openAiEndpoint(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
}

internal data class OpenAiDelta(
    val content: String = "",
    val reasoning: String = "",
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
    return OpenAiDelta(content = content, reasoning = reasoning)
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

    val body = JSONObject()
        .put("model", cfg.model)
        .put("stream", true)
        .put("messages", messages)
        .toString()

    var conn: HttpURLConnection? = null
    var cancelled = false
    val t0 = System.currentTimeMillis()
    var firstThoughtAt = -1L
    var firstContentAt = -1L
    var lastChunkAt = t0
    var thoughtChunks = 0
    var contentChunks = 0
    try {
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
        c.inputStream.bufferedReader().use { reader ->
            while (true) {
                if (ctx.cancelRequested) {
                    cancelled = true
                    break
                }
                val line = reader.readLine() ?: break
                val d = parseOpenAiSseLine(line) ?: continue
                if (d.done) break
                val now = System.currentTimeMillis()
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
                if (appended) scheduleStreamFlush(session.id, ctx)
            }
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
