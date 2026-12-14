package com.agyapp.client

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.agyapp.client.scheduler.ScheduledTaskAlarmScheduler

/**
 * 开机广播接收器：仅安全记录日志，不强行拉起前台界面。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.i(TAG, "BOOT_COMPLETED received")
            // 关机重启后把定时任务恢复到闹钟表上
            runCatching { ScheduledTaskAlarmScheduler.rescheduleAll(context) }
        }
    }

    companion object {
        private const val TAG = "AgyBootReceiver"
    }
}
