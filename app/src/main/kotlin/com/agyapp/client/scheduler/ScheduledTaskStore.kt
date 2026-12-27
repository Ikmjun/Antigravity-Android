package com.agyapp.client.scheduler

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 定时任务持久化。
 *
 * Eta 用的是 Room（EtaDatabase / ScheduledTaskDao）；agyapp 没有 Room，
 * 这里用 SharedPreferences + org.json 保存同样结构的 [ScheduledTask] 列表，
 * 字段与 Eta 的实体一一对应，便于后续切换存储而不改调用方。
 */
internal object ScheduledTaskStore {

    private const val PREFS = "agy_scheduled_tasks"
    private const val KEY = "tasks_v1"
    private const val KEY_BAD = "tasks_v1.bad"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context): List<ScheduledTask> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull()
        if (arr == null) {
            runCatching { prefs(ctx).edit().putString(KEY_BAD, raw).apply() }
            Log.w("ScheduledTaskStore", "定时任务 JSON 损坏，原始内容已备份到 $KEY_BAD")
            return emptyList()
        }
        val list = ArrayList<ScheduledTask>(arr.length())
        val bad = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val obj = item as? JSONObject
            val parsed = obj?.let { runCatching { fromJson(it) }.getOrNull() }
            if (parsed != null) list.add(parsed) else runCatching { bad.put(item) }
        }
        if (bad.length() > 0) {
            runCatching { prefs(ctx).edit().putString(KEY_BAD, bad.toString()).apply() }
            Log.w("ScheduledTaskStore", "跳过 ${bad.length()} 条损坏任务，原始 JSON 已备份到 $KEY_BAD")
        }
        return list
    }

    fun save(ctx: Context, tasks: List<ScheduledTask>) {
        val arr = JSONArray()
        tasks.forEach { arr.put(toJson(it)) }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(ctx: Context, task: ScheduledTask) {
        val list = load(ctx).toMutableList()
        val idx = list.indexOfFirst { it.id == task.id }
        val now = System.currentTimeMillis()
        val stamped = task.copy(updatedAt = now, createdAt = if (idx >= 0) list[idx].createdAt else now)
        if (idx >= 0) list[idx] = stamped else list.add(stamped)
        save(ctx, list)
    }

    fun delete(ctx: Context, id: String) {
        save(ctx, load(ctx).filterNot { it.id == id })
    }

    /** 下一次该跑的任务（只看启用且已算出 nextRunAt 的）。 */
    fun nextEnabledTask(ctx: Context): ScheduledTask? =
        load(ctx).filter { it.enabled && it.nextRunAt != null }.minByOrNull { it.nextRunAt!! }

    /** 纯函数：按 misfirePolicy 重算过期任务的下一次触发时间。 */
    internal fun reconcileTasks(list: List<ScheduledTask>, now: Long): Pair<List<ScheduledTask>, Boolean> {
        var changed = false
        val updated = list.map { task ->
            if (!task.enabled) return@map task
            val next = task.nextRunAt
            if (next != null && next > now) return@map task
            val recomputed = ScheduledTaskScheduleCalculator.computeNextRunAt(
                schedule = task.schedule,
                afterMs = now,
                quietHours = task.quietHours,
            )
            if (recomputed == null) {
                changed = true
                return@map task.copy(enabled = false, nextRunAt = null, lastStatus = ScheduledTaskRunStatus.SKIPPED)
            }
            changed = true
            task.copy(nextRunAt = recomputed)
        }
        return updated to changed
    }

    /**
     * 重启或改系统时间之后，把过期太久的下一次触发时间按 misfirePolicy 重算。
     * 逻辑与 Eta 的 reconcileAfterRestartOrClockChange 对齐：只补算未来时间，不补跑历史。
     */
    fun reconcileAfterRestartOrClockChange(ctx: Context) {
        val (updated, changed) = reconcileTasks(load(ctx), System.currentTimeMillis())
        if (changed) save(ctx, updated)
    }

    // ── 序列化 ────────────────────────────────────────────────────────────

    private fun toJson(t: ScheduledTask): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("name", t.name)
        put("prompt", t.prompt)
        put("enabled", t.enabled)
        put("schedule", JSONObject().apply {
            put("kind", t.schedule.kind.wireValue)
            t.schedule.triggerAtEpochMs?.let { put("triggerAtEpochMs", it) }
            put("hour", t.schedule.hour)
            put("minute", t.schedule.minute)
            put("daysOfWeek", JSONArray(t.schedule.daysOfWeek.sorted()))
            put("intervalMinutes", t.schedule.intervalMinutes)
            put("cronExpression", t.schedule.cronExpression)
            put("timezoneId", t.schedule.timezoneId)
        })
        put("misfirePolicy", t.misfirePolicy.wireValue)
        put("misfireWindowMinutes", t.misfireWindowMinutes)
        put("quietHours", JSONObject().apply {
            put("enabled", t.quietHours.enabled)
            put("startHour", t.quietHours.startHour)
            put("startMinute", t.quietHours.startMinute)
            put("endHour", t.quietHours.endHour)
            put("endMinute", t.quietHours.endMinute)
        })
        put("deliveryMode", t.deliveryMode.wireValue)
        put("showRunningNotification", t.showRunningNotification)
        put("sessionMode", t.sessionMode.wireValue)
        t.dedicatedConversationKey?.let { put("dedicatedConversationKey", it) }
        t.modelId?.let { put("modelId", it) }
        t.reasoningEffort?.let { put("reasoningEffort", it) }
        put("capabilities", JSONObject().apply {
            put("browserTools", t.capabilities.browserTools)
            put("deviceReadTools", t.capabilities.deviceReadTools)
            put("deviceActionTools", t.capabilities.deviceActionTools)
            put("terminalTools", t.capabilities.terminalTools)
            put("mcpTools", t.capabilities.mcpTools)
            put("guiTools", t.capabilities.guiTools)
        })
        put("timeoutSeconds", t.timeoutSeconds)
        put("memo", t.memo)
        put("memoUpdatedAt", t.memoUpdatedAt)
        t.nextRunAt?.let { put("nextRunAt", it) }
        t.lastRunAt?.let { put("lastRunAt", it) }
        t.lastStatus?.let { put("lastStatus", it.wireValue) }
        put("lastSummary", t.lastSummary)
        put("consecutiveFailures", t.consecutiveFailures)
        t.autoDisabledReason?.let { put("autoDisabledReason", it) }
        put("createdAt", t.createdAt)
        put("updatedAt", t.updatedAt)
    }

    private fun fromJson(o: JSONObject): ScheduledTask {
        val s = o.optJSONObject("schedule") ?: JSONObject()
        val q = o.optJSONObject("quietHours") ?: JSONObject()
        val c = o.optJSONObject("capabilities") ?: JSONObject()
        val days = s.optJSONArray("daysOfWeek")?.let { arr ->
            (0 until arr.length()).map { arr.optInt(it) }.toSet()
        } ?: setOf(1, 2, 3, 4, 5)
        return ScheduledTask(
            id = o.optString("id"),
            name = o.optString("name"),
            prompt = o.optString("prompt"),
            enabled = o.optBoolean("enabled", true),
            schedule = ScheduledTaskSchedule(
                kind = ScheduledTaskTriggerKind.entries.firstOrNull { it.wireValue == s.optString("kind") }
                    ?: ScheduledTaskTriggerKind.DAILY,
                triggerAtEpochMs = s.optLong("triggerAtEpochMs", 0L).takeIf { it > 0L },
                hour = s.optInt("hour", 9),
                minute = s.optInt("minute", 0),
                daysOfWeek = days,
                intervalMinutes = s.optInt("intervalMinutes", 60),
                cronExpression = s.optString("cronExpression"),
                timezoneId = s.optString("timezoneId"),
            ),
            misfirePolicy = ScheduledTaskMisfirePolicy.entries.firstOrNull { it.wireValue == o.optString("misfirePolicy") }
                ?: ScheduledTaskMisfirePolicy.RUN_ONCE_WITHIN_WINDOW,
            misfireWindowMinutes = o.optInt("misfireWindowMinutes", ScheduledTask.DEFAULT_MISFIRE_WINDOW_MINUTES),
            quietHours = ScheduledTaskQuietHours(
                enabled = q.optBoolean("enabled"),
                startHour = q.optInt("startHour", 23),
                startMinute = q.optInt("startMinute", 0),
                endHour = q.optInt("endHour", 7),
                endMinute = q.optInt("endMinute", 30),
            ),
            deliveryMode = ScheduledTaskDeliveryMode.entries.firstOrNull { it.wireValue == o.optString("deliveryMode") }
                ?: ScheduledTaskDeliveryMode.ALWAYS,
            showRunningNotification = o.optBoolean("showRunningNotification"),
            sessionMode = ScheduledTaskSessionMode.entries.firstOrNull { it.wireValue == o.optString("sessionMode") }
                ?: ScheduledTaskSessionMode.ISOLATED,
            dedicatedConversationKey = o.optString("dedicatedConversationKey").takeIf { it.isNotBlank() },
            modelId = o.optString("modelId").takeIf { it.isNotBlank() },
            reasoningEffort = o.optString("reasoningEffort").takeIf { it.isNotBlank() },
            capabilities = ScheduledTaskCapabilities(
                browserTools = c.optBoolean("browserTools", true),
                deviceReadTools = c.optBoolean("deviceReadTools", true),
                deviceActionTools = c.optBoolean("deviceActionTools"),
                terminalTools = c.optBoolean("terminalTools", true),
                mcpTools = c.optBoolean("mcpTools", true),
                guiTools = c.optBoolean("guiTools"),
            ),
            timeoutSeconds = o.optInt("timeoutSeconds", ScheduledTask.DEFAULT_TIMEOUT_SECONDS),
            memo = o.optString("memo"),
            memoUpdatedAt = o.optLong("memoUpdatedAt"),
            nextRunAt = o.optLong("nextRunAt", 0L).takeIf { it > 0L },
            lastRunAt = o.optLong("lastRunAt", 0L).takeIf { it > 0L },
            lastStatus = ScheduledTaskRunStatus.entries.firstOrNull { it.wireValue == o.optString("lastStatus") },
            lastSummary = o.optString("lastSummary"),
            consecutiveFailures = o.optInt("consecutiveFailures"),
            autoDisabledReason = o.optString("autoDisabledReason").takeIf { it.isNotBlank() },
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
        )
    }
}
