package com.agyapp.client

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * 定时任务触发广播接收器：防重入校验、重排下一次闹钟并派发给 AgySession 执行。
 */
class CronReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent?) {
        if (intent?.action != CronScheduler.ACTION_CRON_FIRE) return
        val taskId = intent.getStringExtra(CronScheduler.EXTRA_TASK_ID) ?: return
        val task = CronScheduler.onFired(ctx, taskId) ?: return
        CronHistoryStore.record(
            ctx = ctx,
            taskId = task.id,
            taskName = task.prompt.take(18).ifBlank { "定时任务" },
            success = true,
            summary = "已触发 · ${task.prompt.take(60)}",
        )
        RunService.start(ctx)
        val session = (ctx.applicationContext as? AgyApp)?.session
        if (session != null) {
            Handler(Looper.getMainLooper()).post {
                session.newSession()
                session.send(task.prompt, emptyList())
            }
        } else {
            CronScheduler.savePendingPrompt(ctx, task.prompt)
        }
    }
}
