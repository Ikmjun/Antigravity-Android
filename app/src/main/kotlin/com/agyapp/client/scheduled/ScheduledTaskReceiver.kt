package com.agyapp.client.scheduled

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.agyapp.client.scheduler.ScheduledTaskAlarmScheduler
import com.agyapp.client.scheduler.ScheduledTaskRunner

/**
 * 定时任务触发入口：AlarmManager 的精确闹钟打到这里。
 *
 * 不再沿用旧 [com.agyapp.client.CronReceiver] 那套「newSession + send」，原因见
 * [ScheduledTaskRunner] 的注释。这里只做转发，真正的判定与执行都在 runner 的后台线程里，
 * 广播本身立刻返回，不会因为任务跑好几分钟而触发广播超时。
 */
class ScheduledTaskReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent?) {
        if (intent?.action != ScheduledTaskAlarmScheduler.ACTION_FIRE) return
        val taskId = intent.getStringExtra(ScheduledTaskAlarmScheduler.EXTRA_TASK_ID)
        if (taskId.isNullOrBlank()) return
        val appCtx = ctx.applicationContext
        val pending = goAsync()
        Thread({
            try {
                ScheduledTaskRunner.fire(appCtx, taskId)
            } catch (t: Throwable) {
                // 兜底：至少把下一个任务重新挂上，避免整条链路因为一次异常彻底停摆
                runCatching { ScheduledTaskAlarmScheduler.scheduleNext(appCtx) }
            } finally {
                runCatching { pending.finish() }
            }
        }, "agy-scheduled-receiver").start()
    }
}
