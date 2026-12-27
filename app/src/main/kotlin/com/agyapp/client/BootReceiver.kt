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
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            Log.i(TAG, "$action received")
            // 开机 / 升级 / 改系统时间或时区后，把定时任务恢复到闹钟表上
            runCatching { ScheduledTaskAlarmScheduler.rescheduleAll(context) }
        }
    }

    companion object {
        private const val TAG = "AgyBootReceiver"
    }
}
