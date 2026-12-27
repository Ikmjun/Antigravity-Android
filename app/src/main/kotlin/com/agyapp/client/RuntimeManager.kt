package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// RuntimeManager：运行时下载、更新、版本、模型、额度与状态检测
fun AgySession.loadVersion() {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE --version")
            drainProcess(p, 30_000L).second
        }.getOrNull()?.trim().orEmpty()
        // CLI 启动前会把一行日志（ERROR: logging before google.Init: ...）混进 stdout，
        // 直接取第一行会拿到日志行，界面就永远停在「读取中…」。这里跳过噪声行，取真正的版本号。
        val ver = out.lines()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("ERROR:") && !it.contains("logging before") }
            ?: return
        main.post {
            version = ver
            context.getSharedPreferences("agy", 0).edit().putString("cli_version", ver).apply()
        }
    }

/** 解析 `<native> models` stdout（`<id>\t<Display Name>` 两列），忽略日志/提示行，不抛异常。 */
internal fun parseModelsOutput(stdout: String): List<Pair<String, String>> {
    if (stdout.isBlank()) return emptyList()
    val out = ArrayList<Pair<String, String>>()
    val seen = HashSet<String>()
    for (rawLine in stdout.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("Fetching") || line.startsWith("ERROR:") || line.startsWith("Error:")) continue
        val tabIdx = line.indexOf('\t')
        val id = (if (tabIdx >= 0) line.substring(0, tabIdx) else line).trim()
        if (!id.contains('-') || id.contains(' ') || !seen.add(id)) continue
        val displayName = if (tabIdx >= 0) line.substring(tabIdx + 1).trim() else ""
        out.add(id to displayName)
    }
    return out
}

private const val MODELS_CACHE_TTL_MS = 24L * 3600 * 1000

/** #2 模型表缓存：CLI 的 models 命令每次要起进程 + 联网，结果按 id\t名 存 prefs，24h 内直接复用。 */
internal fun AgySession.loadModels(force: Boolean = false) {
        // 模型表兜底（antigravity models）只对 agy 有效；其它后端的模型列表由各自 ACP 的 session/new 返回，
        // 之前这里错判成 cap(CAP_MODELS)，导致选中 Codex 后点模型面板仍被 agy 的模型表覆盖。
        if (Backends.active(context).id != Backends.DEFAULT_ID) return
        val sp = context.getSharedPreferences("agy", 0)
        val now = System.currentTimeMillis()
        if (!force) {
            val ts = sp.getLong("models_cache_at", 0L)
            val raw = sp.getString("models_cache", null)
            if (!raw.isNullOrBlank() && now - ts in 0 until MODELS_CACHE_TTL_MS) {
                val cached = raw.lineSequence().filter { it.isNotBlank() }.map { line ->
                    val i = line.indexOf('\t')
                    if (i >= 0) line.substring(0, i) to line.substring(i + 1) else line to ""
                }.toList()
                if (cached.isNotEmpty()) {
                    applyModelList(cached)
                    return
                }
            }
        }
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE models")
            drainProcess(p, 30_000L).second
        }.getOrNull().orEmpty()
        val parsed = parseModelsOutput(out)
        if (parsed.isNotEmpty()) {
            sp.edit()
                .putString("models_cache", parsed.joinToString("\n") { "${it.first}\t${it.second}" })
                .putLong("models_cache_at", now)
                .apply()
            applyModelList(parsed)
        }
    }

private fun AgySession.applyModelList(parsed: List<Pair<String, String>>) {
        main.post {
            // 迟到的 agy 模型表不能灌进别的后端（例如 loadModels 在切后端前发起、切完后才回到主线程）
            if (backendId != Backends.DEFAULT_ID) return@post
            parsed.forEach { (id, name) ->
                if (name.isNotEmpty()) modelDisplayNames[id] = name
            }
            val fresh = parsed.map { it.first }
            if (fresh.isNotEmpty()) {
                val current = models.firstOrNull { it.isNotBlank() }
                models.clear()
                models.addAll(fresh)
                if (current != null && current !in models) models.add(current)
            }
        }
    }

    /** 导出会话表到下载目录（MediaStore，免存储权限），方便备份/换机。 */
fun AgySession.exportSessions() {
        Thread {
            val name = "agy-sessions-" + System.currentTimeMillis() / 1000 + ".json"
            save()
            val out = runCatching {
                val bytes = File(context.filesDir, "sessions.json").readBytes()
                writeBytesToDownloads(context, name, "application/json", bytes)
            }
            main.post {
                initLog = out.fold(
                    onSuccess = { "已导出到下载目录：$it" },
                    onFailure = { "导出失败：${it.message ?: it.javaClass.simpleName}" },
                )
            }
        }.start()
    }

fun AgySession.refreshQuotaAsync(onDone: () -> Unit = {}) {
        ioPool.execute {
            runCatching { refreshQuota() }
            main.post { onDone() }
        }
    }

data class QuotaDetail(
    val claude5hPct: Int? = null,
    val claude5hReset: String = "",
    val claudeWeeklyPct: Int? = null,
    val claudeWeeklyReset: String = "",
    val gemini5hPct: Int? = null,
    val gemini5hReset: String = "",
    val geminiWeeklyPct: Int? = null,
    val geminiWeeklyReset: String = "",
    /** Codex（ChatGPT 套餐）额度：来自 codex app-server 的 account/rateLimits/read */
    val codex5hPct: Int? = null,
    val codex5hReset: String = "",
    val codexWeeklyPct: Int? = null,
    val codexWeeklyReset: String = "",
    val codexPlan: String = "",
    /** Claude Code（Claude 订阅）额度：来自 api.anthropic.com/api/oauth/usage */
    val cc5hPct: Int? = null,
    val cc5hReset: String = "",
    val ccWeeklyPct: Int? = null,
    val ccWeeklyReset: String = "",
    val ccSonnetWeeklyPct: Int? = null,
    /** 这份额度属于哪个后端（agy / codex / claude …） */
    val backend: String = Backends.DEFAULT_ID,
) {
    /** 有没有任何一项额度数据 */
    fun hasAny(): Boolean = listOf(
        claude5hPct, claudeWeeklyPct, gemini5hPct, geminiWeeklyPct, codex5hPct, codexWeeklyPct, cc5hPct, ccWeeklyPct,
    ).any { it != null }
}

internal fun parseIsoUtcMillis(iso: String): Long? {
    val clean = iso.trim()
    if (clean.isEmpty()) return null
    return runCatching {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        fmt.parse(clean)?.time
    }.getOrNull()
}

internal fun formatResetRelative(iso: String): String {
    val target = parseIsoUtcMillis(iso) ?: return ""
    val diffMs = target - System.currentTimeMillis()
    if (diffMs <= 60_000L) return "即将重置"
    val totalMin = (diffMs / 60_000L).toInt()
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h}小时${m}分后重置"
        h > 0 -> "${h}小时后重置"
        else -> "${m}分钟后重置"
    }
}

internal fun formatResetAbsolute(iso: String): String {
    val target = parseIsoUtcMillis(iso) ?: return ""
    val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
    return "${fmt.format(java.util.Date(target))} 重置"
}

/** 把 Codex app-server 的 account/rateLimits/read 结果解析成 QuotaDetail（核心字段：usedPercent / resetsAt / windowDurationMins）。 */
internal fun codexDetailFrom(result: JSONObject): QuotaDetail? {
    val rl = result.optJSONObject("rateLimits") ?: result
    val primary = rl.optJSONObject("primary")
    val secondary = rl.optJSONObject("secondary")
    fun remain(o: JSONObject?): Int? {
        if (o == null || !o.has("usedPercent")) return null
        return (100 - o.optInt("usedPercent", 0)).coerceIn(0, 100)
    }
    fun window(o: JSONObject?, fallbackMins: Int): Int = o?.optInt("windowDurationMins", fallbackMins) ?: fallbackMins
    fun resetIso(o: JSONObject?): String {
        val sec = o?.optLong("resetsAt", 0L) ?: 0L
        if (sec <= 0L) return ""
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return fmt.format(Date(sec * 1000L))
    }
    // 按各自的 windowDurationMins 分别归类：< 24 小时算 5h 短窗，其余算周额度；
    // 某一个缺失时只落在它自己对应的槽位，不会把周额度错放进 5h。
    val shortThresholdMins = 24 * 60
    val primaryShort = primary != null && window(primary, 300) < shortThresholdMins
    val secondaryShort = secondary != null && window(secondary, 10080) < shortThresholdMins
    val shortWin: JSONObject?
    val longWin: JSONObject?
    when {
        primary != null && secondary == null -> {
            shortWin = if (primaryShort) primary else null
            longWin = if (primaryShort) null else primary
        }
        primary == null && secondary != null -> {
            shortWin = if (secondaryShort) secondary else null
            longWin = if (secondaryShort) null else secondary
        }
        primaryShort && !secondaryShort -> { shortWin = primary; longWin = secondary }
        secondaryShort && !primaryShort -> { shortWin = secondary; longWin = primary }
        else -> { shortWin = primary; longWin = secondary }
    }
    val p5 = remain(shortWin)
    val pw = remain(longWin)
    if (p5 == null && pw == null) return null
    return QuotaDetail(
        codex5hPct = p5,
        codex5hReset = formatResetRelative(resetIso(shortWin)),
        codexWeeklyPct = pw,
        codexWeeklyReset = formatResetAbsolute(resetIso(longWin)),
        codexPlan = rl.optString("planType"),
        backend = "codex",
    )
}

/** 把 Claude 订阅的 usage 接口结果（five_hour / seven_day / seven_day_sonnet）解析成 QuotaDetail。 */
internal fun claudeCcDetailFrom(result: JSONObject): QuotaDetail? {
    fun remain(o: JSONObject?): Int? {
        if (o == null || !o.has("utilization") || o.isNull("utilization")) return null
        val u = o.optDouble("utilization", Double.NaN)
        if (u.isNaN()) return null
        // 接口给的是 0~1 的比例；个别版本可能直接给 0~100 的百分数，按量级兼容
        val used = if (u <= 1.5) u * 100.0 else u
        return (100.0 - used).let { kotlin.math.round(it).toInt() }.coerceIn(0, 100)
    }
    fun reset(o: JSONObject?): String {
        val iso = o?.optString("resets_at").orEmpty().ifBlank { o?.optString("resetsAt").orEmpty() }
        return normalizeToUtcZ(iso)
    }
    val five = result.optJSONObject("five_hour") ?: result.optJSONObject("fiveHour")
    val week = result.optJSONObject("seven_day") ?: result.optJSONObject("sevenDay")
    val sonnet = result.optJSONObject("seven_day_sonnet") ?: result.optJSONObject("sevenDaySonnet")
    val p5 = remain(five)
    val pw = remain(week)
    if (p5 == null && pw == null) return null
    return QuotaDetail(
        cc5hPct = p5,
        cc5hReset = formatResetRelative(reset(five)),
        ccWeeklyPct = pw,
        ccWeeklyReset = formatResetAbsolute(reset(week)),
        ccSonnetWeeklyPct = remain(sonnet),
        backend = "claude",
    )
}

/** 把接口给的 ISO 时间（可能带毫秒/微秒与 +00:00 偏移或 Z）归一成 formatReset* 能吃的 `yyyy-MM-dd'T'HH:mm:ss'Z'`（UTC）。 */
internal fun normalizeToUtcZ(iso: String): String {
    val t = iso.trim()
    if (t.isEmpty()) return ""
    val instant = runCatching { java.time.OffsetDateTime.parse(t).toInstant() }
        .recoverCatching { java.time.Instant.parse(t) }
        .getOrNull() ?: return ""
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
    return fmt.format(Date(instant.toEpochMilli()))
}

/**
 * 把 codex-acp 的 `quota/status`（或 `quota/status_update` 通知）快照解析成 QuotaDetail：
 *   { pools: [ { poolId: "codex", state, meters: [ { meterId: "primary"|"secondary", usedPercent, window:"PT5H"/"P7D", resetsAt: ISO } ] } ] }
 * usedPercent 是「已用」，本 App 显示的是「剩余」→ 100 - usedPercent。
 */
internal fun codexDetailFromQuotaPools(obj: JSONObject, plan: String = ""): QuotaDetail? {
    val pools = obj.optJSONArray("pools") ?: return null
    var chosen: JSONObject? = null
    for (i in 0 until pools.length()) {
        val p = pools.optJSONObject(i) ?: continue
        if (p.optString("poolId") == "codex") { chosen = p; break }
        val meters = p.optJSONArray("meters") ?: continue
        var hasCodexMeter = false
        for (j in 0 until meters.length()) {
            val mid = meters.optJSONObject(j)?.optString("meterId").orEmpty()
            if (mid == "primary" || mid == "secondary") hasCodexMeter = true
        }
        if (hasCodexMeter && (chosen == null || (chosen.optJSONArray("meters")?.length() ?: 0) == 0)) chosen = p
    }
    val meters = chosen?.optJSONArray("meters") ?: return null
    var p5: Int? = null; var p5Iso = ""
    var pw: Int? = null; var pwIso = ""
    for (i in 0 until meters.length()) {
        val m = meters.optJSONObject(i) ?: continue
        if (!m.has("usedPercent") || m.isNull("usedPercent")) continue
        val used = m.optDouble("usedPercent", Double.NaN)
        if (used.isNaN()) continue
        val remain = kotlin.math.round(100.0 - used).toInt().coerceIn(0, 100)
        val iso = normalizeToUtcZ(m.optString("resetsAt"))
        when (m.optString("meterId")) {
            "primary" -> { p5 = remain; p5Iso = iso }
            "secondary" -> { pw = remain; pwIso = iso }
        }
    }
    if (p5 == null && pw == null) return null
    return QuotaDetail(
        codex5hPct = p5,
        codex5hReset = formatResetRelative(p5Iso),
        codexWeeklyPct = pw,
        codexWeeklyReset = formatResetAbsolute(pwIso),
        codexPlan = plan,
        backend = "codex",
    )
}

/** 把一份后端额度写进内存状态＋按后端缓存＋低额度提醒（只在它仍是当前后端时改 UI 状态）。 */
internal fun AgySession.applyBackendQuota(backendId: String, detail: QuotaDetail) {
    val text = when (backendId) {
        "codex" -> buildString {
            detail.codex5hPct?.let { append("5h ").append(it).append('%') }
            detail.codexWeeklyPct?.let { if (isNotEmpty()) append(" · "); append("周 ").append(it).append('%') }
        }
        "claude" -> buildString {
            detail.cc5hPct?.let { append("5h ").append(it).append('%') }
            detail.ccWeeklyPct?.let { if (isNotEmpty()) append(" · "); append("周 ").append(it).append('%') }
        }
        else -> ""
    }
    if (Backends.activeId(context) == backendId) {
        main.post {
            if (Backends.activeId(context) != backendId) return@post
            backendQuotaNote = ""
            quotaDetail = detail.copy(backend = backendId)
            quota = text
        }
    }
    QuotaStore.saveBackendQuota(context, backendId, text, detail.copy(backend = backendId))
    notifyLowQuota(detail.copy(backend = backendId))
}

/**
 * 非 agy 后端的额度刷新：按当前后端分发。
 *  - codex：真实额度（codex app-server account/rateLimits/read）；
 *  - claude：Claude 订阅额度（api.anthropic.com/api/oauth/usage，与 claude CLI 的 /usage 同源）；
 *  - 其它后端（gemini / opencode / qwen / pi / 自定义）：没有统一额度接口，清掉 quota，
 *    面板里改为说明「当前后端不提供额度查询」——绝不能把 agy 的 Gemini/Claude 额度留在这里。
 */
internal fun AgySession.refreshBackendQuota(spec: BackendSpec) {
    if (spec.id == "claude") {
        val (obj, err) = runCatching { Backends.claudeUsage(context, spec) }.getOrElse { null to (it.message ?: "查询失败") }
        if (Backends.activeId(context) != spec.id) return
        val detail = obj?.let { claudeCcDetailFrom(it) }
        if (detail == null) {
            if (err.isNotEmpty()) main.post { backendQuotaNote = err }
            if (!quotaDetail.hasAny()) main.post { quotaDetail = QuotaDetail(backend = spec.id) }
            return
        }
        main.post { if (Backends.activeId(context) == spec.id) backendQuotaNote = "" }
        val text = buildString {
            detail.cc5hPct?.let { append("5h ").append(it).append('%') }
            detail.ccWeeklyPct?.let { if (isNotEmpty()) append(" · "); append("周 ").append(it).append('%') }
        }
        main.post {
            if (Backends.activeId(context) != spec.id) return@post
            quotaDetail = detail
            quota = text
        }
        QuotaStore.saveBackendQuota(context, spec.id, text, detail)
        notifyLowQuota(detail)
        return
    }
    if (spec.id == "codex") {
        // 1) 先走已连着的 codex-acp：ACP 方法 quota/status（内部读同一个 codex app-server 的账号限额），秒回、不另起进程
        val plan = quotaDetail.takeIf { it.backend == "codex" }?.codexPlan.orEmpty()
        val viaAcp = runCatching { acpQuotaStatus("codex") }.getOrNull()
        val fromAcp = viaAcp?.let { runCatching { codexDetailFromQuotaPools(it, plan) }.getOrNull() }
        if (fromAcp != null) {
            applyBackendQuota("codex", fromAcp)
            return
        }
        // 2) ACP 没连上 / 不支持 quota/status 时的回退：临时起一个 codex app-server 查（冷启动慢，超时放宽到 45 秒）
        val result = runCatching { Backends.codexRateLimits(context) }.getOrNull()
        val detail = result?.let { codexDetailFrom(it) }
        if (Backends.activeId(context) != spec.id) return
        if (detail == null) {
            // 拿不到（未登录 / API Key 模式 / 超时）：保留缓存，但若当前没有缓存就记一个空壳标明后端
            if (!quotaDetail.hasAny()) main.post { quotaDetail = QuotaDetail(backend = spec.id) }
            return
        }
        applyBackendQuota("codex", detail)
        return
    }
    if (Backends.activeId(context) == spec.id) {
        main.post {
            backendQuotaNote = ""
            quotaDetail = QuotaDetail(backend = spec.id)
            quota = ""
        }
    }
    QuotaStore.saveBackendQuota(context, spec.id, "", QuotaDetail(backend = spec.id))
}

internal fun AgySession.refreshQuota() {
        val spec = Backends.active(context)
        if (spec.id != Backends.DEFAULT_ID) {
            refreshBackendQuota(spec)
            return
        }
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE usage")
            drainProcess(p, 30_000L).second
        }.getOrNull() ?: return

        fun matchLine(group: String, kind: String): Pair<Int?, String> {
            val m = Regex("$group\\s+$kind\\s+(\\d+)%(?:\\s+([0-9T:\\-]+Z))?").find(out) ?: return null to ""
            val pct = m.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
            val iso = m.groupValues.getOrNull(2).orEmpty().trim()
            return pct to iso
        }

        val (gWeekly, gWeeklyIso) = matchLine("Gemini Models", "Weekly Limit Remaining")
        val (g5h, g5hIso) = matchLine("Gemini Models", "Five Hour Limit Remaining")
        val (cWeekly, cWeeklyIso) = matchLine("Claude and GPT models", "Weekly Limit Remaining")
        val (c5h, c5hIso) = matchLine("Claude and GPT models", "Five Hour Limit Remaining")

        val detail = QuotaDetail(
            claude5hPct = c5h,
            claude5hReset = formatResetRelative(c5hIso),
            claudeWeeklyPct = cWeekly,
            claudeWeeklyReset = formatResetAbsolute(cWeeklyIso),
            gemini5hPct = g5h,
            gemini5hReset = formatResetRelative(g5hIso),
            geminiWeeklyPct = gWeekly,
            geminiWeeklyReset = formatResetAbsolute(gWeeklyIso),
        )
        if (gWeekly != null || cWeekly != null || g5h != null || c5h != null) {
            val text = buildString {
                if (gWeekly != null) append("G ").append(gWeekly).append('%')
                if (cWeekly != null) {
                    if (isNotEmpty()) append(" · ")
                    append("C ").append(cWeekly).append('%')
                }
            }
            // 迟到的 agy 额度（切后端前发起、切完才回来）只进缓存，不改当前后端的 UI 状态
            if (Backends.activeId(context) == Backends.DEFAULT_ID) {
                main.post {
                    if (Backends.activeId(context) != Backends.DEFAULT_ID) return@post
                    quotaDetail = detail.copy(backend = Backends.DEFAULT_ID)
                    quota = text
                }
            }
            QuotaStore.record(context, detail)
            QuotaStore.cacheForAccount(context, activeAccountId, text)
            QuotaStore.saveBackendQuota(context, Backends.DEFAULT_ID, text, detail)
            notifyLowQuota(detail)
        }
    }

internal fun AgySession.openHttpConnection(urlStr: String): HttpURLConnection {
        val rawProxy = proxyUrl.trim()
        val conn = if (rawProxy.isNotEmpty()) {
            val normalized = if (rawProxy.contains("://")) rawProxy else "http://$rawProxy"
            val uri = runCatching { URI(normalized) }.getOrNull()
            val host = uri?.host
            val port = uri?.port ?: -1
            if (!host.isNullOrEmpty() && port > 0) {
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
                URL(urlStr).openConnection(proxy) as HttpURLConnection
            } else {
                URL(urlStr).openConnection() as HttpURLConnection
            }
        } else {
            URL(urlStr).openConnection() as HttpURLConnection
        }
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        return conn
    }

internal fun AgySession.detectTarCmd(): String? {
        val candidates = listOf(
            "/system/bin/tar",
            "toybox tar",
            "/data/adb/ksu/bin/busybox tar",
            "/data/adb/magisk/busybox tar",
            "/data/adb/apatch/bin/busybox tar",
        )
        for (cand in candidates) {
            val bin = cand.substringBefore(' ')
            val check = if (bin.startsWith("/")) {
                "[ -x ${shq(bin)} ] && echo OK"
            } else {
                "command -v ${shq(bin)} >/dev/null 2>&1 && echo OK"
            }
            val out = runCatching {
                val p = execSu(check)
                drainProcess(p, 30_000L).second
            }.getOrDefault("")
            if (out.contains("OK")) return cand
        }
        return null
    }

internal fun AgySession.sha512OfPath(path: String): String {
        val f = File(path)
        if (f.exists() && f.canRead()) {
            val direct = sha512Of(f)
            if (direct.isNotEmpty()) return direct
        }
        return runCatching {
            val p = execSu("sha512sum ${shq(path)} 2>/dev/null")
            val out = p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
            out.substringBefore(' ').trim()
        }.getOrDefault("")
    }

internal fun isValidSha512Hex(v: String?): Boolean {
    val s = v?.trim().orEmpty()
    return s.length == 128 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

/** 清单校验：sha512 必填且格式合法；binarySha512 可选，出现则必须格式合法。 */
internal fun manifestShaValid(sha512: String?, binarySha512: String?): Boolean {
    if (!isValidSha512Hex(sha512)) return false
    val bin = binarySha512?.trim().orEmpty()
    return bin.isEmpty() || isValidSha512Hex(bin)
}

/** 运行包允许的顶层条目（官方包只有 antigravity 单个二进制）。 */
private val TAR_ALLOWED_TOP_LEVEL = setOf("antigravity")

/** 校验 tar 成员名：禁止绝对路径、.. 穿越与白名单之外的条目；null 表示合法。 */
internal fun validateTarEntryName(name: String): String? {
    val raw = name.trim()
    if (raw.isEmpty()) return "空条目"
    if (raw.startsWith("/") || raw.startsWith("\\")) return "绝对路径：$raw"
    if (Regex("^[A-Za-z]:").containsMatchIn(raw)) return "盘符路径：$raw"
    val parts = raw.split('/', '\\')
    if (parts.any { it == ".." }) return "路径穿越：$raw"
    val norm = parts.filter { it.isNotEmpty() && it != "." }
    if (norm.isEmpty()) return null
    if (norm.first() !in TAR_ALLOWED_TOP_LEVEL) return "白名单之外的条目：$raw"
    return null
}

internal fun validateTarEntries(names: List<String>): String? {
    if (names.isEmpty()) return "压缩包为空"
    for (n in names) validateTarEntryName(n)?.let { return it }
    return null
}

private const val MAX_RUNTIME_EXTRACT_KB = 1_572_864L // 1.5 GiB

    /** 拉官方 manifest，下载 android_arm64 原生包并安装到 /data/local/tmp/agy/bin。 */
fun AgySession.downloadRuntime() {        if (initializing) return
        initializing = true
        downloadProgress = 0f
        initLog = "读取版本清单…"
        fun failDownload(msg: String) {
            main.post {
                initLog = msg
                downloadProgress = null
                initializing = false
            }
        }
        Thread {
            try {
                // 1. 拉取清单
                val manifestText = runCatching {
                    val conn = openHttpConnection(MANIFEST)
                    try {
                        val code = conn.responseCode
                        if (code !in 200..299) throw java.io.IOException("HTTP $code")
                        conn.inputStream.bufferedReader().readText()
                    } finally {
                        conn.disconnect()
                    }
                }.getOrElse {
                    failDownload("清单失败：" + (it.message ?: it.javaClass.simpleName))
                    return@Thread
                }
                val obj = runCatching { JSONObject(manifestText) }.getOrElse {
                    failDownload("清单失败：JSON 解析异常")
                    return@Thread
                }
                val ver = obj.optString("version")
                val url = obj.optString("url")
                if (url.isEmpty()) {
                    failDownload("清单失败：清单里没有下载地址")
                    return@Thread
                }
                // 压缩包 sha512 必填；binarySha512 可选（官方清单只有 sha512），出现则必须合法
                val expect = obj.optString("sha512").trim()
                val expectBinSha = obj.optString("binarySha512").trim()
                if (!manifestShaValid(expect, expectBinSha)) {
                    failDownload("清单校验失败：缺少有效的 sha512，或 binarySha512 格式非法")
                    return@Thread
                }

                // 2. 断点续传下载
                main.post { initLog = "下载 $ver…" }
                val part = File(context.cacheDir, "agy-cli.tgz.part")
                val tgz = File(context.cacheDir, "agy-cli.tgz")
                val existing = if (part.exists() && part.length() > 0L) part.length() else 0L
                val dlResult = runCatching {
                    val conn = openHttpConnection(url)
                    try {
                        if (existing > 0L) {
                            conn.setRequestProperty("Range", "bytes=$existing-")
                        }
                        val code = conn.responseCode
                        if (code == 416) {
                            part.delete()
                            throw java.io.IOException("HTTP 416（续传范围无效，已清理缓存请重试）")
                        }
                        if (code != 200 && code != 206) {
                            throw java.io.IOException("HTTP $code")
                        }
                        val append = (code == 206 && existing > 0L)
                        val totalBytes = if (append) {
                            val cr = conn.getHeaderField("Content-Range")
                            val fromHeader = cr?.substringAfter('/', "")?.toLongOrNull() ?: -1L
                            when {
                                fromHeader > 0L -> fromHeader
                                conn.contentLengthLong > 0L -> existing + conn.contentLengthLong
                                else -> -1L
                            }
                        } else {
                            conn.contentLengthLong
                        }
                        var downloaded = if (append) existing else 0L
                        var lastReportBytes = downloaded
                        var lastReportTime = System.currentTimeMillis()
                        conn.inputStream.use { input ->
                            FileOutputStream(part, append).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    val now = System.currentTimeMillis()
                                    if (downloaded - lastReportBytes >= 256L * 1024L || now - lastReportTime >= 500L) {
                                        lastReportBytes = downloaded
                                        lastReportTime = now
                                        val cur = downloaded
                                        if (totalBytes > 0L) {
                                            val prog = (cur.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                            val pct = (prog * 100f).toInt()
                                            val curMb = String.format(Locale.US, "%.1f", cur / 1_048_576.0)
                                            val totMb = String.format(Locale.US, "%.1f", totalBytes / 1_048_576.0)
                                            main.post {
                                                downloadProgress = prog
                                                initLog = "下载 ${pct}% · ${curMb}/${totMb} MB"
                                            }
                                        } else {
                                            val curMb = String.format(Locale.US, "%.1f", cur / 1_048_576.0)
                                            main.post {
                                                downloadProgress = 0f
                                                initLog = "下载 ${curMb} MB"
                                            }
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }
                        main.post { downloadProgress = 1f }
                    } finally {
                        conn.disconnect()
                    }
                    tgz.delete()
                    if (!part.renameTo(tgz)) {
                        part.copyTo(tgz, overwrite = true)
                        part.delete()
                    }
                }
                dlResult.onFailure {
                    failDownload("下载失败：" + (it.message ?: it.javaClass.simpleName))
                    return@Thread
                }

                // 3. 校验压缩包 sha512（清单已强制要求存在）
                main.post { initLog = "校验 sha512…" }
                val actual = sha512Of(tgz)
                if (!actual.equals(expect, ignoreCase = true)) {
                    tgz.delete()
                    failDownload("校验失败：包损坏或被篡改（期望 ${expect.take(12)}… 实际 ${actual.take(12)}…）")
                    return@Thread
                }

                // 4. 探测 tar，先列成员校验再解包
                main.post { initLog = "解包安装…" }
                val tarCmd = detectTarCmd()
                if (tarCmd == null) {
                    failDownload("解包失败：缺少 tar")
                    return@Thread
                }
                val agyRoot = RuntimeEnv.agyRoot()
                fun cleanupTmpDir() {
                    runCatching { execSu("rm -rf ${shq("$agyRoot/tmp")}/*").waitFor() }
                }
                val listP = execSu("$tarCmd -tzf ${shq(tgz.absolutePath)} 2>&1")
                val listOut = listP.inputStream.bufferedReader().readText()
                val listCode = listP.waitFor()
                if (listCode != 0) {
                    cleanupTmpDir()
                    failDownload("解包失败：无法读取压缩包清单（exit $listCode）")
                    return@Thread
                }
                val entryNames = listOut.lines().map { it.trim() }.filter { it.isNotEmpty() }
                validateTarEntries(entryNames)?.let { reason ->
                    cleanupTmpDir()
                    failDownload("解包失败：压缩包内容不安全（$reason）")
                    return@Thread
                }
                val unpackP = execSu(
                    "mkdir -p $agyRoot/bin $agyRoot/tmp && " +
                        "rm -rf $agyRoot/tmp/* && " +
                        "$tarCmd -xzf ${shq(tgz.absolutePath)} -C $agyRoot/tmp 2>&1",
                )
                val unpackOut = unpackP.inputStream.bufferedReader().readText()
                val unpackCode = unpackP.waitFor()
                if (unpackCode != 0) {
                    cleanupTmpDir()
                    failDownload("解包失败：" + unpackOut.trim().ifEmpty { "exit $unpackCode" }.take(160))
                    return@Thread
                }

                // 5. 解包后校验总大小与产物
                val sizeKb = runCatching {
                    val p = execSu("du -sk ${shq("$agyRoot/tmp")} 2>/dev/null | cut -f1")
                    p.inputStream.bufferedReader().readText().trim().toLongOrNull().also { p.waitFor() }
                }.getOrNull() ?: -1L
                if (sizeKb > MAX_RUNTIME_EXTRACT_KB) {
                    cleanupTmpDir()
                    failDownload("校验失败：解包后体积超限（${sizeKb / 1024} MB）")
                    return@Thread
                }
                val extracted = "$agyRoot/tmp/antigravity"
                val sizeP = execSu("if [ -f $extracted ]; then wc -c < $extracted; else echo -1; fi")
                val binSize = sizeP.inputStream.bufferedReader().readText().trim().toLongOrNull() ?: -1L
                sizeP.waitFor()
                if (binSize <= 100L * 1024L * 1024L || binSize > MAX_RUNTIME_EXTRACT_KB * 1024L) {
                    cleanupTmpDir()
                    failDownload("校验失败：解包产物不存在或大小异常（${binSize} 字节）")
                    return@Thread
                }
                if (expectBinSha.isNotEmpty()) {
                    main.post { initLog = "校验二进制 sha512…" }
                    val actualBinSha = sha512OfPath(extracted)
                    if (!actualBinSha.equals(expectBinSha, ignoreCase = true)) {
                        cleanupTmpDir()
                        failDownload("校验失败：二进制 sha512 不匹配（期望 ${expectBinSha.take(12)}… 实际 ${actualBinSha.take(12)}…）")
                        return@Thread
                    }
                }

                // 6. 备份旧版本并安装（失败回滚）
                val installCmd =
                    "if [ -f $NATIVE ]; then cp -f $NATIVE ${NATIVE}.bak; fi && " +
                        "cp -f $extracted $NATIVE && chmod 755 $NATIVE && " +
                        "[ -x $NATIVE ] && [ \$(wc -c < $NATIVE) -gt 104857600 ]"
                val installP = execSu(installCmd)
                val installOut = installP.inputStream.bufferedReader().readText()
                val installCode = installP.waitFor()
                if (installCode != 0) {
                    runCatching {
                        execSu("if [ -f ${NATIVE}.bak ]; then mv -f ${NATIVE}.bak $NATIVE && chmod 755 $NATIVE; fi").waitFor()
                    }
                    cleanupTmpDir()
                    failDownload("安装失败：" + installOut.trim().ifEmpty { "exit $installCode" }.take(160))
                    return@Thread
                }
                runCatching { execSu("rm -f ${NATIVE}.bak $extracted").waitFor() }
                main.post {
                    downloadProgress = null
                    initializing = false
                    refreshRuntime()
                    initLog = "已安装 $ver"
                    loadVersion()
                }
            } catch (t: Throwable) {
                failDownload("安装失败：" + (t.message ?: t.javaClass.simpleName))
            }
        }.start()
    }

    /** 让二进制自己更新（agy update），成功后刷新版本号。 */
fun AgySession.updateRuntime() {
        if (initializing) return
        initializing = true
        initLog = "更新中…"
        Thread {
            val out = runCatching {
                val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE update")
                drainProcess(p, 30_000L).second
            }.getOrElse { "失败：" + it.message }
            main.post {
                initLog = out.trim().ifEmpty { "已是最新" }.take(400)
                initializing = false
                loadVersion()
            }
        }.start()
    }

/** 运行时版本检查结果（官方 manifest 只读检查，不下载）。 */
sealed interface RuntimeUpdateResult {
    data class UpToDate(val latest: String) : RuntimeUpdateResult
    data class Available(val latest: String) : RuntimeUpdateResult
    data class Failed(val reason: String) : RuntimeUpdateResult
}

/** 拉官方 manifest 的 version 字段与当前 CLI 版本比较；只读不下载，走 openHttpConnection 以跟随代理设置。 */
internal fun AgySession.checkLatestRuntimeVersion(current: String): RuntimeUpdateResult {
    val rawCur = current.trim()
    if (rawCur.isEmpty()) return RuntimeUpdateResult.Failed("读不到当前运行时版本")
    val cur = Regex("\\d+(\\.\\d+)*").find(rawCur)?.value ?: rawCur
    return try {
        val conn = openHttpConnection(MANIFEST)
        try {
            val code = conn.responseCode
            if (code !in 200..299) return RuntimeUpdateResult.Failed("服务器返回 $code")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = runCatching { JSONObject(text) }.getOrElse {
                return RuntimeUpdateResult.Failed("清单解析异常")
            }
            val latest = obj.optString("version").trim()
            if (latest.isEmpty()) return RuntimeUpdateResult.Failed("清单里没有版本号")
            if (compareVersion(latest, cur) > 0) {
                RuntimeUpdateResult.Available(latest)
            } else {
                RuntimeUpdateResult.UpToDate(latest)
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Throwable) {
        RuntimeUpdateResult.Failed(e.message ?: "网络不可达")
    }
}

/** 检查运行时更新（官方 manifest）。结果写进 session 状态。 */
fun AgySession.checkRuntimeUpdate() {
    if (updateChecking || initializing) return
    updateChecking = true
    runtimeUpdateResult = null
    Thread {
        val cli = version.trim().ifBlank {
            context.getSharedPreferences("agy", 0).getString("cli_version", "").orEmpty().trim()
        }
        val r = checkLatestRuntimeVersion(cli)
        main.post {
            runtimeUpdateResult = r
            updateChecking = false
        }
    }.apply { isDaemon = true }.start()
}

internal fun AgySession.sha512Of(f: File): String = runCatching {
        val md = java.security.MessageDigest.getInstance("SHA-512")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

fun AgySession.initRuntime() = downloadRuntime()

fun AgySession.refreshRuntime() {
        // 自改版：用户刚在 KernelSU 里授完 Root 回来时，补拷主版的会话/设置（成功则需重开一次界面才生效）
        runCatching {
            if (DevSeed.maybeSeed(context)) {
                main.post { initLog = "已从主版同步会话与设置，重新打开 AGY 自改后生效" }
            }
        }
        repairTokenIfNeeded()
        runtimeReady = File(NATIVE).exists()
        // 免 root 环境不需要 su；这里反映「当前环境是否具备执行原生二进制的权限」
        suReady = RuntimeEnv.canExecNative() && File("/system/bin/su").exists()
        a11yReady = AgyAccessibilityService.isReady()
        bridgePort = PhoneBridgeServer.activePort
        val activeObj = AccountVault.readActiveToken()
        // 不只看文件在不在：access_token 只有 1 小时有效期，
        // 过期后若连不上 Google 就无法自动续期，此时文件仍在但实际不可用。
        credentialState = CredentialChecker.check()
        credentialEmail = if (credentialState != CredentialState.Missing) CredentialChecker.email() else ""
        // authReady 代表「真的能用」，过期不算就绪
        authReady = activeObj != null && credentialState == CredentialState.Valid
        activeAccountId = if (activeObj != null) AccountVault.activeAccountId() else null
        recordingFlow = AgyAccessibilityService.recording
    }


internal fun AgySession.execSu(cmd: String): Process = RuntimeEnv.exec(cmd)

fun AgySession.ensureWorkspaceDocs(host: String) {
    runCatching {
        val target = File(host, "AGENTS.md")
        val docVersion = "agyapp-workspace-doc v9"
        // 读现有内容：历史文件可能是 su 创建的 root:root 0600，App 进程（u0_aXXX）读不到，回落 su cat
        fun readDoc(f: File): String? {
            runCatching { f.readText() }.getOrNull()?.let { return it }
            if (!f.isFile) return null
            return runCatching {
                val p = execSu("cat " + shq(f.absolutePath))
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor()
                if (p.exitValue() == 0) out else null
            }.getOrNull()
        }
        // 写文件：优先直接写；失败（root:root 0600 之类）回落 su cp + chmod 644，后续 App 也能直接读
        fun writeDoc(f: File, content: String): Boolean {
            if (runCatching { f.writeText(content) }.isSuccess) return true
            val tmp = File(context.cacheDir, "doc_" + f.name)
            runCatching { tmp.writeText(content) }.onFailure {
                android.util.Log.w("agyapp", "ensureWorkspaceDocs: temp write failed ${f.absolutePath}: $it")
                return false
            }
            val code = runCatching {
                val dir = f.parentFile?.absolutePath ?: host
                val p = execSu(
                    "mkdir -p " + shq(dir) +
                        " && cp " + shq(tmp.absolutePath) + " " + shq(f.absolutePath) +
                        " && chmod 644 " + shq(f.absolutePath)
                )
                p.waitFor()
                p.exitValue()
            }.getOrElse { -1 }
            if (code != 0) android.util.Log.w("agyapp", "ensureWorkspaceDocs: su write failed ${f.absolutePath} exit=$code")
            return code == 0
        }
        // 各家 CLI 读的约定文件不同：Claude→CLAUDE.md、Gemini CLI→GEMINI.md、Qwen→QWEN.md
        // 不存在或还是旧模板（含 phone-ctl open 但不含 v2 标记）就镜像一份，用户自己改过的不动
        fun mirror() {
            listOf("CLAUDE.md", "GEMINI.md", "QWEN.md").forEach { name ->
                val f = File(host, name)
                val cur = if (f.isFile) readDoc(f) else null
                if (cur == null || (cur.contains("phone-ctl open") && !cur.contains(docVersion))) {
                    if (!writeDoc(f, AGENTS_MD)) {
                        android.util.Log.w("agyapp", "ensureWorkspaceDocs: mirror failed ${f.absolutePath}")
                    }
                }
            }
        }
        if (target.isFile) {
            val cur = readDoc(target)
            if (cur == null) {
                android.util.Log.w("agyapp", "ensureWorkspaceDocs: cannot read ${target.absolutePath}")
            } else if (cur.contains("phone-ctl open") && !cur.contains(docVersion)) {
                writeDoc(target, AGENTS_MD)
            }
            mirror()
            return
        }
        // 优先直接写（App 有 root 权限可直接落盘）；不可写再回落 su cp
        if (writeDoc(target, AGENTS_MD)) {
            mirror()
            return
        }
        android.util.Log.w("agyapp", "ensureWorkspaceDocs: failed to write ${target.absolutePath}")
    }.onFailure { android.util.Log.w("agyapp", "ensureWorkspaceDocs: $it") }
}

/** 官方 android_arm64 构建（bionic，可直接在 Android 跑，不需要 chroot）。落点随运行时环境切换。 */
internal val NATIVE: String get() = RuntimeEnv.nativeBin()
internal val HOME_DIR: String get() = RuntimeEnv.homeDir()
internal const val MANIFEST =
    "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json"
internal val SU_CANDIDATES = listOf("/system/bin/su", "/debug_ramdisk/su", "/system/xbin/su", "su")
internal fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

/** 通过 ACP 追加的系统提示：安全红线 + 手机操作规范。 */
internal val SYSTEM_APPEND = """
你运行在一台 Android 手机上，可以执行 shell 命令。
- 操作手机界面优先用 `phone-ctl`（见工作区 AGENTS.md）：`phone-ctl open/screen/click/tap/swipe/send/key` 等；没有 phone-ctl 时才用 `uiautomator dump /sdcard/ui.xml` + `input tap X Y`。
- 后台虚拟屏（不打断前台，系统设置允许时可用）：`phone-ctl vdisplay on` 后 `phone-ctl open/screen/tap/swipe` 自动作用于虚拟屏；`phone-ctl vdisplay status|off`。
- 看屏幕：`phone-ctl screen`（或 `screencap -p /sdcard/s.png` 再用 read_file 看图）。
- 可视化（硬要求）：需要直观展示数据/对比/流程/时间线时，必须直接在回复正文里用 ```webview 围栏包一段 HTML，客户端会在对话里直接渲染成可交互卡片；严禁为此写 .html 文件、严禁保存到 /sdcard/Download、严禁只给「打开 xxx」链接、不要为此执行任何命令或写文件工具。围栏语言写 `webview`，后面的数字是卡片高度 dp（120–900，默认 320），不是宽度，宽度自动适配屏幕；手机屏窄且支持深色模式，背景透明或低对比、字号 ≥12px；优先内联 SVG/CSS 或纯 JS 手绘（不依赖网络），用 ECharts/Chart.js CDN 时要有兜底。HTML 必须整段放在 ```webview 围栏内，严禁把 <!doctype html> / <html> 裸写在正文里（会被当成普通文字显示）；围栏可带标题（```webview 320 图表标题）；${PromptPolicy.TIMELINE_PREFERENCE}HTML 必须透明背景（html,body{background:transparent}），严禁给 body/容器写 #fff 或 white 底，正文字号不小于 12px。HTML 卡片配色/形状按 COUI：只用一个主色 #0080FF（深色 #1A8CFF）表语义，白卡无描边 24px 圆角、黑灰字、chip 中性底+选中主色浅底；不要多彩描边/彩色字。
- 结构化卡片（原生渲染，比 webview 更快）：结论文/预测可用 ```callout 围栏（第一行大字标题，@ 开头一行为标签，其余为说明）；两三个对象的对比用 ```compare 围栏（每行 `名称 | 规格摘要 | 结论标签 | 色调`，色调取 green/blue/orange/red/yellow 或留空）；列引用来源用 ```sources 围栏（每行 `标题 | 域名 | URL`）。这三种围栏里不要写 HTML。
- 生成式卡片（```ui 围栏，原生渲染，优先于 webview）：结构化回答用 ```ui 围栏输出 JSON（单个对象或对象数组，围栏内只写 JSON，禁止 HTML/JS）。字段：type / id / title / description / data / metadata / sources / status / actions。可用 type：hero（结论）、statistic（指标）、comparison（对比）、timeline（时间线）、prediction（预测）、chart（图表，data:{chartType:bar|line|area|pie|scatter, labels:[], series:[{name,values:[]}], unit}）、research（研究）、progress（进度）、warning（风险）、expandable（折叠详情）、sources（来源）、recommendation（推荐）、action（操作）、profile（资料）、ranking（排行）、feature（功能）、code（代码）、file（文件）、media（媒体）、summary（总结）、bento（组合模块）、dashboard（仪表盘）、evidence（证据）、proscons（优缺点）、decision（决策）、workflow（流程）、calendar（日程）、table（表格 data:{columns:[],rows:[[]]}）、map（地点）、form（表单）。卡片数量按复杂度：简单问答不用卡片；普通 1–2 张；复杂 3–6 张。所有数字、价格、来源必须来自真实数据或联网结果，没有就明说没有；预测类 status/sources 与 kind 必须标清「官方/事实/AI 推测」。卡片之间按关联组合（如 hero+chart+research 报告式、comparison+ranking 对比式、timeline+progress 进度式）。**${PromptPolicy.UI_CARD_RULES}** **有 render_cards 工具时优先调用它传卡片 JSON（参数 json；校验错误会返回提示，按提示修正重试）；调用成功后不要在正文重复输出 JSON/HTML。没有该工具时才手写 ```ui 围栏。**
- 删改文件前先说明影响；只做被要求的事。
""".trimIndent()

internal val AGENTS_MD = """
<!-- agyapp-workspace-doc v9 -->
# 工作区约定

- 先读 README / docs 再动手；改动前说明计划，改完说明改了哪些文件。
- 只做被要求的事，不要顺手重构无关代码。
- 命令在手机上直接执行（Android shell / toybox），没有 bash 就用 sh。

## 操作这台手机（优先使用内置 `phone-ctl` 控机工具）

- 打开应用（按桌面中文名或包名，宽屏自动分屏到右半屏）：`phone-ctl open <应用名或包名>`
- 查看当前画面与带编号控件：`phone-ctl screen`（常规文字页直接按 `UI_NODES` 编号操作，无需看图）
- 多步本地连招：`phone-ctl flow "open:应用名 -> click:按钮 -> send:消息内容"`
- 按文字查找并点击：`phone-ctl find-click [--back|--scroll] <文字>`
- 单步操作：`phone-ctl click <编号>` / `phone-ctl type <编号> <中文>` / `phone-ctl send <编号> <中文>` / `phone-ctl send-any <中文>` / `phone-ctl tap <x> <y>` / `phone-ctl swipe <x1> <y1> <x2> <y2>` / `phone-ctl key <BACK|HOME|ENTER>`
- 系统直达：`phone-ctl goto url <网址>` / `phone-ctl goto alarm <时> <分> [标签]` / `phone-ctl goto settings <wifi|bt|display|sound|battery|apps|accessibility>`
- 纯图标/图片看不清时：`phone-ctl look "<要找的目标>"`（或用 read_file 查看 `PATH=...` 标号截图）
- 敏感操作确认：`phone-ctl ask "<说明>"`（收到 `APPROVED` 再执行）
- 后台虚拟屏（不打断前台）：先 `phone-ctl vdisplay on` 打开（需要设置里「后台虚拟屏执行」已允许），之后 `phone-ctl open / screen / tap / swipe / click / send / type` 全部自动作用在虚拟屏上；`phone-ctl vdisplay status` 查看、`phone-ctl vdisplay off` 关闭。

## 可视化：在回复里内嵌 WebView 图表（硬要求）

聊到数据、对比、流程、时间线、结构图这类内容时，别只用文字和表格——必须直接在回复正文里用 ```webview 围栏把图画出来，用户在聊天里直接看到可交互图表：

```webview 320
<!doctype html><html><head><meta charset="utf-8"></head><body style="margin:0;background:transparent;color:#333;font-family:sans-serif;font-size:13px">在此写完整 HTML（内联样式；可内联 SVG 或纯 JS 手绘，不依赖网络）</body></html>
```

- 必须写在回复正文的 ```webview 围栏里；严禁为此写 .html 文件、严禁保存到 /sdcard/Download、严禁只给「打开 xxx」链接、不要为此调用任何命令或写文件工具。HTML 必须整段放在 ```webview 围栏内，严禁把 <!doctype html> / <html> 裸写在正文里（会被当成普通文字显示）；流程/步骤类内容优先用 ```ui workflow JSON 而不是 HTML。
- 围栏语言写 `webview`，后面的数字是卡片高度 dp（120–900，默认 320），不是宽度，宽度自动适配屏幕。
- 手机屏窄、深色模式：背景透明或低对比，字号 ≥12px。HTML 只留给 ```ui 表达不了的自绘图表；围栏可带标题（```webview 320 图表标题）；HTML 必须透明背景（html,body{background:transparent}），严禁给 body/容器写 #fff 或 white 底，正文字号不小于 12px。
- 优先内联 SVG/CSS 或纯 JS 手绘（不依赖网络）；用 ECharts/Chart.js CDN 时要有兜底。
- 一段回复 1–2 张图即可，只在确实帮助理解时用。
- HTML 卡片配色/形状按 COUI：只用一个主色 #0080FF（深色 #1A8CFF）表语义，白卡无描边 24px 圆角、黑灰字、chip 中性底+选中主色浅底；不要多彩描边/彩色字。

## 原生卡片围栏：callout / compare / sources

这三种围栏由客户端原生渲染（比 webview 更快），流式中也能直接出卡片，围栏里不要写 HTML：

- 结论卡 ```callout：第一行是大字标题；以 @ 开头的行为标签（多个用 · 连接）；其余行为说明。

```callout
最终结论一句话
@高置信
这里是补充说明，可以多行。
```

- 对比卡 ```compare：每行 `名称 | 规格摘要 | 结论标签 | 色调`，色调取 green/blue/orange/red/yellow 或留空。

```compare
方案 A | 延迟 20ms，成本低 | 推荐 | green
方案 B | 吞吐更高，部署复杂 | 备选 | blue
```

- 来源卡 ```sources：每行 `标题 | 域名 | URL`（URL 可省）。

```sources
官方公告 | example.com | https://example.com/notice
技术文档 | docs.example.com | https://docs.example.com/guide
```

## 生成式卡片（```ui 围栏）

结构化回答用 ```ui 围栏输出 JSON（单个对象或对象数组，围栏内只写 JSON，禁止 HTML/JS）。字段：type / id / title / description / data / metadata / sources / status / actions。

可用 type：hero（结论）、statistic（指标）、comparison（对比）、timeline（时间线）、prediction（预测）、chart（图表，data:{chartType:bar|line|area|pie|scatter, labels:[], series:[{name,values:[]}], unit}）、research（研究）、progress（进度）、warning（风险）、expandable（折叠详情）、sources（来源）、recommendation（推荐）、action（操作）、profile（资料）、ranking（排行）、feature（功能）、code（代码）、file（文件）、media（媒体）、summary（总结）、bento（组合模块）、dashboard（仪表盘）、evidence（证据）、proscons（优缺点）、decision（决策）、workflow（流程）、calendar（日程）、table（表格 data:{columns:[],rows:[[]]}）、map（地点）、form（表单）。

- 卡片数量按复杂度：简单问答不用卡片；普通 1–2 张；复杂 3–6 张。
- 所有数字、价格、来源必须来自真实数据或联网结果，没有就明说没有；预测类必须标清「官方/事实/AI 推测」。
- ${PromptPolicy.UI_CARD_RULES}
- ${PromptPolicy.TIMELINE_PREFERENCE}
- 有 render_cards 工具时优先调用它传卡片 JSON（参数 json；校验错误会返回提示，按提示修正重试）；调用成功后不要在正文重复输出 JSON/HTML。没有该工具时才手写 ```ui 围栏。
- 卡片之间按关联组合（如 hero+chart+research 报告式、comparison+ranking 对比式、timeline+progress 进度式）。

```ui
{
  "type": "comparison",
  "title": "方案对比",
  "data": {
    "items": [
      {"name": "方案 A", "summary": "延迟 20ms，成本低", "tag": "推荐", "tone": "green"},
      {"name": "方案 B", "summary": "吞吐更高，部署复杂", "tag": "备选", "tone": "blue"}
    ]
  }
}
```

```ui
{
  "type": "chart",
  "title": "近 7 日访问量",
  "data": {
    "chartType": "bar",
    "labels": ["周一", "周二", "周三"],
    "series": [{"name": "访问量", "values": [120, 180, 150]}],
    "unit": "次"
  }
}
```

""".trimIndent()

fun AgySession.exportArtifact(path: String) {
    Thread {
        val f = File(path)
        val out = runCatching {
            writeBytesToDownloads(
                context,
                f.name,
                java.net.URLConnection.guessContentTypeFromName(f.name) ?: "application/octet-stream",
                f.readBytes(),
            )
        }
        main.post {
            initLog = out.fold(
                onSuccess = { "已导出到下载目录：$it" },
                onFailure = { "导出失败：$path（${it.message ?: it.javaClass.simpleName}）" },
            )
        }
    }.start()
}


/** 额度低于阈值（默认 20%）时发一条通知，6 小时内不重复提醒。 */
internal fun AgySession.notifyLowQuota(detail: QuotaDetail) {
    val threshold = context.getSharedPreferences("agy", 0).getInt("quota_low_threshold", 20)
    val candidates = listOf(
        Triple("Gemini 5 小时", detail.gemini5hPct, detail.gemini5hReset),
        Triple("Gemini 每周", detail.geminiWeeklyPct, detail.geminiWeeklyReset),
        Triple("Claude / GPT 5 小时", detail.claude5hPct, detail.claude5hReset),
        Triple("Claude / GPT 每周", detail.claudeWeeklyPct, detail.claudeWeeklyReset),
        Triple("Codex 5 小时", detail.codex5hPct, detail.codex5hReset),
        Triple("Codex 每周", detail.codexWeeklyPct, detail.codexWeeklyReset),
        Triple("Claude 5 小时", detail.cc5hPct, detail.cc5hReset),
        Triple("Claude 每周", detail.ccWeeklyPct, detail.ccWeeklyReset),
    ).filter { it.second != null }
    val worst = candidates.minByOrNull { it.second ?: 100 } ?: return
    val pct = worst.second ?: return
    if (pct >= threshold) return
    if (!QuotaStore.claimLowQuotaNotification(context)) return
    val body = buildString {
        append(worst.first).append(" 剩余 ").append(pct).append('%')
        if (worst.third.isNotBlank()) append("，").append(worst.third)
    }
    RunService.notifyQuota(context, "模型额度偏低", body)
}

/** 额度一句话摘要（切号提示用）：取最紧的一组，带重置时间。 */
internal fun AgySession.quotaOneLine(): String {
    val d = quotaDetail
    val items = listOfNotNull(
        d.geminiWeeklyPct?.let { Triple("Gemini 每周", it, d.geminiWeeklyReset) },
        d.gemini5hPct?.let { Triple("Gemini 5 小时", it, d.gemini5hReset) },
        d.claudeWeeklyPct?.let { Triple("Claude / GPT 每周", it, d.claudeWeeklyReset) },
        d.claude5hPct?.let { Triple("Claude / GPT 5 小时", it, d.claude5hReset) },
        d.codexWeeklyPct?.let { Triple("Codex 每周", it, d.codexWeeklyReset) },
        d.codex5hPct?.let { Triple("Codex 5 小时", it, d.codex5hReset) },
        d.ccWeeklyPct?.let { Triple("Claude 每周", it, d.ccWeeklyReset) },
        d.cc5hPct?.let { Triple("Claude 5 小时", it, d.cc5hReset) },
    )
    if (items.isEmpty()) return quota.ifBlank { "" }
    return items.joinToString(" · ") { (name, pct, reset) ->
        if (reset.isNotBlank()) "$name $pct%（$reset）" else "$name $pct%"
    }
}
