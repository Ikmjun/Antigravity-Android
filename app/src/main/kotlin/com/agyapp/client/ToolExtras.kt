package com.agyapp.client

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 工具层扩展：网页搜索、结构化文件检索、精确替换、后台任务、错误分类。
 * 纯函数集中在这里，便于 JVM 单测（不依赖 Android 运行时）。
 */

/** 聊天相关开关统一放在 agy_settings 里。 */
internal fun chatPrefs(ctx: android.content.Context) =
    ctx.getSharedPreferences("agy_settings", android.content.Context.MODE_PRIVATE)

/** 是否把最近几条带图的历史消息连同图片一起发给模型。 */
internal fun keepRecentImagesEnabled(ctx: android.content.Context): Boolean =
    chatPrefs(ctx).getBoolean("keep_recent_images", false)

internal const val TOOL_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** 工具失败时的统一分类前缀（供模型判断该重试、改参数还是放弃）。 */
internal fun classifyToolError(msg: String): String {
    val m = msg.lowercase()
    return when {
        m.contains("permission denied") || m.contains("denied") || m.contains("eacces") ||
            m.contains("operation not permitted") || m.contains("只读") || m.contains("forbidden") ->
            "[PERM] "
        m.contains("no such file") || m.contains("not found") || m.contains("cannot access") ||
            m.contains("不存在") || m.contains("未找到") -> "[NOTFOUND] "
        m.contains("timeout") || m.contains("timed out") || m.contains("超时") ||
            m.contains("connection reset") || m.contains("broken pipe") ||
            m.contains("unreachable") || m.contains("网络") || m.contains("econnreset") -> "[RETRY] "
        m.contains("缺少") || m.contains("参数") || m.contains("invalid") ||
            m.contains("匹配") || m.contains("old_text") -> "[ARG] "
        else -> "[ERR] "
    }
}

/** 超限时在末尾追加截断提示，保留原始长度信息。 */
internal fun truncateWithNotice(text: String, limit: Int): String {
    if (text.length <= limit) return text
    return text.take(limit) + "\n…[已截断，共 ${text.length} 字]"
}

/** 按字符偏移分页取正文，并提示剩余长度与下一次 offset。 */
internal fun pageSlice(text: String, offset: Int, maxChars: Int): String {
    if (text.isEmpty()) return "(空响应)"
    val off = offset.coerceAtLeast(0)
    if (off >= text.length) return "（已到末尾：offset=$off 超出总长度 ${text.length} 字）"
    val body = text.substring(off, minOf(text.length, off + maxChars))
    val rest = text.length - (off + body.length)
    return if (rest > 0) "$body\n\n（还有 $rest 字，传 offset=${off + body.length} 继续）" else body
}

// ---------------------------------------------------------------- 网页搜索

internal data class WebHit(val title: String, val url: String, val snippet: String)

/** DuckDuckGo 的跳转链接（//duckduckgo.com/l/?uddg=...）还原成真实地址。 */
internal fun decodeDdgLink(raw: String): String {
    val s = raw.trim()
    val idx = s.indexOf("uddg=")
    if (idx >= 0) {
        val v = s.substring(idx + 5).substringBefore('&')
        val dec = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrNull()
        if (!dec.isNullOrBlank()) return dec
    }
    return if (s.startsWith("//")) "https:$s" else s
}

private fun stripTags(html: String): String =
    htmlToPlainText(html).replace(Regex("\\s+"), " ").trim()

/** 纯函数：从 DuckDuckGo HTML 版结果页抽取标题、链接、摘要。 */
internal fun parseDuckDuckGoHtml(html: String, max: Int = 5): List<WebHit> {
    if (html.isBlank()) return emptyList()
    val linkRe = Regex("(?is)<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*>(.*?)</a>")
    val snippetRe = Regex("(?is)<a[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</a>")
    val hrefRe = Regex("(?is)href=\"([^\"]+)\"")
    val links = linkRe.findAll(html).toList()
    val snippets = snippetRe.findAll(html).map { stripTags(it.groupValues[1]) }.toList()
    val out = ArrayList<WebHit>()
    for ((i, m) in links.withIndex()) {
        if (out.size >= max) break
        val tag = m.value
        val href = hrefRe.find(tag)?.groupValues?.getOrNull(1).orEmpty()
        val title = stripTags(m.groupValues[1])
        if (href.isBlank() || title.isBlank()) continue
        out.add(WebHit(title, decodeDdgLink(href), snippets.getOrElse(i) { "" }))
    }
    return out
}

/** 纯函数：把搜索结果格式化成编号列表。 */
internal fun formatSearchHits(hits: List<WebHit>): String =
    if (hits.isEmpty()) {
        "搜索无结果"
    } else {
        hits.mapIndexed { i, h ->
            "${i + 1}. ${h.title}\n   ${h.url}" + if (h.snippet.isNotBlank()) "\n   ${h.snippet}" else ""
        }.joinToString("\n\n")
    }

/** 通用 GET，返回原始响应体；非 2xx 抛异常。 */
internal fun httpGetRaw(
    urlStr: String,
    timeoutMs: Int = 15_000,
    maxBytes: Int = 3 * 1024 * 1024,
    accept: String = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
): String {
    val url = URL(urlStr.trim())
    val c = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = timeoutMs
        requestMethod = "GET"
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", TOOL_UA)
        setRequestProperty("Accept", accept)
        setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Connection", "close")
    }
    try {
        val code = c.responseCode
        if (code !in 200..299) error("HTTP $code")
        val buf = ByteArrayOutputStream()
        c.inputStream.use { ins ->
            val chunk = ByteArray(8192)
            var total = 0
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
        return String(buf.toByteArray(), Charsets.UTF_8)
    } finally {
        runCatching { c.disconnect() }
    }
}

/** web_search 工具实现：DuckDuckGo HTML 版，最多 5 条。 */
internal fun webSearchText(query: String): String {
    val q = query.trim()
    if (q.isEmpty()) return classifyToolError("缺少 query 参数") + "缺少 query 参数"
    val encoded = runCatching { java.net.URLEncoder.encode(q, "UTF-8") }.getOrDefault(q)
    val body = runCatching { httpGetRaw("https://html.duckduckgo.com/html/?q=$encoded") }
        .getOrElse { return "搜索失败：${it.message ?: it.javaClass.simpleName}" }
    val hits = parseDuckDuckGoHtml(body, 5)
    return if (hits.isEmpty()) "搜索无结果（可能被限流，稍后再试或改用 fetch_url）" else formatSearchHits(hits)
}

// ---------------------------------------------------------------- 文件工具

/** 纯函数：精确替换，返回（新文本, 错误消息）。 */
internal fun applyEdit(text: String, old: String, new: String, replaceAll: Boolean): Pair<String, String?> {
    if (old.isEmpty()) return text to "old_text 不能为空"
    var count = 0
    var idx = text.indexOf(old)
    while (idx >= 0) {
        count++
        idx = text.indexOf(old, idx + old.length)
    }
    if (count == 0) return text to "未找到 old_text（请先 read_file 确认原文，注意缩进与换行）"
    if (count > 1 && !replaceAll) return text to "匹配 $count 处，请给更多上下文或设 replace_all=true"
    val out = if (replaceAll) {
        text.replace(old, new)
    } else {
        val i = text.indexOf(old)
        text.substring(0, i) + new + text.substring(i + old.length)
    }
    return out to null
}

/** 纯函数：统计 old 在 text 中出现次数。 */
internal fun countOccurrences(text: String, old: String): Int {
    if (old.isEmpty()) return 0
    var count = 0
    var idx = text.indexOf(old)
    while (idx >= 0) {
        count++
        idx = text.indexOf(old, idx + old.length)
    }
    return count
}

/** 用 root 写入文本文件（base64 传输，避免引号转义问题）。 */
internal fun writeTextFile(path: String, content: String): String {
    val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    val out = runSuDirect(
        "mkdir -p \"${'$'}(dirname ${shq(path)})\" && printf %s ${shq(b64)} | base64 -d > ${shq(path)} && echo ok",
        20L,
    )
    return if (out.trim().endsWith("ok")) "已写入 $path（${content.length} 字）" else "写入失败：${out.take(200)}"
}

/** 纯函数：把 `ls -la` 输出整理成「名称/类型/大小」。 */
internal fun formatDirectoryListing(raw: String, max: Int = 100): String {
    val lines = raw.lines().map { it.trimEnd() }.filter { it.isNotBlank() && !it.startsWith("total ") }
    if (lines.isEmpty()) return "(空目录)"
    val out = ArrayList<String>()
    for (line in lines) {
        if (out.size >= max) {
            out.add("…（超过 $max 条已省略）")
            break
        }
        val parts = line.trim().split(Regex("\\s+"))
        val perm = parts.firstOrNull().orEmpty()
        // GNU ls 9 段（月份 日 时:分），toybox/Android ls 8 段（ISO 日期 时:分），两者 size 都在第 5 段、名称都在末段
        if (parts.size >= 8 && perm.length >= 10) {
            val type = when (perm[0]) {
                'd' -> "目录"
                'l' -> "链接"
                else -> "文件"
            }
            val size = parts[4]
            val name = if (parts.size >= 9) line.trim().split(Regex("\\s+"), 9).getOrElse(8) { parts.last() } else parts.last()
            out.add("$name\t$type\t$size")
        } else {
            out.add(line.trim())
        }
    }
    return out.joinToString("\n")
}

/** 纯函数：grep 输出每行截断，超出条数给提示。 */
internal fun formatGrepOutput(raw: String, maxLines: Int = 50, lineLimit: Int = 300): String {
    val lines = raw.lines().filter { it.isNotBlank() }
    if (lines.isEmpty()) return "(无匹配)"
    val shown = lines.take(maxLines).map { if (it.length > lineLimit) it.take(lineLimit) + "…" else it }
    val extra = if (lines.size > maxLines) "\n…（共 ${lines.size} 行匹配，仅显示前 $maxLines 行）" else ""
    return shown.joinToString("\n") + extra
}

/** 纯函数：find 输出整理。 */
internal fun formatGlobOutput(raw: String, max: Int = 80): String {
    val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return "(无匹配文件)"
    val shown = lines.take(max)
    val extra = if (lines.size > max) "\n…（共 ${lines.size} 个，仅显示前 $max 个）" else ""
    return shown.joinToString("\n") + extra
}

// ---------------------------------------------------------------- 后台任务

/** terminal_job：用 root 起的后台任务，日志与 pid 落在 /data/local/tmp/eta/jobs。 */
internal object TerminalJob {
    private const val DIR = "/data/local/tmp/eta/jobs"
    private const val RUNNER = "$DIR/run.sh"

    private val RUNNER_SCRIPT = """#!/system/bin/sh
id="${'$'}1"
b64="${'$'}2"
dir=/data/local/tmp/eta/jobs
mkdir -p "${'$'}dir"
printf %s "${'$'}b64" | base64 -d > "${'$'}dir/${'$'}id.cmd" 2>/dev/null
nohup sh "${'$'}dir/${'$'}id.cmd" > "${'$'}dir/${'$'}id.log" 2>&1 &
echo ${'$'}! > "${'$'}dir/${'$'}id.pid"
echo "pid=${'$'}!"
"""

    private fun ensureRunner() {
        val b64 = Base64.encodeToString(RUNNER_SCRIPT.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        runSuDirect(
            "mkdir -p $DIR && printf %s ${shq(b64)} | base64 -d > $RUNNER && chmod 755 $RUNNER && echo ok",
            15L,
        )
    }

    private fun safeId(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "")

    fun start(cmd: String): String {
        val c = cmd.trim()
        if (c.isEmpty()) return classifyToolError("缺少 cmd 参数") + "缺少 cmd 参数"
        ensureRunner()
        val id = "j" + SimpleDateFormat("MMddHHmmss", Locale.US).format(Date())
        val b64 = Base64.encodeToString(c.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val out = runSuDirect("sh $RUNNER $id ${shq(b64)} 2>&1", 15L)
        val pid = Regex("pid=(\\d+)").find(out)?.groupValues?.getOrNull(1).orEmpty()
        return if (pid.isNotEmpty()) {
            "已启动 id=$id pid=$pid（terminal_job read id=$id 查看输出）"
        } else {
            "启动失败：${out.take(300).ifBlank { "无输出" }}"
        }
    }

    fun read(id: String): String {
        val safe = safeId(id)
        if (safe.isEmpty()) return classifyToolError("缺少 id 参数") + "缺少 id 参数"
        val pid = runSuDirect("cat $DIR/$safe.pid 2>/dev/null", 5L).trim()
        if (pid.isEmpty()) return classifyToolError("未找到任务 $safe") + "未找到任务 $safe"
        val log = runSuDirect("tail -c 6000 $DIR/$safe.log 2>/dev/null", 10L)
        val alive = runSuDirect("kill -0 $pid 2>/dev/null && echo alive || echo dead", 5L).contains("alive")
        val head = "id=$safe pid=$pid 状态=${if (alive) "运行中" else "已结束"}"
        val tail = log.takeLast(2000).ifBlank { "(暂无输出)" }
        return "$head\n$tail"
    }

    fun stop(id: String): String {
        val safe = safeId(id)
        if (safe.isEmpty()) return classifyToolError("缺少 id 参数") + "缺少 id 参数"
        val pid = runSuDirect("cat $DIR/$safe.pid 2>/dev/null", 5L).trim()
        if (pid.isEmpty()) return classifyToolError("未找到任务 $safe 的 pid") + "未找到任务 $safe 的 pid"
        runSuDirect("kill $pid 2>/dev/null; kill -9 $pid 2>/dev/null; echo done", 10L)
        return "已停止 id=$safe pid=$pid"
    }

    fun list(): String {
        val out = runSuDirect("ls -1 $DIR/*.pid 2>/dev/null", 8L)
        val ids = out.lines().mapNotNull {
            it.trim().substringAfterLast('/').removeSuffix(".pid").takeIf { s -> s.isNotBlank() }
        }
        if (ids.isEmpty()) return "(没有后台任务)"
        return ids.takeLast(20).joinToString("\n") { id ->
            val pid = runSuDirect("cat $DIR/$id.pid 2>/dev/null", 5L).trim()
            val alive = pid.isNotEmpty() &&
                runSuDirect("kill -0 $pid 2>/dev/null && echo alive || echo dead", 5L).contains("alive")
            "$id\t${if (alive) "运行中" else "已结束"}\tpid=${pid.ifBlank { "?" }}"
        }
    }
}

// ---------------------------------------------------------------- 网络图片

/** 下载网络图片到本地临时文件，返回（路径, 错误）。 */
internal fun downloadImageToTemp(urlStr: String, dir: String = "/data/local/tmp/eta"): Pair<String?, String> {
    val u = runCatching { URL(urlStr.trim()) }.getOrNull() ?: return null to "无效 URL"
    if (u.protocol != "http" && u.protocol != "https") return null to "只支持 http/https"
    var c: HttpURLConnection? = null
    return try {
        c = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", TOOL_UA)
            setRequestProperty("Accept", "image/*,*/*;q=0.8")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Connection", "close")
        }
        val code = c.responseCode
        if (code !in 200..299) return null to "HTTP $code"
        val ct = c.contentType.orEmpty().lowercase()
        val ext = when {
            ct.contains("png") -> "png"
            ct.contains("webp") -> "webp"
            ct.contains("gif") -> "gif"
            ct.contains("bmp") -> "bmp"
            else -> "jpg"
        }
        val limit = 8 * 1024 * 1024
        val buf = ByteArrayOutputStream()
        var total = 0
        c.inputStream.use { ins ->
            val chunk = ByteArray(8192)
            while (total < limit) {
                val r = ins.read(chunk)
                if (r < 0) break
                val take = minOf(r, limit - total)
                if (take > 0) {
                    buf.write(chunk, 0, take)
                    total += take
                }
            }
        }
        if (total <= 0) return null to "空响应"
        val path = "$dir/tool_img_${System.currentTimeMillis()}.$ext"
        val b64 = Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP)
        val out = runSuDirect("mkdir -p $dir && printf %s ${shq(b64)} | base64 -d > ${shq(path)} && echo ok", 25L)
        return if (out.trim().endsWith("ok")) path to "" else null to out.take(200).ifBlank { "写入失败" }
    } catch (t: Throwable) {
        null to (t.message ?: t.javaClass.simpleName)
    } finally {
        runCatching { c?.disconnect() }
    }
}

// ---------------------------------------------------------------- 会话导出

private fun htmlEscape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** 纯函数：把会话导出成 JSON（turns 数组）。 */
internal fun exportSessionJson(session: Session): String {
    val turns = org.json.JSONArray()
    for (t in session.turns) {
        turns.put(
            org.json.JSONObject()
                .put("role", if (t.role == Role.User) "user" else "assistant")
                .put("text", t.text)
                .put("thoughtText", t.thoughtText)
                .put("status", t.status.name)
                .put("id", t.id),
        )
    }
    return org.json.JSONObject()
        .put("id", session.id)
        .put("title", session.displayTitle())
        .put("createdAt", session.createdAt)
        .put("updatedAt", session.updatedAt)
        .put("turns", turns)
        .toString(2)
}

/** 纯函数：把会话导出成自带样式的 HTML。 */
internal fun exportSessionHtml(session: Session): String {
    val sb = StringBuilder()
    sb.append("<!DOCTYPE html>\n<html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
    sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
    sb.append("<title>").append(htmlEscape(session.displayTitle())).append("</title>")
    sb.append(
        "<style>body{font-family:system-ui,-apple-system,'PingFang SC',sans-serif;margin:0;padding:24px;" +
            "background:#fafafa;color:#1b1b1b;line-height:1.7}h1{font-size:20px;margin:0 0 20px}" +
            ".m{margin:0 0 16px;padding:12px 14px;border-radius:14px;background:#fff;" +
            "box-shadow:0 1px 3px rgba(0,0,0,.06);white-space:pre-wrap;word-break:break-word}" +
            ".u{background:#e8f0fe}.r{font-size:12px;color:#666;margin-bottom:4px}" +
            "</style></head><body>",
    )
    sb.append("<h1>").append(htmlEscape(session.displayTitle())).append("</h1>\n")
    for (t in session.turns) {
        val isUser = t.role == Role.User
        sb.append("<div class=\"m").append(if (isUser) " u" else "").append("\">")
        sb.append("<div class=\"r\">").append(if (isUser) "用户" else "AGY").append("</div>")
        sb.append(htmlEscape(t.text.trim()))
        sb.append("</div>\n")
    }
    sb.append("</body></html>")
    return sb.toString()
}
