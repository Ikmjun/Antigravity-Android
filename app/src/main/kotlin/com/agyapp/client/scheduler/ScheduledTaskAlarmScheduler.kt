package com.agyapp.client.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.agyapp.client.scheduled.ScheduledTaskReceiver

/**
 * 定时任务的闹钟挂载层。
 *
 * 与 Eta 的 `ScheduledTaskAlarmScheduler` 职责一致：只保证「最早的那个任务」有一个
 * AlarmManager 待触发项，触发后由 [ScheduledTaskRunner] 重排下一个。
 *
 * 为什么只挂一个而不是每个任务一个闹钟：
 *  - 精确闹钟在 Doze 下每个都要唤醒一次设备，任务越多越费电；
 *  - 同一时刻多个任务到期时，重排会立刻挑出另一个已到期任务再挂一个「马上触发」的闹钟，
 *    因此不会漏跑。
 */
internal object ScheduledTaskAlarmScheduler {

    const val ACTION_FIRE = "com.agyapp.client.SCHEDULED_TASK_FIRE"
    const val EXTRA_TASK_ID = "scheduled_task_id"

    private const val TAG = "AgyScheduledAlarm"
    private const val REQUEST_CODE = 0x5343
    /** 到期时间已经过去时，推迟一点点触发，避免在同一毫秒里反复挂闹钟。 */
    private const val PAST_DUE_DELAY_MS = 1_000L

    /** 开机、升级、改系统时间之后：重算过期排期，再把最早的任务挂上。 */
    fun rescheduleAll(ctx: Context) {
        runCatching {
            ScheduledTaskStore.reconcileAfterRestartOrClockChange(ctx)
            val now = System.currentTimeMillis()
            var changed = false
            val repaired = ScheduledTaskStore.load(ctx).map { task ->
                if (!task.enabled) return@map task
                val next = task.nextRunAt
                if (next != null && next > now) return@map task
                val computed = ScheduledTaskScheduleCalculator.computeNextRunAt(
                    schedule = task.schedule,
                    afterMs = now,
                    quietHours = task.quietHours,
                )
                changed = true
                if (computed == null) {
                    task.copy(enabled = false, nextRunAt = null)
                } else {
                    task.copy(nextRunAt = computed)
                }
            }
            if (changed) ScheduledTaskStore.save(ctx, repaired)
            scheduleNext(ctx)
        }.onFailure { Log.w(TAG, "rescheduleAll 失败：${it.message}") }
    }

    /** 把当前最早的任务挂到 AlarmManager。没有任何启用的任务时自动清空。 */
    fun scheduleNext(ctx: Context) {
        runCatching {
            val task = ScheduledTaskStore.nextEnabledTask(ctx)
            if (task == null) {
                cancelAll(ctx)
                return
            }
            val at = task.nextRunAt ?: return
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = at.coerceAtLeast(System.currentTimeMillis() + PAST_DUE_DELAY_MS)
            val pi = pending(ctx, task.id)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            Log.i(TAG, "下一个任务「${task.name}」定在 $triggerAt（精确=$canExact）")
        }.onFailure { Log.w(TAG, "scheduleNext 失败：${it.message}") }
    }

    fun cancelAll(ctx: Context) {
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(pending(ctx, ""))
        }
    }

    /**
     * 待触发项用固定 requestCode + FLAG_UPDATE_CURRENT，后一次 scheduleNext 会覆盖前一次的
     * extra，因此系统里始终只有一个待触发项，不需要逐个跟踪 taskId。
     */
    private fun pending(ctx: Context, taskId: String): PendingIntent {
        val intent = Intent(ctx, ScheduledTaskReceiver::class.java).apply {
            action = ACTION_FIRE
            if (taskId.isNotEmpty()) putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            ctx,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
