package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** CLI 更新日志里的一条版本记录。 */
internal data class ChangelogEntry(
    val version: String,
    val bullets: List<String>,
)

/** 解析 `agy changelog` 的输出：`1.5.32:` 起头的是版本，`· ` 起头的是单条更新（长句会换行）。 */
internal fun parseChangelog(raw: String): List<ChangelogEntry> {
    val out = ArrayList<ChangelogEntry>()
    val verRe = Regex("""^(\d+(?:\.\d+)+):\s*$""")
    var curVersion: String? = null
    var curBullets = ArrayList<String>()
    val cur = StringBuilder()

    fun flushBullet() {
        if (cur.isNotEmpty()) {
            curBullets.add(cur.toString().replace(Regex("\\s+"), " ").trim())
            cur.setLength(0)
        }
    }
    fun flushVersion() {
        flushBullet()
        val v = curVersion
        if (v != null && curBullets.isNotEmpty()) {
            out.add(ChangelogEntry(v, curBullets.toList()))
        }
        curBullets = ArrayList()
        curVersion = null
    }

    raw.lineSequence().forEach { line ->
        val t = line.trim()
        val m = verRe.matchEntire(t)
        when {
            m != null -> {
                flushVersion()
                curVersion = m.groupValues[1]
            }
            curVersion == null -> { /* 版本前的说明文字忽略 */ }
            t.startsWith("· ") || t.startsWith("- ") -> {
                flushBullet()
                cur.append(t.substring(2))
            }
            t.isEmpty() -> flushBullet()
            else -> {
                // 长句换行：接在上一句后面
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(t)
            }
        }
    }
    flushVersion()
    return out
}

/**
 * 把英文更新日志翻成中文：走 Google 翻译的公开接口（translate.googleapis.com gtx），
 * 逐条翻译并按原文哈希缓存到 SharedPreferences，翻过的不再请求第二次。
 * 网络不可用或返回异常时返回 failure，由界面回落到英文原文。
 */
internal object ChangelogTranslator {
    private const val PREFS = "agy_changelog_zh"
    private const val ENDPOINT =
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=zh-CN&dt=t&format=text"

    private fun key(text: String): String {
        val md = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return md.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun cached(ctx: Context, en: String): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(en), null)

    private fun put(ctx: Context, en: String, zh: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key(en), zh).apply()
    }

    /** 翻译一条更新（长句按 1500 字符分段请求再拼回）。失败返回 Result.failure。 */
    fun translateBullet(ctx: Context, proxyUrl: String, en: String): Result<String> {
        cached(ctx, en)?.let { return Result.success(it) }
        return runCatching {
            val zh = if (en.length <= 1500) {
                requestOnce(proxyUrl, en)
            } else {
                // 按句号切成不超过 1500 的块
                val parts = en.split(Regex("(?<=\\. )")).let { list ->
                    val chunks = ArrayList<String>()
                    val sb = StringBuilder()
                    list.forEach { s ->
                        if (sb.length + s.length > 1500 && sb.isNotEmpty()) {
                            chunks.add(sb.toString())
                            sb.setLength(0)
                        }
                        sb.append(s)
                    }
                    if (sb.isNotEmpty()) chunks.add(sb.toString())
                    chunks
                }
                parts.map { requestOnce(proxyUrl, it) }.joinToString(" ")
            }
            if (zh.isBlank()) error("翻译结果为空")
            put(ctx, en, zh)
            zh
        }
    }

    private fun requestOnce(proxyUrl: String, text: String): String {
        val conn = openPost(proxyUrl, ENDPOINT)
        val body = "q=" + URLEncoder.encode(text, "UTF-8")
        conn.doOutput = true
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 agyapp")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code")
        val arr = JSONArray(resp)
        val segs = arr.optJSONArray(0) ?: error("返回格式异常")
        val sb = StringBuilder()
        for (i in 0 until segs.length()) {
            val seg = segs.optJSONArray(i) ?: continue
            seg.optString(0).let { if (it.isNotEmpty()) sb.append(it) }
        }
        return sb.toString().trim()
    }

    /**
     * 批量翻译一组条目：一次请求带多个 q 参数（gtx 接口会按顺序返回数组），比逐条请求快得多。
     * 已缓存的条目不再请求；返回与入参等长的译文列表，失败的条目回落英文原文。
     */
    fun translateAll(ctx: Context, proxyUrl: String, bullets: List<String>): List<String> {
        val out = ArrayList<String>(bullets.size)
        val pendingIdx = ArrayList<Int>()
        val pending = ArrayList<String>()
        bullets.forEachIndexed { i, en ->
            val hit = cached(ctx, en)
            out.add(hit ?: en)
            if (hit == null) { pendingIdx.add(i); pending.add(en) }
        }
        if (pending.isEmpty()) return out
        // 每批最多 20 条、总量不超过 6000 字符，避免 URL 过长被拒
        var start = 0
        while (start < pending.size) {
            var end = start
            var chars = 0
            while (end < pending.size && end - start < 20 && (chars + pending[end].length < 6000 || end == start)) {
                chars += pending[end].length
                end++
            }
            val chunk = pending.subList(start, end)
            runCatching {
                val zh = requestBatch(proxyUrl, chunk)
                zh.forEachIndexed { k, t ->
                    if (t.isNotBlank()) {
                        out[pendingIdx[start + k]] = t
                        put(ctx, chunk[k], t)
                    }
                }
            }
            start = end
        }
        return out
    }

    /**
     * 一次请求翻一组：把多条用换行拼成一个 q（gtx 实测按行保留换行，返回的片段末尾带 \n）。
     * 返回行数与入参不符时（原文自带换行被合并等）逐条重试，仍失败就保留英文。
     */
    private fun requestBatch(proxyUrl: String, texts: List<String>): List<String> {
        val singleLine = texts.map { it.replace(Regex("\\s+"), " ").trim() }
        val joined = singleLine.joinToString("\n")
        val conn = openPost(proxyUrl, ENDPOINT)
        conn.doOutput = true
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 agyapp")
        val body = "q=" + URLEncoder.encode(joined, "UTF-8")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code")
        val arr = JSONArray(resp)
        val segs = arr.optJSONArray(0) ?: error("返回格式异常")
        val sb = StringBuilder()
        for (j in 0 until segs.length()) {
            segs.optJSONArray(j)?.optString(0)?.let { sb.append(it) }
        }
        val lines = sb.toString().trimEnd('\n').split("\n")
        if (lines.size == texts.size) {
            return lines.mapIndexed { i, t -> t.trim().ifBlank { singleLine[i] } }
        }
        // 行数对不上：逐条翻译兜底
        return singleLine.map { en ->
            runCatching { requestOneLine(proxyUrl, en) }.getOrElse { en }
        }
    }

    private fun requestOneLine(proxyUrl: String, text: String): String {
        val conn = openPost(proxyUrl, ENDPOINT)
        conn.doOutput = true
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 agyapp")
        val body = "q=" + URLEncoder.encode(text, "UTF-8")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code")
        val arr = JSONArray(resp)
        val segs = arr.optJSONArray(0) ?: error("返回格式异常")
        val sb = StringBuilder()
        for (j in 0 until segs.length()) {
            segs.optJSONArray(j)?.optString(0)?.let { sb.append(it) }
        }
        return sb.toString().trim()
    }

    private fun openPost(proxyUrl: String, urlStr: String): HttpURLConnection {
        val p = proxyUrl.trim()
        val conn = if (p.isNotEmpty()) {
            val normalized = if (p.contains("://")) p else "http://$p"
            val uri = runCatching { URI(normalized) }.getOrNull()
            val host = uri?.host
            val port = uri?.port ?: -1
            if (!host.isNullOrEmpty() && port > 0) {
                URL(urlStr).openConnection(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(host, port))) as HttpURLConnection
            } else {
                URL(urlStr).openConnection() as HttpURLConnection
            }
        } else {
            URL(urlStr).openConnection() as HttpURLConnection
        }
        conn.connectTimeout = 12_000
        conn.readTimeout = 20_000
        return conn
    }
}

/** 只看本地缓存：把一条版本记录里已翻好的句子组装出来（未翻的保留英文）。 */
internal fun cachedChineseOf(ctx: Context, entry: ChangelogEntry): List<String> =
    entry.bullets.map { en -> ChangelogTranslator.cached(ctx, en) ?: en }
