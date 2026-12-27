package com.agyapp.client

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.regex.Pattern

/**
 * 通用工具三件套，移植自 DroidGravity（https://github.com/dharshan-X/droidgravity）的
 * `com.agy.util` 包（AtomicFileWriter / SensitiveDataRedactor / StreamDrain）。
 *
 * 原项目以 Apache License 2.0 授权；本文件为 Kotlin 改写（语言移植 + 适配），
 * 许可证沿用 Apache-2.0。完整归属说明见仓库根目录 NOTICE。
 */

/** 原子写：先写同目录临时文件并 fsync，再 rename 覆盖，读者永远看到完整内容。对应 droidgravity AtomicFileWriter。 */
internal object AtomicFileWriter {

    fun writeText(target: File, content: String) {
        val dir = target.parentFile
        if (dir != null && !dir.exists() && !dir.mkdirs()) return
        // 唯一临时名 + fsync；rename 失败时保留原文件，只清理临时文件
        val tmp = File(dir, target.name + ".tmp." + java.util.UUID.randomUUID())
        try {
            FileOutputStream(tmp).use { out ->
                out.write(content.toByteArray(Charset.forName("UTF-8")))
                out.flush()
                out.fd.sync()
            }
            if (tmp.renameTo(target)) return
        } catch (e: Exception) {
            // 落到下面统一清理
        }
        runCatching { tmp.delete() }
    }

    fun writeBytes(file: File, data: ByteArray): Boolean {
        val dir = file.parentFile
        var tmp: File? = null
        return try {
            tmp = File.createTempFile(file.name + ".", ".tmp", dir)
            FileOutputStream(tmp).use { it.write(data) }
            if (!tmp.renameTo(file)) {
                FileOutputStream(file).use { it.write(data) }
                runCatching { tmp.delete() }
            }
            true
        } catch (e: Exception) {
            runCatching { tmp?.delete() }
            false
        }
    }
}

/** 日志脱敏：URL 只留 scheme/host/port，token/secret/Bearer/Cookie 等字段替换成 <redacted>。对应 SensitiveDataRedactor。 */
internal object SensitiveDataRedactor {

    private val URL = Pattern.compile("(?i)(?:https?|wss?)://[^\\s\"'<>]+")
    private val SECRET_FIELD = Pattern.compile(
        "(?i)([\"]?(?:access[_-]?token|refresh[_-]?token|id[_-]?token|" +
            "csrf[_-]?token|auth[_-]?token|oauth[_-]?token|client[_-]?secret|" +
            "device[_-]?code|code[_-]?verifier|session[_-]?state|password|passwd|" +
            "api[_-]?key|secret)[\"]?\\s*[:=]\\s*[\"]?)([^\"'\\s,;&}]+)",
    )
    private val SENSITIVE_HEADER = Pattern.compile(
        "(?i)([\"]?(?:authorization|cookie)[\"]?\\s*[:=]\\s*)[^,}\\r\\n]+",
    )
    private val BEARER = Pattern.compile("(?i)(\\bBearer\\s+)[A-Za-z0-9._~+/-]+=*")

    fun safeUrl(value: String?): String {
        if (value.isNullOrEmpty()) return "<url>"
        return try {
            val uri = android.net.Uri.parse(value)
            val scheme = uri.scheme ?: return "<url>"
            val host = uri.host
            if (host.isNullOrEmpty()) return "<url>"
            val sb = StringBuilder().append(scheme.lowercase(Locale.US)).append("://").append(host)
            if (uri.port >= 0) sb.append(':').append(uri.port)
            sb.append("/<redacted>").toString()
        } catch (e: Exception) {
            "<url>"
        }
    }

    fun redactLine(line: String?): String? {
        if (line.isNullOrEmpty()) return line
        val m = URL.matcher(line)
        val out = StringBuffer()
        while (m.find()) m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(safeUrl(m.group())))
        m.appendTail(out)
        var redacted = SECRET_FIELD.matcher(out.toString()).replaceAll("$1<redacted>")
        redacted = SENSITIVE_HEADER.matcher(redacted).replaceAll("$1<redacted>")
        return BEARER.matcher(redacted).replaceAll("$1<redacted>")
    }
}

/** 丢弃一个进程输出流，防止子进程因管道写满而阻塞。对应 droidgravity StreamDrain。 */
internal object StreamDrain {
    @Throws(java.io.IOException::class)
    fun drain(input: InputStream) {
        val buf = ByteArray(8192)
        while (input.read(buf) > 0) {
            // discard process output
        }
    }
}


/** 带超时读取进程输出；超时强制销毁进程。返回 (退出码, 输出)。 */
internal fun drainProcess(p: Process, timeoutMs: Long): Pair<Int, String> {
    val out = StringBuilder()
    val reader = Thread {
        runCatching {
            p.inputStream.bufferedReader().use { r ->
                val buf = CharArray(4096)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    synchronized(out) { if (out.length < 1_000_000) out.append(buf, 0, n) }
                }
            }
        }
    }.apply { isDaemon = true; start() }
    val finished = runCatching { p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
        .getOrDefault(false)
    if (!finished) {
        runCatching { p.destroyForcibly() }
        runCatching { p.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }
    runCatching { reader.join(800) }
    val code = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else -9
    val text = synchronized(out) { out.toString() }
    return code to text
}

/** 简单 shell 参数切分（支持单/双引号与反斜杠转义）。 */
internal fun shellSplit(s: String): List<String> {
    val out = ArrayList<String>()
    val cur = StringBuilder()
    var quote = '\u0000'
    var hasToken = false
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            quote != '\u0000' -> {
                if (c == quote) quote = '\u0000'
                else if (c == '\\' && quote == '"' && i + 1 < s.length) { i++; cur.append(s[i]) }
                else cur.append(c)
                hasToken = true
            }
            c == '\'' || c == '"' -> { quote = c; hasToken = true }
            c == '\\' && i + 1 < s.length -> { i++; cur.append(s[i]); hasToken = true }
            c.isWhitespace() -> {
                if (hasToken) { out.add(cur.toString()); cur.clear(); hasToken = false }
            }
            else -> { cur.append(c); hasToken = true }
        }
        i++
    }
    if (hasToken) out.add(cur.toString())
    return out
}
