package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一次额度采样：时间 + 两个分组每周余量（百分比）与 5 小时余量。 */
internal data class QuotaPoint(
    val t: Long,
    val gWeekly: Int?,
    val cWeekly: Int?,
    val g5: Int? = null,
    val c5: Int? = null,
)

/**
 * 额度相关的本地记录：采样历史（趋势图用）、按账号缓存的上次额度（切号参考用）、
 * 低额度通知节流。全部落在 `agy` SharedPreferences 里，和别的偏好分开存也行，但放一起省事。
 */
internal object QuotaStore {
    private const val PREFS = "agy"
    private const val KEY_HISTORY = "quota_history"
    private const val KEY_CACHE = "quota_cache"
    private const val KEY_LOW_NOTIFIED = "quota_low_notified_at"
    private const val MAX_POINTS = 400
    private const val KEEP_MS = 14L * 24 * 3600 * 1000
    private const val MIN_INTERVAL_MS = 5L * 60 * 1000

    fun record(ctx: Context, d: QuotaDetail) {
        val g = d.geminiWeeklyPct ?: return
        val c = d.claudeWeeklyPct
        val list = loadHistory(ctx).toMutableList()
        val now = System.currentTimeMillis()
        if (list.isNotEmpty() && now - list.last().t < MIN_INTERVAL_MS) {
            list[list.size - 1] = QuotaPoint(now, g, c, d.gemini5hPct, d.claude5hPct)
        } else {
            list.add(QuotaPoint(now, g, c, d.gemini5hPct, d.claude5hPct))
        }
        val cutoff = now - KEEP_MS
        val kept = list.filter { it.t >= cutoff }.takeLast(MAX_POINTS)
        val arr = JSONArray()
        kept.forEach { p ->
            arr.put(
                JSONObject()
                    .put("t", p.t)
                    .put("g", p.gWeekly ?: JSONObject.NULL)
                    .put("c", p.cWeekly ?: JSONObject.NULL)
                    .put("g5", p.g5 ?: JSONObject.NULL)
                    .put("c5", p.c5 ?: JSONObject.NULL),
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun loadHistory(ctx: Context): List<QuotaPoint> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HISTORY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        QuotaPoint(
                            t = o.optLong("t"),
                            gWeekly = o.optIntOrNull("g"),
                            cWeekly = o.optIntOrNull("c"),
                            g5 = o.optIntOrNull("g5"),
                            c5 = o.optIntOrNull("c5"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 按账号缓存最近一次拿到的额度摘要（"G 100% · C 100%"）。 */
    fun cacheForAccount(ctx: Context, accountId: String?, quotaText: String) {
        if (accountId.isNullOrBlank() || quotaText.isBlank()) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val o = runCatching { JSONObject(prefs.getString(KEY_CACHE, "{}") ?: "{}") }.getOrDefault(JSONObject())
        o.put(accountId, quotaText)
        prefs.edit().putString(KEY_CACHE, o.toString()).apply()
    }

    fun cachedQuota(ctx: Context, accountId: String): String {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CACHE, null) ?: return ""
        return runCatching { JSONObject(raw).optString(accountId, "") }.getOrDefault("")
    }

    // ---------- 按后端缓存最近一次额度（切后端时立即显示上次拿到的，再后台刷新） ----------

    private const val KEY_BACKEND_CACHE = "quota_backend_cache"

    private fun detailToJson(d: QuotaDetail): JSONObject = JSONObject()
        .put("claude5hPct", d.claude5hPct ?: JSONObject.NULL)
        .put("claude5hReset", d.claude5hReset)
        .put("claudeWeeklyPct", d.claudeWeeklyPct ?: JSONObject.NULL)
        .put("claudeWeeklyReset", d.claudeWeeklyReset)
        .put("gemini5hPct", d.gemini5hPct ?: JSONObject.NULL)
        .put("gemini5hReset", d.gemini5hReset)
        .put("geminiWeeklyPct", d.geminiWeeklyPct ?: JSONObject.NULL)
        .put("geminiWeeklyReset", d.geminiWeeklyReset)
        .put("codex5hPct", d.codex5hPct ?: JSONObject.NULL)
        .put("codex5hReset", d.codex5hReset)
        .put("codexWeeklyPct", d.codexWeeklyPct ?: JSONObject.NULL)
        .put("codexWeeklyReset", d.codexWeeklyReset)
        .put("codexPlan", d.codexPlan)
        .put("cc5hPct", d.cc5hPct ?: JSONObject.NULL)
        .put("cc5hReset", d.cc5hReset)
        .put("ccWeeklyPct", d.ccWeeklyPct ?: JSONObject.NULL)
        .put("ccWeeklyReset", d.ccWeeklyReset)
        .put("ccSonnetWeeklyPct", d.ccSonnetWeeklyPct ?: JSONObject.NULL)
        .put("backend", d.backend)

    private fun optPct(o: JSONObject, key: String): Int? =
        if (!o.has(key) || o.isNull(key)) null else o.optInt(key, -1).takeIf { it in 0..100 }

    private fun detailFromJson(o: JSONObject): QuotaDetail = QuotaDetail(
        claude5hPct = optPct(o, "claude5hPct"),
        claude5hReset = o.optString("claude5hReset"),
        claudeWeeklyPct = optPct(o, "claudeWeeklyPct"),
        claudeWeeklyReset = o.optString("claudeWeeklyReset"),
        gemini5hPct = optPct(o, "gemini5hPct"),
        gemini5hReset = o.optString("gemini5hReset"),
        geminiWeeklyPct = optPct(o, "geminiWeeklyPct"),
        geminiWeeklyReset = o.optString("geminiWeeklyReset"),
        codex5hPct = optPct(o, "codex5hPct"),
        codex5hReset = o.optString("codex5hReset"),
        codexWeeklyPct = optPct(o, "codexWeeklyPct"),
        codexWeeklyReset = o.optString("codexWeeklyReset"),
        codexPlan = o.optString("codexPlan"),
        cc5hPct = optPct(o, "cc5hPct"),
        cc5hReset = o.optString("cc5hReset"),
        ccWeeklyPct = optPct(o, "ccWeeklyPct"),
        ccWeeklyReset = o.optString("ccWeeklyReset"),
        ccSonnetWeeklyPct = optPct(o, "ccSonnetWeeklyPct"),
        backend = o.optString("backend").ifEmpty { Backends.DEFAULT_ID },
    )

    fun saveBackendQuota(ctx: Context, backendId: String, text: String, detail: QuotaDetail) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = runCatching { JSONObject(prefs.getString(KEY_BACKEND_CACHE, null) ?: "{}") }.getOrDefault(JSONObject())
        root.put(backendId, JSONObject().put("text", text).put("detail", detailToJson(detail)))
        prefs.edit().putString(KEY_BACKEND_CACHE, root.toString()).apply()
    }

    /** 取某后端上次缓存的 (摘要文本, 明细)；没有缓存返回 null。 */
    fun backendQuota(ctx: Context, backendId: String): Pair<String, QuotaDetail>? {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BACKEND_CACHE, null) ?: return null
        val o = runCatching { JSONObject(raw).optJSONObject(backendId) }.getOrNull() ?: return null
        return o.optString("text", "") to detailFromJson(o.optJSONObject("detail") ?: JSONObject())
    }

    /** 低额度通知节流：返回 true 表示这次可以发通知。 */
    fun claimLowQuotaNotification(ctx: Context, cooldownMs: Long = 6L * 3600 * 1000): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LOW_NOTIFIED, 0L)
        val now = System.currentTimeMillis()
        if (now - last < cooldownMs) return false
        prefs.edit().putLong(KEY_LOW_NOTIFIED, now).apply()
        return true
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key, -1).takeIf { it in 0..100 }
}
