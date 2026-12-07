package com.agyapp.client

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID

/**
 * 定时任务调度器：解析 5 段标准 cron 表达式，通过 AlarmManager 注册唤醒闹钟，
 * 并负责任务与待执行提示词的本地持久化及防重入保护。
 */
object CronScheduler {

    const val ACTION_CRON_FIRE = "com.agyapp.client.CRON_FIRE"
    const val EXTRA_TASK_ID = "task_id"

    private const val CRON_FILE = "cron_tasks.json"
    private const val PENDING_FILE = "pending_cron.json"
    private const val DEDUP_WINDOW_MS = 59_000L

    data class CronExpr(
        val minutes: Set<Int>,
        val hours: Set<Int>,
        val daysOfMonth: Set<Int>,
        val months: Set<Int>,
        val daysOfWeek: Set<Int>,
    )

    fun parse(schedule: String): CronExpr? {
        val parts = schedule.trim().split(Regex("\\s+"))
        if (parts.size != 5) return null
        val minutes = parseField(parts[0], 0, 59) ?: return null
        val hours = parseField(parts[1], 0, 23) ?: return null
        val daysOfMonth = parseField(parts[2], 1, 31) ?: return null
        val months = parseField(parts[3], 1, 12) ?: return null
        val daysOfWeek = parseField(parts[4], 0, 7)?.map { if (it == 7) 0 else it }?.toSet() ?: return null
        if (minutes.isEmpty() || hours.isEmpty() || daysOfMonth.isEmpty() || months.isEmpty() || daysOfWeek.isEmpty()) {
            return null
        }
        return CronExpr(minutes, hours, daysOfMonth, months, daysOfWeek)
    }

    private fun parseField(field: String, min: Int, max: Int): Set<Int>? {
        val result = LinkedHashSet<Int>()
        for (token in field.split(',')) {
            val part = token.trim()
            if (part.isEmpty()) return null
            val stepSplit = part.split('/')
            if (stepSplit.size > 2) return null
            val step = if (stepSplit.size == 2) {
                stepSplit[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
            } else {
                1
            }
            val rangePart = stepSplit[0]
            when {
                rangePart == "*" -> {
                    var v = min
                    while (v <= max) {
                        result.add(v)
                        v += step
                    }
                }
                rangePart.contains('-') -> {
                    val bounds = rangePart.split('-')
                    if (bounds.size != 2) return null
                    val start = bounds[0].toIntOrNull() ?: return null
                    val end = bounds[1].toIntOrNull() ?: return null
                    if (start < min || end > max || start > end) return null
                    var v = start
                    while (v <= end) {
                        result.add(v)
                        v += step
                    }
                }
                else -> {
                    val single = rangePart.toIntOrNull() ?: return null
                    if (single < min || single > max) return null
                    if (stepSplit.size == 2) {
                        var v = single
                        while (v <= max) {
                            result.add(v)
                            v += step
                        }
                    } else {
                        result.add(single)
                    }
                }
            }
        }
        return result
    }

    /**
     * 本地时区计算下一次触发时间戳（至少从下一分钟开始匹配，最多扫描 366 天）。
     */
    fun nextTrigger(schedule: String, fromMillis: Long = System.currentTimeMillis()): Long? {
        val expr = parse(schedule) ?: return null
        val cal = Calendar.getInstance().apply {
            timeInMillis = fromMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, 1)
        }
        val limitMillis = fromMillis + 366L * 24L * 60L * 60L * 1000L
        while (cal.timeInMillis <= limitMillis) {
            val month = cal.get(Calendar.MONTH) + 1
            if (month !in expr.months) {
                cal.add(Calendar.MONTH, 1)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                continue
            }
            val dom = cal.get(Calendar.DAY_OF_MONTH)
            val dow = cal.get(Calendar.DAY_OF_WEEK) - 1 // Calendar.SUNDAY(1) -> 0
            if (dom !in expr.daysOfMonth || dow !in expr.daysOfWeek) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                continue
            }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour !in expr.hours) {
                cal.add(Calendar.HOUR_OF_DAY, 1)
                cal.set(Calendar.MINUTE, 0)
                continue
            }
            val minute = cal.get(Calendar.MINUTE)
            if (minute !in expr.minutes) {
                cal.add(Calendar.MINUTE, 1)
                continue
            }
            return cal.timeInMillis
        }
        return null
    }

    fun schedule(ctx: Context, task: CronTask): Boolean {
        cancel(ctx, task.id)
        if (!task.enabled) return false
        val next = nextTrigger(task.schedule) ?: return false
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = buildPendingIntent(ctx, task.id)
        return runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            }
            true
        }.getOrDefault(false)
    }

    fun cancel(ctx: Context, taskId: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildPendingIntent(ctx, taskId)
        runCatching {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildPendingIntent(ctx: Context, taskId: String): PendingIntent {
        val intent = Intent(ctx, CronReceiver::class.java).apply {
            action = ACTION_CRON_FIRE
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun loadTasksFromDisk(ctx: Context): List<CronTask> {
        val f = File(ctx.filesDir, CRON_FILE)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            val list = ArrayList<CronTask>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifEmpty { UUID.randomUUID().toString() }
                val schedule = o.optString("schedule").trim()
                val prompt = o.optString("prompt").trim()
                val enabled = o.optBoolean("enabled", true)
                val lastRunAt = o.optLong("lastRunAt", 0L)
                if (schedule.isNotEmpty() && prompt.isNotEmpty()) {
                    list.add(CronTask(id, schedule, prompt, enabled, lastRunAt))
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveTasksToDisk(ctx: Context, list: List<CronTask>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { t ->
                arr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("schedule", t.schedule)
                        .put("prompt", t.prompt)
                        .put("enabled", t.enabled)
                        .put("lastRunAt", t.lastRunAt),
                )
            }
            File(ctx.filesDir, CRON_FILE).writeText(arr.toString())
        }
    }

    fun rescheduleAll(ctx: Context) {
        loadTasksFromDisk(ctx).filter { it.enabled }.forEach { task ->
            schedule(ctx, task)
        }
    }

    fun onFired(ctx: Context, taskId: String): CronTask? {
        val tasks = loadTasksFromDisk(ctx)
        val idx = tasks.indexOfFirst { it.id == taskId && it.enabled }
        if (idx < 0) return null
        val task = tasks[idx]
        val now = System.currentTimeMillis()
        if (now - task.lastRunAt < DEDUP_WINDOW_MS) return null
        val updated = task.copy(lastRunAt = now)
        val newList = tasks.toMutableList().apply { set(idx, updated) }
        saveTasksToDisk(ctx, newList)
        schedule(ctx, updated)
        return updated
    }

    fun savePendingPrompt(ctx: Context, prompt: String) {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty()) return
        runCatching {
            val f = File(ctx.filesDir, PENDING_FILE)
            val arr = if (f.exists()) runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray()) else JSONArray()
            arr.put(cleaned)
            f.writeText(arr.toString())
        }
    }

    fun consumePendingPrompts(ctx: Context): List<String> {
        val f = File(ctx.filesDir, PENDING_FILE)
        if (!f.exists()) return emptyList()
        val list = runCatching {
            val arr = JSONArray(f.readText())
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val p = arr.optString(i).trim()
                if (p.isNotEmpty()) out.add(p)
            }
            out
        }.getOrDefault(emptyList())
        runCatching { f.delete() }
        return list
    }
}
