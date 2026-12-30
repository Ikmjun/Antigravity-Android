package com.agyapp.client

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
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
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    /** 流内顶层 error 对象的消息（OpenAI 兼容服务端错误事件）。 */
    val errorMessage: String = "",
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
    val choicesArr = obj.optJSONArray("choices")
    if (choicesArr == null && obj.has("error") && !obj.isNull("error")) {
        val errObj = obj.optJSONObject("error")
        val em = when {
            errObj != null -> errObj.optStringOrEmpty("message").ifEmpty { errObj.toString().take(200) }
            else -> obj.optString("error", "").take(200)
        }
        if (em.isNotEmpty()) return OpenAiDelta(errorMessage = em)
    }
    val usage = obj.optJSONObject("usage")
    val promptTok = usage?.optInt("prompt_tokens", 0) ?: 0
    val compTok = usage?.optInt("completion_tokens", 0) ?: 0
    val totalTok = usage?.optInt("total_tokens", 0) ?: 0
    // 只读取 choices[0]（n=1）；choices[1..] 忽略
    val choice = choicesArr?.optJSONObject(0)
    val delta = choice?.optJSONObject("delta") ?: choice?.optJSONObject("message")
    if (delta == null) {
        // stream_options.include_usage 的最后一个 chunk：choices 为空、只有 usage
        return if (promptTok > 0 || compTok > 0 || totalTok > 0) {
            OpenAiDelta(promptTokens = promptTok, completionTokens = compTok, totalTokens = totalTok)
        } else {
            null
        }
    }
    val content = delta.optStringOrEmpty("content")
    val reasoning = delta.optStringOrEmpty("reasoning_content").ifEmpty { delta.optStringOrEmpty("reasoning") }
    val calls = ArrayList<OpenAiToolCallDelta>()
    delta.optJSONArray("tool_calls")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fn = o.optJSONObject("function")
            val idx = o.optInt("index", -1).let { if (it >= 0) it else i }
            calls.add(
                OpenAiToolCallDelta(
                    index = idx,
                    id = o.optStringOrEmpty("id"),
                    name = fn?.optStringOrEmpty("name").orEmpty(),
                    argumentsChunk = fn?.optStringOrEmpty("arguments").orEmpty(),
                ),
            )
        }
    }
    val finish = choice?.optStringOrEmpty("finish_reason").orEmpty()
    return OpenAiDelta(
        content = content,
        reasoning = reasoning,
        toolCalls = calls,
        finishReason = finish,
        promptTokens = promptTok,
        completionTokens = compTok,
        totalTokens = totalTok,
    )
}

internal val OPENAI_TOOLS_JSON: JSONArray = JSONArray(
    """[
      {"type":"function","function":{"name":"run_command","description":"在设备上执行一条 shell 命令并返回输出（最多 4000 字）","parameters":{"type":"object","properties":{"cmd":{"type":"string","description":"要执行的命令"}},"required":["cmd"]}}},
      {"type":"function","function":{"name":"read_file","description":"读取设备上的文本文件（最多 8000 字）","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件绝对路径"}},"required":["path"]}}},
      {"type":"function","function":{"name":"write_file","description":"把文本写入设备上的文件（覆盖）","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件绝对路径"},"content":{"type":"string","description":"文件内容"}},"required":["path","content"]}}},
      {"type":"function","function":{"name":"edit_file","description":"对文件做精确文本替换（比 write_file 安全，只改动匹配到的片段）。old_text 必须与文件内容完全一致（含缩进）。","parameters":{"type":"object","properties":{"path":{"type":"string","description":"文件绝对路径"},"old_text":{"type":"string","description":"要被替换的原文（需唯一匹配）"},"new_text":{"type":"string","description":"替换成的新文本"},"replace_all":{"type":"boolean","description":"是否替换所有匹配项，默认 false"}},"required":["path","old_text","new_text"]}}},
      {"type":"function","function":{"name":"fetch_url","description":"抓取一个 http/https 网页或文本接口（GET，最多 2MB、30 秒），HTML 会去标签转纯文本后返回最多 8000 字。长内容用 offset 分页续读。只返回文本，不返回图片。","parameters":{"type":"object","properties":{"url":{"type":"string","description":"要抓取的 http/https URL"},"offset":{"type":"integer","description":"可选，从正文第几个字符开始返回（分页续读用），默认 0"}},"required":["url"]}}},
      {"type":"function","function":{"name":"web_search","description":"用搜索引擎检索公开网页，返回最多 5 条「标题 / 链接 / 摘要」。需要全文时再用 fetch_url 打开链接。","parameters":{"type":"object","properties":{"query":{"type":"string","description":"搜索关键词"}},"required":["query"]}}},
      {"type":"function","function":{"name":"list_directory","description":"列出目录内容（名称 / 类型 / 大小），最多 100 条。","parameters":{"type":"object","properties":{"path":{"type":"string","description":"目录绝对路径，默认当前目录 ."}},"required":["path"]}}},
      {"type":"function","function":{"name":"grep_files","description":"在目录中递归搜索文本内容，返回「路径:行号: 内容」，最多 50 行。","parameters":{"type":"object","properties":{"pattern":{"type":"string","description":"要搜索的文本（字面量）"},"path":{"type":"string","description":"搜索目录，默认 ."},"glob":{"type":"string","description":"可选，只搜匹配的文件，如 *.kt"}},"required":["pattern"]}}},
      {"type":"function","function":{"name":"glob_files","description":"按文件名模式递归查找文件，最多 80 个。","parameters":{"type":"object","properties":{"pattern":{"type":"string","description":"文件名模式，如 *.json"},"path":{"type":"string","description":"搜索根目录，默认 ."}},"required":["pattern"]}}},
      {"type":"function","function":{"name":"terminal_job","description":"管理后台长任务（编译、下载、服务等）。start 启动并返回 id；read 查看最近输出与存活状态；stop 结束；list 列出全部任务。","parameters":{"type":"object","properties":{"action":{"type":"string","description":"start / read / stop / list"},"cmd":{"type":"string","description":"action=start 时要执行的命令"},"id":{"type":"string","description":"action=read/stop 时的任务 id"}},"required":["action"]}}},
      {"type":"function","function":{"name":"read_image","description":"读取一张图片并回传给模型查看（图片以 base64 附在下一条用户消息里）。可以传本地路径，也可以传图片 URL 自动下载。","parameters":{"type":"object","properties":{"path":{"type":"string","description":"图片文件绝对路径（jpg/png/webp/gif）"},"url":{"type":"string","description":"可选，网络图片 URL（与 path 二选一）"}},"required":[]}}},
      {"type":"function","function":{"name":"update_plan","description":"更新任务清单：把多步骤任务的步骤与进度写下来，聊天界面会显示为「任务清单」卡片；开始、推进、完成某一步时再次调用更新，step 步骤标题必须使用简短简体中文。","parameters":{"type":"object","properties":{"plan":{"type":"array","items":{"type":"object","properties":{"step":{"type":"string","description":"步骤内容（使用简短简体中文）"},"status":{"type":"string","enum":["pending","in_progress","completed"],"description":"状态"}},"required":["step","status"]}}},"required":["plan"]}}}
    ]""",
).apply { put(SubagentRunner.toolJson()) }

internal fun runSuDirect(cmd: String, timeoutSec: Long = 10L): String = runCatching {
    val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
    val outBuf = ByteArrayOutputStream()
    val reader = Thread {
        runCatching {
            p.inputStream.use { ins -> ins.copyTo(outBuf) }
        }
    }.apply {
        isDaemon = true
        start()
    }
    try {
        val finished = p.waitFor(timeoutSec, TimeUnit.SECONDS)
        if (!finished) {
            p.destroyForcibly()
            reader.join(200)
            ""
        } else {
            reader.join(2000)
            val text = outBuf.toString(Charsets.UTF_8.name()).trim()
            val code = p.exitValue()
            if (code != 0 && text.isNotEmpty()) "$text\n[exit=$code]" else text
        }
    } finally {
        runCatching { if (p.isAlive) p.destroyForcibly() }
    }
}.getOrDefault("")

internal const val IMAGE_TOOL_PREFIX = "[image] "

/** 无换行 Base64（用 JDK 实现，JVM 单测里也可用）。 */
internal fun encodeBase64NoWrap(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)

/** 纯函数：把 HTML 粗略转成纯文本（去脚本/样式/注释/标签，解码常见实体，压缩空白）。 */
internal fun htmlToPlainText(raw: String): String {
    var s = raw
    s = Regex("(?is)<(script|style)[^>]*>.*?</\\1>").replace(s, " ")
    s = Regex("(?is)<!--.*?-->").replace(s, " ")
    s = Regex("(?i)<br\\s*/?>|</p>|</div>|</li>|</tr>|</h[1-6]>").replace(s, "\n")
    s = Regex("(?s)<[^>]+>").replace(s, " ")
    s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
        runCatching { String(Character.toChars(m.groupValues[1].toInt(16))) }.getOrDefault(" ")
    }
    s = Regex("&#(\\d+);").replace(s) { m ->
        runCatching { String(Character.toChars(m.groupValues[1].toInt())) }.getOrDefault(" ")
    }
    s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
    return s.lines()
        .map { it.replace(Regex("[ \\t\\r\\f\\u000B]+"), " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

private fun charsetFromContentType(ct: String): java.nio.charset.Charset {
    val m = Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(ct)
    val name = m?.groupValues?.getOrNull(1)?.trim('"', '\'') ?: return Charsets.UTF_8
    return runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
}

/** 判断抓取异常是否值得应用层重试（对端断开/超时类；DNS、证书、非法参数不重试）。 */
internal fun fetchRetryable(err: Throwable): Boolean {
    var t: Throwable? = err
    var depth = 0
    while (t != null && depth < 5) {
        if (t is SocketTimeoutException) return true
        if (t is IOException) {
            val m = (t.message ?: "").lowercase()
            if (m.contains("unexpected end of stream") ||
                m.contains("connection reset") ||
                m.contains("broken pipe") ||
                m.contains("eof") ||
                m.contains("timeout") ||
                m.contains("timed out") ||
                m.contains("connection closed")
            ) return true
        }
        t = t.cause
        depth++
    }
    return false
}

/** 第 attempt 次失败后的退避毫秒数（400ms 起，单次上限 1000ms）。 */
internal fun fetchBackoffMs(attempt: Int): Long = (400L * attempt).coerceIn(0L, 1000L)

/** 这些 HTTP 状态码值得重试。 */
internal fun isRetryableHttpStatus(code: Int): Boolean =
    code in setOf(408, 425, 429, 500, 502, 503, 504)

private const val FETCH_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private const val FETCH_ACCEPT =
    "text/html,application/xhtml+xml,application/xml;q=0.9,text/plain;q=0.8,application/json;q=0.7,*/*;q=0.6"

/** GET 抓取网页/文本：最多 2 次尝试 + 总时长预算（timeoutMs + 30s），HTML 去标签，返回最多 maxChars 字纯文本。 */
internal fun fetchUrlText(
    urlStr: String,
    maxBytes: Int = 2 * 1024 * 1024,
    maxChars: Int = 8000,
    timeoutMs: Int = 30_000,
    offset: Int = 0,
): String {
    val url = runCatching { URL(urlStr.trim()) }.getOrNull() ?: return "无效 URL：$urlStr"
    if (url.protocol != "http" && url.protocol != "https") return "只支持 http/https URL"
    val maxAttempts = 2
    val deadline = System.currentTimeMillis() + timeoutMs + 30_000L
    var attempt = 1
    var lastMsg = ""
    while (attempt <= maxAttempts) {
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0) break
        var c: HttpURLConnection? = null
        try {
            c = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = minOf(remaining, 10_000L).toInt()
                readTimeout = minOf(remaining, 20_000L).toInt()
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", FETCH_UA)
                setRequestProperty("Accept", FETCH_ACCEPT)
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Connection", "close")
            }
            val code = c.responseCode
            if (code !in 200..299) {
                val errSnip = runCatching {
                    c.errorStream?.use { ins ->
                        val b = ByteArray(1024)
                        val r = ins.read(b)
                        if (r > 0) String(b, 0, r, Charsets.UTF_8).replace(Regex("[\\s]+"), " ").trim().take(200) else ""
                    }.orEmpty()
                }.getOrDefault("")
                lastMsg = "HTTP $code：$urlStr" + if (errSnip.isNotEmpty()) " $errSnip" else ""
                if (isRetryableHttpStatus(code) && attempt < maxAttempts) {
                    val wait = fetchBackoffMs(attempt)
                    if (deadline - System.currentTimeMillis() > wait) {
                        runCatching { Thread.sleep(wait) }
                        attempt++
                        continue
                    }
                }
                return lastMsg
            }
            val ct = c.contentType.orEmpty()
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            c.inputStream.use { ins ->
                while (total < maxBytes) {
                    val r = ins.read(chunk)
                    if (r < 0) break
                    val take = minOf(r, maxBytes - total)
                    if (take > 0) {
                        buf.write(chunk, 0, take)
                        total += take
                    }
                }
            }
            val rawBytes = buf.toByteArray()
            var text = String(rawBytes, charsetFromContentType(ct))
            if (total >= maxBytes) text = text.trimEnd('\uFFFD')
            val trimmed = text.trimStart()
            val looksHtml = ct.lowercase().contains("html") ||
                trimmed.startsWith("<!doctype html", true) || trimmed.startsWith("<html", true)
            if (looksHtml) text = htmlToPlainText(text)
            return pageSlice(text.trim(), offset, maxChars).ifBlank { "(空响应)" }
        } catch (t: Throwable) {
            val brief = t.message ?: t.javaClass.simpleName
            lastMsg = "抓取失败（已重试 ${attempt - 1} 次）：$brief"
            if (fetchRetryable(t) && attempt < maxAttempts) {
                val wait = fetchBackoffMs(attempt)
                if (deadline - System.currentTimeMillis() > wait) {
                    runCatching { Thread.sleep(wait) }
                    attempt++
                    continue
                }
            }
            return lastMsg
        } finally {
            runCatching { c?.disconnect() }
        }
    }
    return lastMsg.ifBlank { "抓取失败：超过总时长预算" }
}

/** 按扩展名推断图片 MIME。 */
internal fun mimeTypeForImagePath(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "png" -> "image/png"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "bmp" -> "image/bmp"
    else -> "image/jpeg"
}

/** 读取本地图片文件（供 read_image 回传）；不存在/空/过大返回 null。 */
internal fun readImageFile(path: String): Pair<ByteArray, String>? {
    val f = File(path.trim())
    if (!f.isFile || f.length() <= 0L || f.length() > 8L * 1024 * 1024) return null
    val bytes = runCatching { f.readBytes() }.getOrNull() ?: return null
    return bytes to mimeTypeForImagePath(path)
}

/** 识别 read_image 工具返回的 "[image] path" 标记。 */
internal fun toolImagePath(output: String): String? =
    if (output.startsWith(IMAGE_TOOL_PREFIX)) output.removePrefix(IMAGE_TOOL_PREFIX).trim().ifEmpty { null } else null

/** 执行 OpenAI 工具调用（顶层直调，不依赖 AgySession；供主循环与子代理共用）。 */
internal fun executeToolDirect(name: String, argsJson: String, workHost: String = ""): String {
    val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrNull()
        ?: return "[ARG] 参数 JSON 无法解析：${argsJson.take(120)}"
    fun fail(msg: String): String = classifyToolError(msg) + msg
    fun resolvePath(p: String): String =
        if (workHost.isBlank() || p.startsWith("/")) p else "$workHost/$p"
    return when (name) {
        "run_command" -> {
            val cmd = args.optStringOrEmpty("cmd").trim()
            if (cmd.isEmpty()) fail("缺少 cmd 参数")
            else {
                val fullCmd = if (workHost.isBlank()) cmd else "cd ${shq(workHost)} && $cmd"
                truncateWithNotice(runSuDirect(fullCmd, 20L), 4000).ifBlank { "(无输出)" }
            }
        }
        "read_file" -> {
            val rawPath = args.optStringOrEmpty("path").trim()
            if (rawPath.isEmpty()) fail("缺少 path 参数")
            else {
                val path = resolvePath(rawPath)
                val raw = runSuDirect("head -c 64000 ${shq(path)} 2>&1", 10L)
                if (raw.isBlank() || raw.contains("No such file or directory")) fail("文件不存在或为空：$path")
                else truncateWithNotice(raw, 8000)
            }
        }
        "write_file" -> {
            val rawPath = args.optStringOrEmpty("path").trim()
            val content = args.optStringOrEmpty("content")
            if (rawPath.isEmpty()) fail("缺少 path 参数") else writeTextFile(resolvePath(rawPath), content)
        }
        "edit_file" -> {
            val rawPath = args.optStringOrEmpty("path").trim()
            val old = args.optStringOrEmpty("old_text")
            val new = args.optStringOrEmpty("new_text")
            val all = args.optBoolean("replace_all", false)
            when {
                rawPath.isEmpty() -> fail("缺少 path 参数")
                old.isEmpty() -> fail("缺少 old_text 参数")
                else -> {
                    val path = resolvePath(rawPath)
                    val cur = runSuDirect("cat ${shq(path)} 2>/dev/null", 15L)
                    when {
                        cur.isEmpty() -> fail("文件不存在或为空：$path")
                        else -> {
                            val (next, err) = applyEdit(cur, old, new, all)
                            if (err != null) fail(err) else writeTextFile(path, next)
                        }
                    }
                }
            }
        }
        "fetch_url" -> {
            val url = args.optStringOrEmpty("url").trim()
            val offset = args.optInt("offset", 0)
            if (url.isEmpty()) fail("缺少 url 参数") else fetchUrlText(url, offset = offset)
        }
        "web_search" -> {
            val q = args.optStringOrEmpty("query").trim()
            if (q.isEmpty()) fail("缺少 query 参数") else webSearchText(q)
        }
        "list_directory" -> {
            val path = resolvePath(args.optStringOrEmpty("path").trim().ifEmpty { "." })
            val raw = runSuDirect("ls -la ${shq(path)} 2>&1", 10L)
            if (raw.contains("No such file") || raw.contains("Permission denied")) fail(raw.trim().take(300))
            else formatDirectoryListing(raw)
        }
        "grep_files" -> {
            val pattern = args.optStringOrEmpty("pattern").trim()
            val path = resolvePath(args.optStringOrEmpty("path").trim().ifEmpty { "." })
            val glob = args.optStringOrEmpty("glob").trim()
            if (pattern.isEmpty()) fail("缺少 pattern 参数")
            else {
                val inc = if (glob.isEmpty()) "" else "--include=${shq(glob)} "
                formatGrepOutput(
                    runSuDirect("grep -rn $inc-- ${shq(pattern)} ${shq(path)} 2>/dev/null | head -50", 30L),
                )
            }
        }
        "glob_files" -> {
            val pattern = args.optStringOrEmpty("pattern").trim()
            val path = resolvePath(args.optStringOrEmpty("path").trim().ifEmpty { "." })
            if (pattern.isEmpty()) fail("缺少 pattern 参数")
            else formatGlobOutput(
                runSuDirect("find ${shq(path)} -maxdepth 6 -name ${shq(pattern)} 2>/dev/null | head -80", 30L),
            )
        }
        "terminal_job" -> when (args.optStringOrEmpty("action").trim().lowercase()) {
            "start" -> TerminalJob.start(args.optStringOrEmpty("cmd"))
            "read" -> TerminalJob.read(args.optStringOrEmpty("id"))
            "stop" -> TerminalJob.stop(args.optStringOrEmpty("id"))
            "list", "" -> TerminalJob.list()
            else -> fail("action 只能是 start/read/stop/list")
        }
        "read_image" -> {
            val localPath = args.optStringOrEmpty("path").trim()
            val url = args.optStringOrEmpty("url").trim()
            when {
                localPath.isEmpty() && url.isNotEmpty() -> {
                    val (p, err) = downloadImageToTemp(url)
                    if (p == null) fail("下载图片失败：$err") else IMAGE_TOOL_PREFIX + p
                }
                localPath.isEmpty() -> fail("缺少 path 或 url 参数")
                else -> {
                    val resolved = resolvePath(localPath)
                    val img = readImageFile(resolved)
                    if (img == null) fail("无法读取图片（不存在、为空或超过 8MB）：$resolved")
                    else IMAGE_TOOL_PREFIX + resolved
                }
            }
        }
        "update_plan" -> "已更新任务清单"
        else -> fail("未知工具：$name")
    }
}

/** 执行 OpenAI 工具调用；输出截断后作为 tool 消息回填。 */
internal fun AgySession.executeOpenAiTool(name: String, argsJson: String, workHost: String = ""): String =
    executeToolDirect(name, argsJson, workHost)

private val compatToolSeq = java.util.concurrent.atomic.AtomicLong()

/** 纯函数：OpenAI 兼容路径工具卡片的一行摘要（≤200 字，非法 JSON 回退压缩后的原始参数）。 */
internal fun compatToolDetail(name: String, argsJson: String): String {
    val raw = argsJson.trim()
    val obj = runCatching { JSONObject(raw.ifBlank { "{}" }) }.getOrNull()
    fun field(k: String): String = obj?.optStringOrEmpty(k)?.trim().orEmpty()
    val ws = Regex("\\s+")
    val fallback = ws.replace(raw, " ").trim().take(160)
    var detail = when (name) {
        "run_command" -> field("cmd")
        "read_file", "edit_file" -> field("path")
        "write_file" -> {
            val path = field("path")
            val content = ws.replace(field("content"), " ").take(40)
            when {
                path.isNotEmpty() && content.isNotEmpty() -> "$path · $content"
                else -> path.ifEmpty { content }
            }
        }
        "read_image" -> field("path").ifEmpty { field("url") }
        "fetch_url" -> field("url")
        "web_search" -> field("query")
        "grep_files" -> listOf(field("pattern"), field("path")).filter { it.isNotEmpty() }.joinToString(" · ")
        HANDOFF_TOOL_NAME -> parseHandoffPlan(raw).let { ws.replace(it, " ").trim().take(160) }
        else -> fallback
    }
    if (detail.isBlank()) detail = fallback
    detail = ws.replace(detail, " ").trim()
    return if (detail.length <= 200) detail else detail.take(200)
}

/** 纯函数：OpenAI 兼容路径工具输出是否应标红为失败（[image] 读取成功不算失败）。 */
internal fun compatToolFailed(output: String): Boolean {
    val out = output.trim()
    if (out.isEmpty()) return false
    if (out.startsWith(IMAGE_TOOL_PREFIX.trim())) return false
    if (out.startsWith("[ERR]") || out.startsWith("[RETRY]") || out.startsWith("[ARG]") ||
        out.startsWith("[NOTFOUND]") || out.startsWith("[PERM]")) return true
    if ("失败：" in out || "未知工具" in out || out.startsWith("缺少 ")) return true
    return false
}

/** 把一条工具的终态写入 Turn.tools（图片输出转成卡片 imagePath）。 */
private fun AgySession.updateCompatToolCard(
    sessionId: String,
    ctx: RunCtx,
    tcId: String,
    name: String,
    detail: String,
    rawOutput: String,
) {
    val img = toolImagePath(rawOutput)
    val outText = if (img != null) rawOutput.removePrefix(IMAGE_TOOL_PREFIX).trim().let { "已读取图片：$it" } else rawOutput
    enqueueToolUpdate(sessionId, ctx, tcId, name, detail, outText, true, compatToolFailed(rawOutput), img)
}

/** 一批工具调用：先按顺序登记本轮全部工具卡片（running），subagent 走后台线程并行隔离执行，其余工具按原顺序执行；结果保持原顺序。 */
private fun AgySession.executeToolBatch(
    sessionId: String,
    ctx: RunCtx,
    cfg: OpenAiConfig,
    parentHist: List<Pair<String, String>>,
    prepared: List<Triple<String, String, String>>,
    allowedTools: Set<String>? = null,
): List<Triple<String, String, String>> {
    val results = arrayOfNulls<String>(prepared.size)
    val tcIds = prepared.mapIndexed { i, (id, _, _) ->
        "oa-${compatToolSeq.incrementAndGet()}-$i-${id.take(24)}"
    }
    val details = prepared.map { (_, name, args) -> compatToolDetail(name, args) }
    val sess = runCatching { sessionOf(sessionId) }.getOrNull()
    val workHost = runCatching {
        workspaces.getOrElse(sess?.workspace ?: 0) { workspaces[0] }.host
    }.getOrDefault("")
    // 先按模型给出的顺序登记整批卡片（running），再开始执行，保证卡片顺序与 tool_calls 一致
    prepared.forEachIndexed { i, (_, name, args) ->
        enqueueToolUpdate(sessionId, ctx, tcIds[i], name, details[i], "", false, false, null, parseTaskPlan(name, args))
    }
    val appCtx = context.applicationContext
    val threads = ArrayList<Thread>()
    prepared.forEachIndexed { i, (_, name, args) ->
        if (name == SubagentRunner.TOOL_NAME) {
            if (allowedTools != null && name !in allowedTools) {
                val out = "[PERM] 当前模式未允许工具 $name"
                results[i] = out
                updateCompatToolCard(sessionId, ctx, tcIds[i], name, details[i], out)
                return@forEachIndexed
            }
            if (ctx.cancelRequested) {
                val out = "[CANCELLED] 用户已停止"
                results[i] = out
                updateCompatToolCard(sessionId, ctx, tcIds[i], name, details[i], out)
                return@forEachIndexed
            }
            val t = Thread({
                val out = runCatching {
                    val spec = SubagentRunner.parseArgs(args)
                    if (spec == null) {
                        "子代理参数无效：缺少 prompt"
                    } else {
                        SubagentRunner.run(
                            appCtx, sessionId, cfg, parentHist, spec,
                            isCancelled = { ctx.cancelRequested },
                        )
                    }
                }.getOrElse { err ->
                    "[ERR] 子代理异常：${err.message ?: err.javaClass.simpleName}"
                }
                results[i] = out
                updateCompatToolCard(sessionId, ctx, tcIds[i], name, details[i], out)
                scheduleStreamFlush(sessionId, ctx)
            }, "agy-subagent-$i")
            t.isDaemon = true
            t.start()
            threads.add(t)
        }
    }
    for (i in prepared.indices) {
        val (_, name, args) = prepared[i]
        if (name == SubagentRunner.TOOL_NAME) continue
        val blocked = when {
            allowedTools != null && name !in allowedTools -> "[PERM] 当前模式未允许工具 $name"
            ctx.cancelRequested -> "[CANCELLED] 用户已停止"
            else -> null
        }
        val out = if (blocked != null) {
            blocked
        } else if (name == "update_plan") {
            executeOpenAiTool(name, args, workHost)
        } else {
            val perm = runCatching { effectivePermission(sessionOf(sessionId)) }.getOrNull()
            if (LocalMcpServer.shouldApproveTool(perm, name)) {
                val argsObj = runCatching { JSONObject(args.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                if (LocalMcpServer.requestToolApproval(name, argsObj, this, sessionOf(sessionId))) {
                    executeOpenAiTool(name, args, workHost)
                } else {
                    "[PERM] 用户拒绝了该操作，或等待确认超时。"
                }
            } else {
                executeOpenAiTool(name, args, workHost)
            }
        }
        results[i] = out
        updateCompatToolCard(sessionId, ctx, tcIds[i], name, details[i], out)
    }
    try {
        for (t in threads) runCatching { t.join() }
    } finally {
        for (i in prepared.indices) {
            if (results[i] == null) {
                val out = "[ERR] 子代理异常：无结果"
                results[i] = out
                updateCompatToolCard(sessionId, ctx, tcIds[i], prepared[i].second, details[i], out)
            }
        }
    }
    return prepared.mapIndexed { i, (id, name, _) ->
        Triple(id, name, results[i] ?: "[ERR] 子代理异常：无结果")
    }
}

/** 拉取 OpenAI 兼容接口的模型列表 GET {base}/models。 */
internal fun fetchOpenAiModels(s: AgySession, cfg: OpenAiConfig): List<String> {
    val url = protoModelsEndpoint(cfg.baseUrl, cfg.protocol)
    val c = s.openHttpConnection(url) as HttpURLConnection
    try {
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.requestMethod = "GET"
        c.useCaches = false
        applyProtoHeaders(c, cfg.apiKey, cfg.protocol)
        c.setRequestProperty("Accept", "application/json")
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()
            ?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code ${text.take(120)}")
        val root = JSONObject(text)
        if (cfg.protocol == ProviderProtocol.Gemini) {
            val arr = root.optJSONArray("models") ?: error("响应缺少 models")
            return buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optStringOrEmpty("name").orEmpty()
                    val id = name.removePrefix("models/")
                    if (id.isNotBlank()) add(id)
                }
            }
        }
        val arr = root.optJSONArray("data") ?: error("响应缺少 data")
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

internal fun openAiChatHeaders(c: HttpURLConnection, apiKey: String) {
    c.setRequestProperty("Content-Type", "application/json")
    c.setRequestProperty("Authorization", "Bearer $apiKey")
    c.setRequestProperty("Accept", "text/event-stream")
    c.setRequestProperty("Accept-Encoding", "identity")
    c.setRequestProperty("Cache-Control", "no-cache")
    c.setRequestProperty("User-Agent", "agyapp")
}

/**
 * 发一次流式 POST：可重试的传输异常 / HTTP 429·5xx 最多重试 [PROTO_MAX_RETRIES] 次，
 * 退避可被 ctx.cancelRequested 打断；连接登记到 ctx.activeConn 以便取消时立即断开。
 * 返回已读到 responseCode 的连接（非 2xx 也原样返回，由调用方读错误体并处理）。
 */
private fun AgySession.postProtoWithRetry(
    ctx: RunCtx,
    url: String,
    body: String,
    applyHeaders: (HttpURLConnection) -> Unit,
    onConn: (HttpURLConnection?) -> Unit,
): HttpURLConnection {
    var attempt = 0
    while (true) {
        if (ctx.cancelRequested) throw java.io.InterruptedIOException("cancelled")
        val c = openHttpConnection(url) as HttpURLConnection
        onConn(c)
        ctx.activeConn = c
        if (ctx.cancelRequested) {
            runCatching { c.disconnect() }
            onConn(null)
            if (ctx.activeConn === c) ctx.activeConn = null
            throw java.io.InterruptedIOException("cancelled")
        }
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.useCaches = false
            applyHeaders(c)
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299 && protoRetryableHttp(code) && attempt < PROTO_MAX_RETRIES) {
                attempt++
                runCatching { c.disconnect() }
                onConn(null)
                if (ctx.activeConn === c) ctx.activeConn = null
                if (sleepCancelable(ctx, protoBackoffMs(attempt) + java.util.Random().nextLong(0, 200))) {
                    throw java.io.InterruptedIOException("cancelled")
                }
                continue
            }
            return c
        } catch (t: Throwable) {
            runCatching { c.disconnect() }
            onConn(null)
            if (ctx.activeConn === c) ctx.activeConn = null
            if (ctx.cancelRequested) throw t
            if (protoRetryableError(t) && attempt < PROTO_MAX_RETRIES) {
                attempt++
                if (sleepCancelable(ctx, protoBackoffMs(attempt) + java.util.Random().nextLong(0, 200))) throw t
                continue
            }
            throw t
        }
    }
}

private class OpenAiToolAcc {
    var id: String = ""
    val name = StringBuilder()
    val args = StringBuilder()
    var sig: String = ""
}

/** 纯函数：按开关过滤工具表里的 subagent 工具（enabled=true 返回原表）。 */
internal fun filterSubagentTool(tools: JSONArray, enabled: Boolean): JSONArray {
    if (enabled) return tools
    val out = JSONArray()
    for (i in 0 until tools.length()) {
        val t = tools.optJSONObject(i) ?: continue
        val name = t.optJSONObject("function")?.optStringOrEmpty("name").orEmpty()
        if (name == SubagentRunner.TOOL_NAME) continue
        out.put(t)
    }
    return out
}

/** 纯函数：从 Chat 格式工具表提取工具名集合。 */
internal fun toolNamesOf(tools: JSONArray): Set<String> {
    val out = HashSet<String>()
    for (i in 0 until tools.length()) {
        val n = tools.optJSONObject(i)?.optJSONObject("function")?.optStringOrEmpty("name").orEmpty()
        if (n.isNotBlank()) out.add(n)
    }
    return out
}

/** 纯函数：按字符预算裁剪历史（从最近往前累加，超出即丢最旧，至少保留最后 1 条）。 */
internal fun trimHistoryForBudget(hist: List<Turn>, maxChars: Int = 120_000): List<Turn> {
    if (hist.isEmpty()) return hist
    var total = 0
    var start = hist.size
    for (i in hist.indices.reversed()) {
        val len = hist[i].text.length
        if (start < hist.size && total + len > maxChars) break
        total += len
        start = i
    }
    return hist.subList(start, hist.size)
}

/** 纯函数：把非正常 finishReason 映射成提示文案（null 表示正常结束）。 */
internal fun finishReasonHint(reason: String): String? = when (reason.trim().lowercase()) {
    "length", "max_tokens", "max_output_tokens" -> "输出被截断"
    "safety", "content_filter", "recitation", "blocklist", "prohibited_content" -> "内容被安全策略拦截"
    else -> null
}

/** 超阈值（85%）自动压缩：仅在 OpenAI Chat 协议、当前会话、空闲且对话足够长时触发一次。
 *  压缩本身走 summarizeWithOpenAi 非流式请求，不经过主循环，因此不会递归触发。 */
private fun AgySession.maybeAutoCompactContext(sessionId: String) {
    if (sessionId != currentId) return
    if (Backends.activeId(context) != Backends.OPENAI_ID) return
    if (runs.containsKey(sessionId) || !waiting[sessionId].isNullOrEmpty()) return
    if (contextLimit <= 0 || contextUsed.toLong() * 100 <= contextLimit.toLong() * 85) return
    if (turns.size <= 12) return
    val cfg = runCatching { Backends.openAiConfig(context) }.getOrNull() ?: return
    if (!cfg.configured || cfg.protocol != ProviderProtocol.OpenAiChat) return
    compactContext { msg -> android.util.Log.i("OpenAiCompat", "auto compact: $msg") }
}

internal fun AgySession.runOpenAiCompat(session: Session, prompt: String, imageFiles: List<Pair<String, String>>) {
    val cfg = Backends.openAiConfig(context)
    if (!cfg.configured) {
        fail(session, "OpenAI 兼容后端未配置：请在 设置 → AI 后端 填写 Base URL、API Key、模型名")
        return
    }
    if (cfg.protocol != ProviderProtocol.OpenAiChat) {
        runProtocolCompat(session, prompt, imageFiles, cfg)
        return
    }
    val visionOk = "vision" in ProviderStore.modelCapabilities(cfg.model)
    val effPrompt = if (!visionOk && imageFiles.isNotEmpty()) {
        prompt + "\n\n[提示：当前模型可能不支持图片输入，已跳过 ${imageFiles.size} 张图片]"
    } else prompt
    val effImages = if (visionOk) imageFiles else emptyList()
    val ctx = runs[session.id] ?: return
    ctx.backendId = Backends.OPENAI_ID
    ctx.promptSent = true

    // 历史在主线程拷贝（Compose 状态），去掉尾部「刚加的用户气泡 + 正在跑的 Agent 占位」。
    val latch = CountDownLatch(1)
    val snapshotRef = java.util.concurrent.atomic.AtomicReference<List<Turn>>(emptyList())
    main.post {
        snapshotRef.set(if (session.id == currentId) turns.toList() else session.turns.toList())
        latch.countDown()
    }
    if (!latch.await(2, TimeUnit.SECONDS)) {
        fail(session, "读取会话历史超时，请重试")
        return
    }
    val snapshot = snapshotRef.get()
    val rawHist = snapshot.dropLast(1).let { if (it.lastOrNull()?.role == Role.User) it.dropLast(1) else it }
    val hist = trimHistoryForBudget(rawHist)
    val imgBytesCache = HashMap<String, ByteArray?>()
    fun cachedImageBytes(p: String): ByteArray? {
        if (imgBytesCache.containsKey(p)) return imgBytesCache[p]
        val bytes = runCatching { File(p).readBytes() }.getOrNull()
        imgBytesCache[p] = bytes
        return bytes
    }
    val parentHist = hist.filter { it.text.isNotBlank() }.map {
        (if (it.role == Role.User) "user" else "assistant") to it.text
    }

    // 历史消息（不含本轮用户输入）：规划阶段与执行阶段共用
    val histMsgs = JSONArray()
    // 历史图片保留（开关默认关）：只把最近 2 条带图的用户消息按多模态格式重发
    val keepIds = if (keepRecentImagesEnabled(context)) {
        hist.filter { it.role == Role.User && it.imagePaths.isNotEmpty() }.takeLast(2).map { it.id }.toHashSet()
    } else {
        emptySet<String>()
    }
    val toolStart = toolTurnStartIndex(hist)
    val includeCrossMeta = shouldAttachCrossBackendMeta(hist, Backends.OPENAI_ID)
    for ((idx, t) in hist.withIndex()) {
        val contentText = historyTurnText(t, includeTools = idx >= toolStart, includeMeta = includeCrossMeta)
        if (contentText.isBlank()) continue
        val roleName = if (t.role == Role.User) "user" else "assistant"
        val imgs = if (t.id in keepIds) {
            t.imagePaths.mapNotNull { p ->
                if (!File(p).isFile) null else cachedImageBytes(p)?.let { it to mimeTypeForImagePath(p) }
            }
        } else {
            emptyList()
        }
        if (imgs.isEmpty()) {
            histMsgs.put(JSONObject().put("role", roleName).put("content", contentText))
        } else {
            val parts = JSONArray()
            parts.put(JSONObject().put("type", "text").put("text", contentText))
            for ((bytes, mime) in imgs) {
                parts.put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:$mime;base64," + encodeBase64NoWrap(bytes))),
                )
            }
            histMsgs.put(JSONObject().put("role", roleName).put("content", parts))
        }
    }
    fun chatUserMessage(text: String): JSONObject {
        val lastUser = JSONObject().put("role", "user")
        if (effImages.isEmpty()) {
            lastUser.put("content", text)
        } else {
            val parts = JSONArray()
            parts.put(JSONObject().put("type", "text").put("text", text))
            for ((path, mime) in effImages) {
                if (!File(path).exists()) continue
                val bytes = cachedImageBytes(path) ?: continue
                val b64 = encodeBase64NoWrap(bytes)
                parts.put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")),
                )
            }
            lastUser.put("content", parts)
        }
        return lastUser
    }
    val messages = JSONArray()
    for (i in 0 until histMsgs.length()) messages.put(histMsgs.opt(i))
    messages.put(chatUserMessage(effPrompt))

    // 工作模式 / 双阶段编排
    val subSettings = SubagentConfig.load(context)
    val workMode = WorkPrefs.mode(context)
    val orchOn = WorkPrefs.orchestrator(context) && workMode != WorkMode.Chat
    val chatTools = filterToolsForWorkMode(filterSubagentTool(OPENAI_TOOLS_JSON, subSettings.enabled), workMode)

    var conn: HttpURLConnection? = null
    var cancelled = false
    val t0 = System.currentTimeMillis()
    var firstThoughtAt = -1L
    var firstContentAt = -1L
    var lastChunkAt = t0
    var thoughtChunks = 0
    var contentChunks = 0
    var promptTokens = 0
    var completionTokens = 0
    var totalTokens = 0
    var lastFinishReason = ""
    try {
        var plan = ""
        if (orchOn) {
            // 规划阶段：独立「规划阶段」折叠卡（不混入主模型的深度思考思维链）
            val planCardId = "oa-plan-${compatToolSeq.incrementAndGet()}"
            val planNotes = StringBuilder()
            val planReasoning = StringBuilder()
            var lastPlanPushAt = 0L
            fun pushPlanCard(detail: String, output: String, done: Boolean, failed: Boolean) {
                enqueueToolUpdate(session.id, ctx, planCardId, "planner", detail, output, done, failed, null, null)
            }
            pushPlanCard("只读调研 · 制定计划", "", false, false)
            val plannerToolList = plannerTools(filterSubagentTool(OPENAI_TOOLS_JSON, subSettings.enabled))
            val planMsgs = JSONArray()
            for (i in 0 until histMsgs.length()) planMsgs.put(histMsgs.opt(i))
            planMsgs.put(chatUserMessage(effPrompt + PLANNING_INSTRUCTION))
            val maxPlanRounds = minOf(6, subSettings.orchestratorCycles.coerceIn(1, 20))
            var pr = 0
            while (pr < maxPlanRounds) {
                if (ctx.cancelRequested) {
                    cancelled = true
                    break
                }
                pr++
                pushPlanCard("只读调研 · 第 $pr 轮", planNotes.toString().trim(), false, false)
                val planBody = JSONObject()
                    .put("model", cfg.model)
                    .put("stream", true)
                    .put("messages", planMsgs)
                    .put("tools", plannerToolList)
                    .put("tool_choice", "auto")
                    .put("stream_options", JSONObject().put("include_usage", true))
                applyBackendParams(planBody, ProviderProtocol.OpenAiChat, cfg)
                val pc = postProtoWithRetry(
                    ctx,
                    openAiEndpoint(cfg.baseUrl),
                    planBody.toString(),
                    { openAiChatHeaders(it, cfg.apiKey) },
                    { conn = it },
                )
                val pcode = pc.responseCode
                if (pcode !in 200..299) {
                    val err = runCatching {
                        (pc.errorStream ?: pc.inputStream).bufferedReader().use { it.readText() }
                    }.getOrDefault("")
                    runCatching { pc.disconnect() }
                    val errText = runCatching {
                        val o = JSONObject(err)
                        val e = o.optJSONObject("error")
                        e?.optStringOrEmpty("message").orEmpty().ifEmpty { o.optStringOrEmpty("message") }
                    }.getOrNull().orEmpty().ifEmpty { err.trim() }
                    pushPlanCard("规划失败 · HTTP $pcode", errText.take(400), true, true)
                    // fail() 已统一处理 runs.remove/save/turn 失败态，这里直接返回不再走正常收尾
                    fail(session, "OpenAI 接口失败：HTTP $pcode ${errText.take(200)}")
                    return
                }
                val pToolAcc = sortedMapOf<Int, OpenAiToolAcc>()
                val roundText = StringBuilder()
                val pRoundReasoning = StringBuilder()
                val reader = pc.inputStream.bufferedReader()
                try {
                    while (true) {
                        if (ctx.cancelRequested) {
                            cancelled = true
                            break
                        }
                        val line = reader.readLine() ?: break
                        val d = parseOpenAiSseLine(line) ?: continue
                        if (d.errorMessage.isNotEmpty()) {
                            fail(session, "服务端错误：" + d.errorMessage.take(300))
                            return
                        }
                        if (d.promptTokens > 0) promptTokens = d.promptTokens
                        if (d.completionTokens > 0) completionTokens = d.completionTokens
                        if (d.totalTokens > 0) totalTokens = d.totalTokens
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
                            roundText.append(d.content)
                            planNotes.append(d.content)
                            appended = true
                        }
                        if (d.reasoning.isNotEmpty()) {
                            pRoundReasoning.append(d.reasoning)
                            planReasoning.append(d.reasoning)
                            appended = true
                        }
                        if (appended && now - lastPlanPushAt >= 180L) {
                            lastPlanPushAt = now
                            val liveOut = buildString {
                                if (planNotes.isNotBlank()) append(planNotes.toString().trim())
                                else if (planReasoning.isNotBlank()) append(planReasoning.toString().trim())
                            }
                            pushPlanCard("只读调研 · 第 $pr 轮", liveOut, false, false)
                        }
                        for (tc in d.toolCalls) {
                            val acc = pToolAcc.getOrPut(tc.index) { OpenAiToolAcc() }
                            if (tc.id.isNotEmpty()) acc.id = tc.id
                            if (tc.name.isNotEmpty() && acc.name.isEmpty()) acc.name.append(tc.name)
                            if (tc.argumentsChunk.isNotEmpty()) acc.args.append(tc.argumentsChunk)
                            appended = true
                        }
                        if (appended) scheduleStreamFlush(session.id, ctx)
                    }
                } finally {
                    runCatching { reader.close() }
                    runCatching { pc.disconnect() }
                    if (ctx.activeConn === pc) ctx.activeConn = null
                    conn = null
                }
                if (ctx.cancelRequested) {
                    cancelled = true
                    break
                }
                val calls = pToolAcc.values.filter { it.name.isNotBlank() }
                val handoff = calls.firstOrNull { it.name.toString() == HANDOFF_TOOL_NAME }
                if (handoff != null) {
                    val parsedPlan = parseHandoffPlan(handoff.args.toString())
                    if (parsedPlan.isNotBlank()) {
                        plan = parsedPlan
                        break
                    }
                    // plan 为空：回填参数错误并继续规划（最多 maxPlanRounds 轮）
                    val toolCallsArr = JSONArray()
                    val prepared = calls.mapIndexed { i, acc ->
                        val id = acc.id.ifBlank { "call_plan_${pr}_$i" }
                        val name = acc.name.toString()
                        val args = acc.args.toString().ifBlank { "{}" }
                        toolCallsArr.put(
                            JSONObject().put("id", id).put("type", "function")
                                .put("function", JSONObject().put("name", name).put("arguments", args)),
                        )
                        Triple(id, name, args)
                    }
                    planMsgs.put(JSONObject().put("role", "assistant").put("content", "").put("tool_calls", toolCallsArr))
                    for ((id, name, _) in prepared) {
                        val out = if (name == HANDOFF_TOOL_NAME) {
                            "[ARG] plan 为空，请调用 handoff_to_executor 并在 plan 字段填写执行计划"
                        } else {
                            "[已忽略：仅规划阶段使用 handoff_to_executor]"
                        }
                        planMsgs.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out))
                    }
                    scheduleStreamFlush(session.id, ctx)
                    continue
                }
                if (calls.isEmpty()) {
                    // 模型没调工具直接结束：把本轮正文当计划
                    plan = roundText.toString().trim()
                    break
                }
                val toolCallsArr = JSONArray()
                val prepared = calls.mapIndexed { i, acc ->
                    val id = acc.id.ifBlank { "call_plan_${pr}_$i" }
                    val name = acc.name.toString()
                    val args = acc.args.toString().ifBlank { "{}" }
                    toolCallsArr.put(
                        JSONObject().put("id", id).put("type", "function")
                            .put("function", JSONObject().put("name", name).put("arguments", args)),
                    )
                    Triple(id, name, args)
                }
                val planAssistant = JSONObject().put("role", "assistant").put("content", "").put("tool_calls", toolCallsArr)
                if (shouldReplayReasoning(cfg.model, pRoundReasoning.toString())) {
                    planAssistant.put("reasoning_content", pRoundReasoning.toString())
                }
                planMsgs.put(planAssistant)
                val planOutputs = executeToolBatch(session.id, ctx, cfg, parentHist, prepared, READONLY_PLANNER_TOOLS + HANDOFF_TOOL_NAME)
                for ((id, _, out) in planOutputs) {
                    planMsgs.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out))
                }
                for ((_, _, out) in planOutputs) {
                    val path = toolImagePath(out) ?: continue
                    val img = readImageFile(path) ?: continue
                    val b64 = encodeBase64NoWrap(img.first)
                    val parts = JSONArray()
                    parts.put(JSONObject().put("type", "text").put("text", "[工具返回的图片] $path"))
                    parts.put(
                        JSONObject().put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:${img.second};base64,$b64")),
                    )
                    planMsgs.put(JSONObject().put("role", "user").put("content", parts))
                }
                scheduleStreamFlush(session.id, ctx)
            }
            val finalPlanOut = when {
                cancelled || ctx.cancelRequested -> "[CANCELLED] 已停止规划"
                plan.isNotBlank() -> buildString {
                    append("[执行计划]\n").append(plan)
                    val notes = planReasoning.toString().trim()
                    if (notes.isNotEmpty() && !plan.contains(notes.take(30))) {
                        append("\n\n[规划思考]\n").append(notes.take(1500))
                    }
                }
                else -> "规划阶段达到轮数上限（$maxPlanRounds 轮），未收到执行计划，直接进入执行。"
            }
            val finalPlanDetail = when {
                cancelled || ctx.cancelRequested -> "规划已停止"
                plan.isNotBlank() -> "规划完成 · $pr 轮"
                else -> "未产出计划 · 直接执行"
            }
            pushPlanCard(finalPlanDetail, finalPlanOut, true, cancelled || ctx.cancelRequested)
            if (!cancelled && !ctx.cancelRequested && plan.isNotBlank()) {
                // 把执行计划附在本轮用户输入末尾（重建最后一条 user，保留图片）
                messages.remove(messages.length() - 1)
                messages.put(chatUserMessage(effPrompt + "\n\n[执行计划]\n" + plan))
            }
        }
        var round = 0
        val maxRounds = if (orchOn) subSettings.orchestratorRounds.coerceIn(5, 60) else 5
        while (round < maxRounds) {
            if (ctx.cancelRequested) {
                cancelled = true
                break
            }
            round++
            val bodyObj = JSONObject()
                .put("model", cfg.model)
                .put("stream", true)
                .put("messages", messages)
                .put("stream_options", JSONObject().put("include_usage", true))
            if (chatTools.length() > 0) {
                bodyObj.put("tools", chatTools).put("tool_choice", "auto")
            }
            applyBackendParams(bodyObj, ProviderProtocol.OpenAiChat, cfg)
            val body = bodyObj.toString()

            val c = postProtoWithRetry(
                ctx,
                openAiEndpoint(cfg.baseUrl),
                body,
                { openAiChatHeaders(it, cfg.apiKey) },
                { conn = it },
            )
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
                // fail() 已统一处理 runs.remove/save/turn 失败态，这里直接返回不再走正常收尾
                fail(session, "OpenAI 接口失败：HTTP $code ${errText.take(200)}")
                return
            }
            val toolAcc = sortedMapOf<Int, OpenAiToolAcc>()
            var finishReason = ""
            val roundReasoning = StringBuilder()
            val reader = c.inputStream.bufferedReader()
            try {
                while (true) {
                    if (ctx.cancelRequested) {
                        cancelled = true
                        break
                    }
                    val line = reader.readLine() ?: break
                    val d = parseOpenAiSseLine(line) ?: continue
                    if (d.errorMessage.isNotEmpty()) {
                        fail(session, "服务端错误：" + d.errorMessage.take(300))
                        return
                    }
                    if (d.promptTokens > 0) promptTokens = d.promptTokens
                    if (d.completionTokens > 0) completionTokens = d.completionTokens
                    if (d.totalTokens > 0) totalTokens = d.totalTokens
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
                        synchronized(ctx) {
                            ctx.acc.append(d.content)
                            appendTextBlock(ctx.blocks, d.content)
                        }
                        appended = true
                    }
                    if (d.reasoning.isNotEmpty()) {
                        roundReasoning.append(d.reasoning)
                        synchronized(ctx) { ctx.thoughtAcc.append(d.reasoning) }
                        appended = true
                    }
                    for (tc in d.toolCalls) {
                        val acc = toolAcc.getOrPut(tc.index) { OpenAiToolAcc() }
                        if (tc.id.isNotEmpty()) acc.id = tc.id
                        if (tc.name.isNotEmpty() && acc.name.isEmpty()) acc.name.append(tc.name)
                        if (tc.argumentsChunk.isNotEmpty()) acc.args.append(tc.argumentsChunk)
                        appended = true
                    }
                    if (appended) scheduleStreamFlush(session.id, ctx)
                }
            } finally {
                runCatching { reader.close() }
                runCatching { c.disconnect() }
                if (ctx.activeConn === c) ctx.activeConn = null
                conn = null
            }
            if (ctx.cancelRequested) {
                cancelled = true
                break
            }
            if (finishReason.isNotEmpty()) lastFinishReason = finishReason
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
            val roundAssistant = JSONObject().put("role", "assistant").put("content", "").put("tool_calls", toolCallsArr)
            if (shouldReplayReasoning(cfg.model, roundReasoning.toString())) {
                roundAssistant.put("reasoning_content", roundReasoning.toString())
            }
            messages.put(roundAssistant)
            val chatOutputs = executeToolBatch(session.id, ctx, cfg, parentHist, prepared, toolNamesOf(chatTools))
            for ((id, _, out) in chatOutputs) {
                messages.put(
                    JSONObject().put("role", "tool").put("tool_call_id", id).put("content", out),
                )
            }
            // read_image 回传：Chat 的 tool 消息不能带图，追加一条 user 图片消息（多模态）
            for ((_, _, out) in chatOutputs) {
                val path = toolImagePath(out) ?: continue
                val img = readImageFile(path) ?: continue
                val b64 = encodeBase64NoWrap(img.first)
                val parts = JSONArray()
                parts.put(JSONObject().put("type", "text").put("text", "[工具返回的图片] $path"))
                parts.put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:${img.second};base64,$b64")),
                )
                messages.put(JSONObject().put("role", "user").put("content", parts))
            }
            scheduleStreamFlush(session.id, ctx)
            android.util.Log.i("OpenAiCompat", "round $round tool calls=${prepared.size} finish=$finishReason")
        }
        if (ctx.cancelRequested) cancelled = true
    } catch (t: Throwable) {
        if (ctx.cancelRequested) {
            cancelled = true
        } else {
            val partial = synchronized(ctx) { ctx.acc.toString() }
            val base = "OpenAI 兼容请求失败：${t.message ?: t.javaClass.simpleName}"
            fail(session, if (partial.isNotEmpty()) "$base（已收到 ${partial.length} 字部分内容）" else base)
            return
        }
    } finally {
        val curConn = conn
        runCatching { curConn?.disconnect() }
        if (curConn != null && ctx.activeConn === curConn) ctx.activeConn = null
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
    val finishHint = if (wasCancelled) null else finishReasonHint(lastFinishReason)
    if (finishHint != null) synchronized(ctx) { ctx.thoughtAcc.append("\n[模型$finishHint]") }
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
        val thought = ctx.thoughtAcc.toString()
        val usageTotal = if (totalTokens > 0) totalTokens else promptTokens + completionTokens
        val estimatedPrompt = estimateTokens(effPrompt)
        val estimatedCompletion = estimateTokens(text) + estimateTokens(thought)
        val finalTokens = if (usageTotal > 0) usageTotal else estimatedPrompt + estimatedCompletion
        val recordedPromptTokens = if (promptTokens > 0) promptTokens else if (usageTotal == 0) estimatedPrompt else 0
        val recordedCompletionTokens = if (completionTokens > 0) completionTokens else if (usageTotal == 0) estimatedCompletion else 0
        runCatching {
            UsageStats.record(
                context,
                UsageRecord(
                    ts = System.currentTimeMillis(),
                    backendId = Backends.activeId(context),
                    backendLabel = Backends.active(context).label,
                    model = cfg.model,
                    elapsedMs = System.currentTimeMillis() - t0,
                    promptChars = effPrompt.length,
                    replyChars = text.length,
                    promptTokens = recordedPromptTokens,
                    completionTokens = recordedCompletionTokens,
                    totalTokens = finalTokens,
                ),
            )
        }
        if (finalTokens > 0) {
            sessionOf(session.id)?.contextUsed = finalTokens
            if (session.id == currentId) contextUsed = finalTokens
        }
        getTurn(session.id, ctx.index)?.let { old ->
            setTurn(
                session.id, ctx.index, old.copy(
                    text = clampStreamText(text),
                    thoughtText = clampStreamText(ctx.thoughtAcc.toString().trim()),
                    meta = if (wasCancelled) "openai · 已停止" else if (finishHint == "输出被截断") "openai · 完成（输出被截断）" else "openai · 完成",
                    status = if (wasCancelled) RunStatus.CANCELLED else RunStatus.FINISHED,
                    snapshotRef = ctx.snapshotRef,
                    snapshotHost = ctx.snapshotHost,
                    backendId = Backends.OPENAI_ID,
                ),
            )
            if (old.id.isNotBlank()) {
                sessionOf(session.id)?.let { s ->
                    s.backendCursor = s.backendCursor + (Backends.OPENAI_ID to old.id)
                }
            }
        }
        save()
        if (!wasCancelled) maybeAutoCompactContext(session.id)
        pumpWaiting(session.id)
        if (!wasCancelled && text.isNotBlank()) {
            RunService.notifyDone(context, "agy 回复好了", text.take(120), session.id)
        }
    }
}

private data class ProtoRoundResult(
    val prepared: List<Triple<String, String, String>>,
    val finishReason: String,
    val thinkingText: String = "",
    val thinkingSignature: String = "",
    val callSignatures: List<String> = emptyList(),
)

private fun appendProtoImages(
    target: JSONArray,
    imageFiles: List<Pair<String, String>>,
    style: String,
    cache: MutableMap<String, ByteArray?>? = null,
) {
    for ((path, mime) in imageFiles) {
        val bytes = if (cache != null) {
            if (cache.containsKey(path)) cache[path]
            else runCatching { File(path).readBytes() }.getOrNull().also { cache[path] = it }
        } else {
            val f = File(path)
            if (!f.exists()) continue
            runCatching { f.readBytes() }.getOrNull()
        } ?: continue
        val b64 = encodeBase64NoWrap(bytes)
        when (style) {
            "responses" -> target.put(
                JSONObject().put("type", "input_image").put("image_url", "data:$mime;base64,$b64"),
            )
            "anthropic" -> target.put(
                JSONObject().put("type", "image")
                    .put(
                        "source",
                        JSONObject().put("type", "base64").put("media_type", mime).put("data", b64),
                    ),
            )
            "gemini" -> target.put(
                JSONObject().put("inlineData", JSONObject().put("mimeType", mime).put("data", b64)),
            )
        }
    }
}

internal fun AgySession.runProtocolCompat(
    session: Session,
    prompt: String,
    imageFiles: List<Pair<String, String>>,
    cfg: OpenAiConfig,
) {
    val ctx = runs[session.id] ?: return
    ctx.backendId = Backends.OPENAI_ID
    ctx.promptSent = true
    val protocol = cfg.protocol
    val visionOk = "vision" in ProviderStore.modelCapabilities(cfg.model)
    val effPrompt = if (!visionOk && imageFiles.isNotEmpty()) {
        prompt + "\n\n[提示：当前模型可能不支持图片输入，已跳过 ${imageFiles.size} 张图片]"
    } else prompt
    val effImages = if (visionOk) imageFiles else emptyList()
    val latch = CountDownLatch(1)
    val snapshotRef = java.util.concurrent.atomic.AtomicReference<List<Turn>>(emptyList())
    main.post {
        snapshotRef.set(if (session.id == currentId) turns.toList() else session.turns.toList())
        latch.countDown()
    }
    if (!latch.await(2, TimeUnit.SECONDS)) {
        fail(session, "读取会话历史超时，请重试")
        return
    }
    val snapshot = snapshotRef.get()
    val rawHist = snapshot.dropLast(1).let { if (it.lastOrNull()?.role == Role.User) it.dropLast(1) else it }
    val hist = trimHistoryForBudget(rawHist)
    val imgBytesCache = HashMap<String, ByteArray?>()
    fun cachedImageBytes(p: String): ByteArray? {
        if (imgBytesCache.containsKey(p)) return imgBytesCache[p]
        val bytes = runCatching { File(p).readBytes() }.getOrNull()
        imgBytesCache[p] = bytes
        return bytes
    }
    val parentHist = hist.filter { it.text.isNotBlank() }.map {
        (if (it.role == Role.User) "user" else "assistant") to it.text
    }

    // 历史图片保留（开关默认关）：最近 2 条带图的用户消息随协议重发
    val keepIds = if (keepRecentImagesEnabled(context)) {
        hist.filter { it.role == Role.User && it.imagePaths.isNotEmpty() }.takeLast(2).map { it.id }.toHashSet()
    } else {
        emptySet<String>()
    }
    val toolStart = toolTurnStartIndex(hist)
    val includeCrossMeta = shouldAttachCrossBackendMeta(hist, Backends.OPENAI_ID)
    fun histImagePairs(t: Turn): List<Pair<String, String>> =
        if (t.role == Role.User && t.id in keepIds) t.imagePaths.map { it to mimeTypeForImagePath(it) } else emptyList()

    // 按协议构造「历史 + 本轮用户输入」的请求负载（规划阶段与执行阶段各建一份）
    fun buildPayload(text: String): JSONArray {
        val arr = JSONArray()
        when (protocol) {
            ProviderProtocol.OpenAiResponses -> {
                for ((idx, t) in hist.withIndex()) {
                    val txt = historyTurnText(t, includeTools = idx >= toolStart, includeMeta = includeCrossMeta)
                    if (txt.isBlank()) continue
                    val role = if (t.role == Role.User) "user" else "assistant"
                    val type = if (t.role == Role.User) "input_text" else "output_text"
                    val content = JSONArray().put(JSONObject().put("type", type).put("text", txt))
                    appendProtoImages(content, histImagePairs(t), "responses", imgBytesCache)
                    arr.put(JSONObject().put("role", role).put("content", content))
                }
                val content = JSONArray().put(JSONObject().put("type", "input_text").put("text", text))
                appendProtoImages(content, effImages, "responses", imgBytesCache)
                arr.put(JSONObject().put("role", "user").put("content", content))
            }
            ProviderProtocol.AnthropicMessages -> {
                for ((idx, t) in hist.withIndex()) {
                    val txt = historyTurnText(t, includeTools = idx >= toolStart, includeMeta = includeCrossMeta)
                    if (txt.isBlank()) continue
                    val content = JSONArray().put(JSONObject().put("type", "text").put("text", txt))
                    appendProtoImages(content, histImagePairs(t), "anthropic", imgBytesCache)
                    arr.put(
                        JSONObject().put("role", if (t.role == Role.User) "user" else "assistant")
                            .put("content", content),
                    )
                }
                val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
                appendProtoImages(content, effImages, "anthropic", imgBytesCache)
                arr.put(JSONObject().put("role", "user").put("content", content))
            }
            ProviderProtocol.Gemini -> {
                for ((idx, t) in hist.withIndex()) {
                    val txt = historyTurnText(t, includeTools = idx >= toolStart, includeMeta = includeCrossMeta)
                    if (txt.isBlank()) continue
                    val parts = JSONArray().put(JSONObject().put("text", txt))
                    appendProtoImages(parts, histImagePairs(t), "gemini", imgBytesCache)
                    arr.put(
                        JSONObject().put("role", if (t.role == Role.User) "user" else "model")
                            .put("parts", parts),
                    )
                }
                val parts = JSONArray().put(JSONObject().put("text", text))
                appendProtoImages(parts, effImages, "gemini", imgBytesCache)
                arr.put(JSONObject().put("role", "user").put("parts", parts))
            }
            else -> {}
        }
        return arr
    }

    var payload = buildPayload(effPrompt)

    // 工作模式 / 双阶段编排
    val subSettings = SubagentConfig.load(context)
    val thinking = subSettings.thinking
    val workMode = WorkPrefs.mode(context)
    val orchOn = WorkPrefs.orchestrator(context) && workMode != WorkMode.Chat
    val chatTools = filterToolsForWorkMode(filterSubagentTool(OPENAI_TOOLS_JSON, subSettings.enabled), workMode)
    val toolsProto = if (chatTools.length() > 0) protoToolsJson(protocol, subSettings.enabled, chatTools) else JSONArray()
    val plannerProto = protoToolsJson(
        protocol,
        true,
        plannerTools(filterSubagentTool(OPENAI_TOOLS_JSON, subSettings.enabled)),
    )

    var conn: HttpURLConnection? = null
    var cancelled = false
    val t0 = System.currentTimeMillis()
    var firstThoughtAt = -1L
    var firstContentAt = -1L
    var lastChunkAt = t0
    var thoughtChunks = 0
    var contentChunks = 0
    var promptTokens = 0
    var completionTokens = 0
    var totalTokens = 0
    var failed = false
    var lastFinishReason = ""

    // 发一次请求 + 读 SSE 并收集 toolCalls；返回 null 表示已取消 / 出错（fail 已处理）
    fun protoRound(
        pl: JSONArray,
        toolsArr: JSONArray,
        roundNo: Int,
        onContent: (String) -> Unit,
        onReasoning: (String) -> Unit,
    ): ProtoRoundResult? {
        val body = JSONObject()
        when (protocol) {
            ProviderProtocol.OpenAiResponses -> {
                body
                    .put("model", cfg.model)
                    .put("stream", true)
                    .put("input", pl)
                    .put("store", false)
                if (responsesIncludeReasoning(cfg.model)) {
                    body.put("include", JSONArray().put("reasoning.encrypted_content"))
                }
            }
            ProviderProtocol.AnthropicMessages -> {
                val baseMax = if (cfg.maxTokens > 0) cfg.maxTokens else 8192
                body
                    .put("model", cfg.model)
                    .put("max_tokens", baseMax)
                    .put("stream", true)
                    .put("messages", pl)
                if (thinking != "auto") {
                    val budget = when (thinking) { "low" -> 1024; "medium" -> 4096; else -> 8192 }
                    body.put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", budget))
                    body.put("max_tokens", maxOf(baseMax, budget + 4096))
                }
            }
            ProviderProtocol.Gemini -> {
                val baseMax = if (cfg.maxTokens > 0) cfg.maxTokens else 8192
                body
                    .put("contents", pl)
                    .put("generationConfig", JSONObject().put("maxOutputTokens", baseMax))
            }
            else -> return null
        }
        if (toolsArr.length() > 0) {
            body.put("tools", toolsArr)
            if (protocol == ProviderProtocol.OpenAiResponses) body.put("tool_choice", "auto")
            if (protocol == ProviderProtocol.Gemini) {
                body.put(
                    "toolConfig",
                    JSONObject().put("functionCallingConfig", JSONObject().put("mode", "AUTO")),
                )
            }
        }
        applyBackendParams(body, protocol, cfg, protocol == ProviderProtocol.AnthropicMessages && thinking != "auto")
        val c = postProtoWithRetry(
            ctx,
            protoEndpoint(cfg.baseUrl, protocol, cfg.model),
            body.toString(),
            { applyProtoHeaders(it, cfg.apiKey, protocol) },
            { conn = it },
        )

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
            failed = true
            // fail() 已统一处理 runs.remove/save/turn 失败态，这里直接返回不再走正常收尾
            fail(session, "${protocol.label} 接口失败：HTTP $code ${errText.take(200)}")
            return null
        }
        val toolAcc = sortedMapOf<Int, OpenAiToolAcc>()
        var finishReason = ""
        val roundThinking = StringBuilder()
        val roundThinkingSig = StringBuilder()
        var geminiCallSeq = 0
        var pendingToolSig = ""
        val reader = c.inputStream.bufferedReader()
        try {
            while (true) {
                if (ctx.cancelRequested) {
                    cancelled = true
                    break
                }
                val line = reader.readLine() ?: break
                val d = when (protocol) {
                    ProviderProtocol.OpenAiResponses -> parseResponsesSseLine(line)
                    ProviderProtocol.AnthropicMessages -> parseAnthropicSseLine(line)
                    ProviderProtocol.Gemini -> parseGeminiSseLine(line, geminiCallSeq).also { delta ->
                        if (delta != null) geminiCallSeq += delta.toolCalls.size
                    }
                    else -> null
                } ?: continue
                if (d.errorMessage.isNotEmpty()) {
                    failed = true
                    fail(session, d.errorMessage.take(300))
                    return null
                }
                if (d.promptTokens > 0) promptTokens = d.promptTokens
                if (d.completionTokens > 0) completionTokens = d.completionTokens
                if (d.totalTokens > 0) totalTokens = d.totalTokens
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
                    onContent(d.content)
                    appended = true
                }
                if (d.reasoning.isNotEmpty()) {
                    roundThinking.append(d.reasoning)
                    onReasoning(d.reasoning)
                    appended = true
                }
                if (d.thinkingSignature.isNotEmpty()) {
                    roundThinkingSig.append(d.thinkingSignature)
                    if (protocol == ProviderProtocol.Gemini) pendingToolSig = d.thinkingSignature
                }
                for (tc in d.toolCalls) {
                    val acc = toolAcc.getOrPut(tc.index) { OpenAiToolAcc() }
                    if (tc.id.isNotEmpty()) acc.id = tc.id
                    if (tc.name.isNotEmpty() && acc.name.isEmpty()) acc.name.append(tc.name)
                    if (tc.argsChunk.isNotEmpty()) acc.args.append(tc.argsChunk)
                    when {
                        tc.thoughtSignature.isNotEmpty() -> acc.sig = tc.thoughtSignature
                        protocol == ProviderProtocol.Gemini && pendingToolSig.isNotEmpty() && acc.sig.isEmpty() -> {
                            acc.sig = pendingToolSig
                            pendingToolSig = ""
                        }
                    }
                    appended = true
                }
                if (appended) scheduleStreamFlush(session.id, ctx)
            }
        } finally {
            runCatching { reader.close() }
            runCatching { c.disconnect() }
            if (ctx.activeConn === c) ctx.activeConn = null
            conn = null
        }
        if (ctx.cancelRequested) {
            cancelled = true
            return null
        }
        val calls = toolAcc.values.filter { it.name.isNotBlank() }
        val prepared = calls.mapIndexed { i, acc ->
            val id = acc.id.ifBlank { "call_${roundNo}_$i" }
            val name = acc.name.toString()
            val args = acc.args.toString().ifBlank { "{}" }
            Triple(id, name, args)
        }
        return ProtoRoundResult(
            prepared = prepared,
            finishReason = finishReason,
            thinkingText = roundThinking.toString(),
            thinkingSignature = roundThinkingSig.toString(),
            callSignatures = calls.map { it.sig },
        )
    }

    // 把本轮的 assistant 工具调用追加到协议负载里
    fun appendAssistantCalls(
        pl: JSONArray,
        prepared: List<Triple<String, String, String>>,
        roundText: String,
        thinkingText: String = "",
        thinkingSig: String = "",
        signatures: List<String> = emptyList(),
    ) {
        when (protocol) {
            ProviderProtocol.OpenAiResponses -> {
                if (roundText.isNotBlank()) {
                    pl.put(
                        JSONObject().put("role", "assistant")
                            .put(
                                "content",
                                JSONArray().put(JSONObject().put("type", "output_text").put("text", roundText)),
                            ),
                    )
                }
                for ((id, name, args) in prepared) {
                    pl.put(
                        JSONObject().put("type", "function_call")
                            .put("call_id", id)
                            .put("name", name)
                            .put("arguments", args),
                    )
                }
            }
            ProviderProtocol.AnthropicMessages -> {
                val content = JSONArray()
                if (thinkingSig.isNotBlank()) {
                    content.put(
                        JSONObject().put("type", "thinking")
                            .put("thinking", thinkingText)
                            .put("signature", thinkingSig),
                    )
                }
                if (roundText.isNotBlank()) {
                    content.put(JSONObject().put("type", "text").put("text", roundText))
                }
                for ((id, name, args) in prepared) {
                    val inputObj = runCatching { JSONObject(args) }.getOrElse { JSONObject() }
                    content.put(
                        JSONObject().put("type", "tool_use")
                            .put("id", id)
                            .put("name", name)
                            .put("input", inputObj),
                    )
                }
                pl.put(JSONObject().put("role", "assistant").put("content", content))
            }
            ProviderProtocol.Gemini -> {
                val parts = JSONArray()
                if (roundText.isNotBlank()) parts.put(JSONObject().put("text", roundText))
                prepared.forEachIndexed { idx, (_, name, args) ->
                    val argsObj = runCatching { JSONObject(args) }.getOrElse { JSONObject() }
                    val part = JSONObject().put(
                        "functionCall",
                        JSONObject().put("name", name).put("args", argsObj),
                    )
                    val sig = signatures.getOrNull(idx).orEmpty()
                    if (sig.isNotBlank()) part.put("thoughtSignature", sig)
                    parts.put(part)
                }
                pl.put(JSONObject().put("role", "model").put("parts", parts))
            }
            else -> {}
        }
    }

    // 把工具结果（含 read_image 回传图片）追加到协议负载里
    fun appendToolOutputs(pl: JSONArray, outputs: List<Triple<String, String, String>>) {
        when (protocol) {
            ProviderProtocol.OpenAiResponses -> {
                for ((id, _, out) in outputs) {
                    pl.put(
                        JSONObject().put("type", "function_call_output")
                            .put("call_id", id)
                            .put("output", out),
                    )
                }
                for ((_, _, out) in outputs) {
                    val path = toolImagePath(out) ?: continue
                    val img = readImageFile(path) ?: continue
                    val b64 = encodeBase64NoWrap(img.first)
                    val content = JSONArray()
                    content.put(JSONObject().put("type", "input_text").put("text", "[工具返回的图片] $path"))
                    content.put(
                        JSONObject().put("type", "input_image")
                            .put("image_url", "data:${img.second};base64,$b64"),
                    )
                    pl.put(JSONObject().put("role", "user").put("content", content))
                }
            }
            ProviderProtocol.AnthropicMessages -> {
                val content = JSONArray()
                for ((id, _, out) in outputs) {
                    content.put(
                        JSONObject().put("type", "tool_result")
                            .put("tool_use_id", id)
                            .put("content", out),
                    )
                }
                pl.put(JSONObject().put("role", "user").put("content", content))
                for ((_, _, out) in outputs) {
                    val path = toolImagePath(out) ?: continue
                    val img = readImageFile(path) ?: continue
                    val b64 = encodeBase64NoWrap(img.first)
                    val imgContent = JSONArray()
                    imgContent.put(JSONObject().put("type", "text").put("text", "[工具返回的图片] $path"))
                    imgContent.put(
                        JSONObject().put("type", "image")
                            .put(
                                "source",
                                JSONObject().put("type", "base64")
                                    .put("media_type", img.second).put("data", b64),
                            ),
                    )
                    pl.put(JSONObject().put("role", "user").put("content", imgContent))
                }
            }
            ProviderProtocol.Gemini -> {
                val parts = JSONArray()
                for ((_, name, out) in outputs) {
                    parts.put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", name)
                                .put("response", JSONObject().put("output", out)),
                        ),
                    )
                }
                for ((_, _, out) in outputs) {
                    val path = toolImagePath(out) ?: continue
                    val img = readImageFile(path) ?: continue
                    val b64 = encodeBase64NoWrap(img.first)
                    parts.put(JSONObject().put("text", "[工具返回的图片] $path"))
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject().put("mimeType", img.second).put("data", b64),
                        ),
                    )
                }
                pl.put(JSONObject().put("role", "user").put("parts", parts))
            }
            else -> {}
        }
    }

    try {
        var plan = ""
        if (orchOn) {
            // 规划阶段：独立「规划阶段」折叠卡（不混入主模型的深度思考思维链）
            val planCardId = "oa-plan-${compatToolSeq.incrementAndGet()}"
            val planNotes = StringBuilder()
            val planReasoning = StringBuilder()
            var lastPlanPushAt = 0L
            fun pushPlanCard(detail: String, output: String, done: Boolean, failed: Boolean) {
                enqueueToolUpdate(session.id, ctx, planCardId, "planner", detail, output, done, failed, null, null)
            }
            pushPlanCard("只读调研 · 制定计划", "", false, false)
            val planPayload = buildPayload(effPrompt + PLANNING_INSTRUCTION)
            val maxPlanRounds = minOf(6, subSettings.orchestratorCycles.coerceIn(1, 20))
            var pr = 0
            while (pr < maxPlanRounds && !failed) {
                if (ctx.cancelRequested) {
                    cancelled = true
                    break
                }
                pr++
                pushPlanCard("只读调研 · 第 $pr 轮", planNotes.toString().trim(), false, false)
                val roundText = StringBuilder()
                val res = protoRound(
                    planPayload, plannerProto, pr,
                    onContent = { d ->
                        roundText.append(d)
                        planNotes.append(d)
                        val now = System.currentTimeMillis()
                        if (now - lastPlanPushAt >= 180L) {
                            lastPlanPushAt = now
                            pushPlanCard("只读调研 · 第 $pr 轮", planNotes.toString().trim(), false, false)
                        }
                    },
                    onReasoning = { r ->
                        planReasoning.append(r)
                        val now = System.currentTimeMillis()
                        if (planNotes.isEmpty() && now - lastPlanPushAt >= 180L) {
                            lastPlanPushAt = now
                            pushPlanCard("只读调研 · 第 $pr 轮", planReasoning.toString().trim(), false, false)
                        }
                    },
                ) ?: break
                val prepared = res.prepared
                val handoff = prepared.firstOrNull { it.second == HANDOFF_TOOL_NAME }
                if (handoff != null) {
                    val parsedPlan = parseHandoffPlan(handoff.third)
                    if (parsedPlan.isNotBlank()) {
                        plan = parsedPlan
                        break
                    }
                    appendAssistantCalls(
                        planPayload,
                        prepared,
                        roundText.toString(),
                        res.thinkingText,
                        res.thinkingSignature,
                        res.callSignatures,
                    )
                    val errOutputs = prepared.map { (id, name, _) ->
                        val out = if (name == HANDOFF_TOOL_NAME) {
                            "[ARG] plan 为空，请调用 handoff_to_executor 并在 plan 字段填写执行计划"
                        } else {
                            "[已忽略：仅规划阶段使用 handoff_to_executor]"
                        }
                        Triple(id, name, out)
                    }
                    appendToolOutputs(planPayload, errOutputs)
                    scheduleStreamFlush(session.id, ctx)
                    continue
                }
                if (prepared.isEmpty()) {
                    // 模型没调工具直接结束：把本轮正文当计划
                    plan = roundText.toString().trim()
                    break
                }
                appendAssistantCalls(
                    planPayload,
                    prepared,
                    roundText.toString(),
                    res.thinkingText,
                    res.thinkingSignature,
                    res.callSignatures,
                )
                val outputs = executeToolBatch(session.id, ctx, cfg, parentHist, prepared, READONLY_PLANNER_TOOLS + HANDOFF_TOOL_NAME)
                appendToolOutputs(planPayload, outputs)
                scheduleStreamFlush(session.id, ctx)
            }
            val finalPlanOut = when {
                cancelled || ctx.cancelRequested -> "[CANCELLED] 已停止规划"
                failed -> "规划阶段请求失败"
                plan.isNotBlank() -> buildString {
                    append("[执行计划]\n").append(plan)
                    val notes = planReasoning.toString().trim()
                    if (notes.isNotEmpty() && !plan.contains(notes.take(30))) {
                        append("\n\n[规划思考]\n").append(notes.take(1500))
                    }
                }
                else -> "规划阶段达到轮数上限（$maxPlanRounds 轮），未收到执行计划，直接进入执行。"
            }
            val finalPlanDetail = when {
                cancelled || ctx.cancelRequested -> "规划已停止"
                failed -> "规划失败"
                plan.isNotBlank() -> "规划完成 · $pr 轮"
                else -> "未产出计划 · 直接执行"
            }
            pushPlanCard(finalPlanDetail, finalPlanOut, true, cancelled || ctx.cancelRequested || failed)
            if (!cancelled && !ctx.cancelRequested && plan.isNotBlank()) {
                // 把执行计划附在本轮用户输入末尾（重建最后一条 user，保留图片）
                payload = buildPayload(effPrompt + "\n\n[执行计划]\n" + plan)
            }
        }
        var round = 0
        val maxRounds = if (orchOn) subSettings.orchestratorRounds.coerceIn(5, 60) else 5
        while (round < maxRounds && !failed) {
            if (ctx.cancelRequested) {
                cancelled = true
                break
            }
            round++
            val roundText = StringBuilder()
            val res = protoRound(
                payload, toolsProto, round,
                onContent = { d ->
                    roundText.append(d)
                    synchronized(ctx) {
                        ctx.acc.append(d)
                        appendTextBlock(ctx.blocks, d)
                    }
                },
                onReasoning = { r -> synchronized(ctx) { ctx.thoughtAcc.append(r) } },
            ) ?: break
            val prepared = res.prepared
            val finishReason = res.finishReason
            if (finishReason.isNotEmpty()) lastFinishReason = finishReason
            if (prepared.isEmpty()) break
            appendAssistantCalls(
                payload,
                prepared,
                roundText.toString(),
                res.thinkingText,
                res.thinkingSignature,
                res.callSignatures,
            )
            val outputs = executeToolBatch(session.id, ctx, cfg, parentHist, prepared, toolNamesOf(chatTools))
            appendToolOutputs(payload, outputs)
            scheduleStreamFlush(session.id, ctx)
            android.util.Log.i("OpenAiCompat", "round $round tool calls=${prepared.size} finish=$finishReason")
        }
        if (ctx.cancelRequested) cancelled = true
    } catch (t: Throwable) {
        if (ctx.cancelRequested) {
            cancelled = true
        } else {
            val partial = synchronized(ctx) { ctx.acc.toString() }
            val base = "${protocol.label} 请求失败：${t.message ?: t.javaClass.simpleName}"
            fail(session, if (partial.isNotEmpty()) "$base（已收到 ${partial.length} 字部分内容）" else base)
            return
        }
    } finally {
        val curConn = conn
        runCatching { curConn?.disconnect() }
        if (curConn != null && ctx.activeConn === curConn) ctx.activeConn = null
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

    if (failed) return
    val wasCancelled = cancelled || ctx.cancelRequested
    val finishHint = if (wasCancelled) null else finishReasonHint(lastFinishReason)
    if (finishHint != null) synchronized(ctx) { ctx.thoughtAcc.append("\n[模型$finishHint]") }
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
        val thought = ctx.thoughtAcc.toString()
        val usageTotal = if (totalTokens > 0) totalTokens else promptTokens + completionTokens
        val estimatedPrompt = estimateTokens(effPrompt)
        val estimatedCompletion = estimateTokens(text) + estimateTokens(thought)
        val finalTokens = if (usageTotal > 0) usageTotal else estimatedPrompt + estimatedCompletion
        val recordedPromptTokens = if (promptTokens > 0) promptTokens else if (usageTotal == 0) estimatedPrompt else 0
        val recordedCompletionTokens = if (completionTokens > 0) completionTokens else if (usageTotal == 0) estimatedCompletion else 0
        runCatching {
            UsageStats.record(
                context,
                UsageRecord(
                    ts = System.currentTimeMillis(),
                    backendId = Backends.activeId(context),
                    backendLabel = Backends.active(context).label,
                    model = cfg.model,
                    elapsedMs = System.currentTimeMillis() - t0,
                    promptChars = effPrompt.length,
                    replyChars = text.length,
                    promptTokens = recordedPromptTokens,
                    completionTokens = recordedCompletionTokens,
                    totalTokens = finalTokens,
                ),
            )
        }
        if (finalTokens > 0) {
            sessionOf(session.id)?.contextUsed = finalTokens
            if (session.id == currentId) contextUsed = finalTokens
        }
        getTurn(session.id, ctx.index)?.let { old ->
            setTurn(
                session.id, ctx.index, old.copy(
                    text = clampStreamText(text),
                    thoughtText = clampStreamText(ctx.thoughtAcc.toString().trim()),
                    meta = if (wasCancelled) "openai · 已停止" else if (finishHint == "输出被截断") "openai · 完成（输出被截断）" else "openai · 完成",
                    status = if (wasCancelled) RunStatus.CANCELLED else RunStatus.FINISHED,
                    snapshotRef = ctx.snapshotRef,
                    snapshotHost = ctx.snapshotHost,
                    backendId = Backends.OPENAI_ID,
                ),
            )
            if (old.id.isNotBlank()) {
                sessionOf(session.id)?.let { s ->
                    s.backendCursor = s.backendCursor + (Backends.OPENAI_ID to old.id)
                }
            }
        }
        save()
        if (!wasCancelled) maybeAutoCompactContext(session.id)
        pumpWaiting(session.id)
        if (!wasCancelled && text.isNotBlank()) {
            RunService.notifyDone(context, "agy 回复好了", text.take(120), session.id)
        }
    }
}

/** 非流式请求：把长对话压成要点摘要（上下文压缩用，只支持 OpenAI Chat 协议）。 */
internal fun summarizeWithOpenAi(cfg: OpenAiConfig, body: String): String {
    val prompt = "把以下对话压缩成要点摘要，保留关键事实、结论、待办与具体数字/路径，不要寒暄：" +
        "\n\n" + body.take(120_000)
    val payload = JSONObject()
        .put("model", cfg.model)
        .put("stream", false)
        .put(
            "messages",
            JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
        )
    val c = (URL(openAiEndpoint(cfg.baseUrl)).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 120_000
        requestMethod = "POST"
        doOutput = true
        useCaches = false
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        setRequestProperty("Accept", "application/json")
    }
    try {
        c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) return ""
        return JSONObject(text).optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optStringOrEmpty("content").orEmpty()
    } finally {
        runCatching { c.disconnect() }
    }
}
