package com.agyapp.client

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** 一次模型调用的用量记录。 */
data class UsageRecord(
    val ts: Long,
    val backendId: String,
    val backendLabel: String,
    val model: String,
    val elapsedMs: Long,
    val promptChars: Int,
    val replyChars: Int,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
)

/** 按「后端 · 模型」聚合后的用量摘要。 */
data class UsageSummary(
    val backendId: String,
    val backendLabel: String,
    val model: String,
    val count: Int,
    val totalElapsedMs: Long,
    val avgElapsedMs: Long,
    val totalReplyChars: Int,
    val lastTs: Long,
    val totalPromptTokens: Int = 0,
    val totalCompletionTokens: Int = 0,
    val totalTokens: Int = 0,
)

/**
 * 本地用量统计：只记录调用次数、耗时、提示/回复字符数，不保存消息内容。
 * 存在 agy prefs 的 usage_records（JSON 数组），最多保留最近 [MAX_RECORDS] 条。
 */
object UsageStats {
    private const val PREFS = "agy"
    private const val KEY = "usage_records"
    private const val KEY_BUDGET = "usage_budget"
    private const val KEY_BAD = "usage_records.bad"
    const val MAX_RECORDS = 200

    /** record 的读改写全在单线程执行器里串行执行，避免主线程编解码与并发覆盖。 */
    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "usage-stats").apply { isDaemon = true }
    }

    internal fun encode(records: List<UsageRecord>): String {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject()
                    .put("ts", r.ts)
                    .put("backendId", r.backendId)
                    .put("backendLabel", r.backendLabel)
                    .put("model", r.model)
                    .put("elapsedMs", r.elapsedMs)
                    .put("promptChars", r.promptChars)
                    .put("replyChars", r.replyChars)
                    .put("promptTokens", r.promptTokens)
                    .put("completionTokens", r.completionTokens)
                    .put("totalTokens", r.totalTokens),
            )
        }
        return arr.toString()
    }

    internal fun decode(raw: String): List<UsageRecord> = decodeWithStatus(raw).first

    /** 返回 (记录列表, 外层 JSON 是否损坏)；单条坏数据跳过，不影响其它条目。 */
    private fun decodeWithStatus(raw: String): Pair<List<UsageRecord>, Boolean> {
        if (raw.isBlank()) return emptyList<UsageRecord>() to false
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList<UsageRecord>() to true
        val out = ArrayList<UsageRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rec = runCatching {
                UsageRecord(
                    ts = o.optLong("ts", 0L),
                    backendId = o.optString("backendId", ""),
                    backendLabel = o.optString("backendLabel", ""),
                    model = o.optString("model", ""),
                    elapsedMs = o.optLong("elapsedMs", 0L),
                    promptChars = o.optInt("promptChars", 0),
                    replyChars = o.optInt("replyChars", 0),
                    promptTokens = o.optInt("promptTokens", 0),
                    completionTokens = o.optInt("completionTokens", 0),
                    totalTokens = o.optInt("totalTokens", 0),
                )
            }.getOrNull() ?: continue
            out.add(rec)
        }
        return out to false
    }

    internal fun appendCapped(records: List<UsageRecord>, rec: UsageRecord): List<UsageRecord> {
        val next = records + rec
        return if (next.size > MAX_RECORDS) next.takeLast(MAX_RECORDS) else next
    }

    internal fun summarize(records: List<UsageRecord>, sinceMs: Long): List<UsageSummary> {
        return records
            .filter { it.ts >= sinceMs }
            .groupBy { it.backendId to it.model }
            .map { (key, list) ->
                val total = list.sumOf { it.elapsedMs }
                UsageSummary(
                    backendId = key.first,
                    backendLabel = list.last().backendLabel,
                    model = key.second,
                    count = list.size,
                    totalElapsedMs = total,
                    avgElapsedMs = if (list.isEmpty()) 0L else total / list.size,
                    totalReplyChars = list.sumOf { it.replyChars },
                    lastTs = list.maxOf { it.ts },
                    totalPromptTokens = list.sumOf { it.promptTokens },
                    totalCompletionTokens = list.sumOf { it.completionTokens },
                    totalTokens = list.sumOf { if (it.totalTokens > 0) it.totalTokens else it.promptTokens + it.completionTokens },
                )
            }
            .sortedByDescending { it.lastTs }
    }

    /** 按天聚合调用次数：返回 days 天（从早到晚，yyyy-MM-dd → 条数）。纯函数，可单测。 */
    internal fun groupByDay(
        records: List<UsageRecord>,
        days: Int,
        now: Long = System.currentTimeMillis(),
        tz: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): List<Pair<String, Int>> {
        val n = days.coerceAtLeast(1)
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = tz }
        val cal = java.util.Calendar.getInstance(tz).apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -(n - 1))
        }
        val keys = ArrayList<String>(n)
        for (i in 0 until n) {
            keys.add(fmt.format(cal.time))
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        val counts = HashMap<String, Int>()
        for (r in records) {
            val k = fmt.format(java.util.Date(r.ts))
            counts[k] = (counts[k] ?: 0) + 1
        }
        return keys.map { it to (counts[it] ?: 0) }
    }

    /** 今天的调用次数（纯函数，可单测）。 */
    internal fun todayCount(
        records: List<UsageRecord>,
        now: Long = System.currentTimeMillis(),
        tz: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): Int {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = tz }
        val today = fmt.format(java.util.Date(now))
        return records.count { fmt.format(java.util.Date(it.ts)) == today }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, 0)

    fun list(ctx: Context): List<UsageRecord> {
        val raw = sp(ctx).getString(KEY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        val (records, corrupt) = decodeWithStatus(raw)
        if (corrupt) {
            runCatching {
                sp(ctx).edit().putString(KEY_BAD, raw).remove(KEY).apply()
                Log.w("UsageStats", "用量记录损坏，原始 JSON 已备份到 $KEY_BAD")
            }
            return emptyList()
        }
        return records
    }

    fun record(ctx: Context, rec: UsageRecord) {
        val appCtx = runCatching { ctx.applicationContext }.getOrNull() ?: ctx
        val task = Runnable {
            synchronized(lock) {
                runCatching {
                    val next = appendCapped(list(appCtx), rec)
                    sp(appCtx).edit().putString(KEY, encode(next)).apply()
                }.onFailure { Log.w("UsageStats", "record failed: ${it.message}") }
            }
        }
        try {
            worker.execute(task)
        } catch (t: Throwable) {
            task.run()
        }
    }

    fun summary(ctx: Context, days: Int): List<UsageSummary> {
        val since = System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L
        return summarize(list(ctx), since)
    }

    fun clear(ctx: Context) {
        synchronized(lock) { sp(ctx).edit().remove(KEY).apply() }
    }

    fun byDay(ctx: Context, days: Int): List<Pair<String, Int>> = groupByDay(list(ctx), days)

    fun todayCount(ctx: Context): Int = todayCount(list(ctx))

    /** 每日调用条数预算；0 表示关闭告警。 */
    fun usageBudget(ctx: Context): Int = sp(ctx).getInt(KEY_BUDGET, 0)

    fun setUsageBudget(ctx: Context, n: Int) {
        sp(ctx).edit().putInt(KEY_BUDGET, n.coerceAtLeast(0)).apply()
    }
}
