package com.agyapp.client

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import org.json.JSONObject

internal enum class KeepAliveAction { STOP, KEEP, RENEW }

internal fun keepAliveAction(running: Boolean, held: Boolean, remainingMs: Long) = when {
    !running -> KeepAliveAction.STOP
    !held || remainingMs <= 60_000L -> KeepAliveAction.RENEW
    else -> KeepAliveAction.KEEP
}

/**
 * 跑任务期间的前台服务：只为保住进程、给系统一个正在干活的信号。
 * 真正的执行在 AgySession 里，服务本身不做计算。
 */
class RunService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    private var overlay: View? = null
    private var statusDotView: View? = null
    private var statusView: TextView? = null
    private var stopBtnView: TextView? = null
    private var allowBtnView: TextView? = null
    private var denyBtnView: TextView? = null
    private var wm: WindowManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockExpiresAt: Long = 0L
    private var runStartedAt: Long = 0L
    private val main = Handler(Looper.getMainLooper())
    private val islandKeepAlive = object : Runnable {
        override fun run() {
            if (instance !== this@RunService) return
            // 独立于 ACP 消息、通知样式和审批状态，静默执行时也要续期。
            when (keepAliveAction(hasRuns(), wakeLock?.isHeld == true,
                wakeLockExpiresAt - SystemClock.elapsedRealtime())) {
                KeepAliveAction.STOP -> {
                    stopSelf()
                    return
                }
                KeepAliveAction.RENEW -> acquireWakeLock()
                KeepAliveAction.KEEP -> Unit
            }
            if (currentPendingPerm == null && getSharedPreferences("agy", 0).getBoolean("super_island_enabled", true)) {
                val sec = ((System.currentTimeMillis() - runStartedAt) / 1000L).coerceAtLeast(1L)
                val base = currentStatus.removePrefix("agy · ").removePrefix("agy·").trim().ifBlank { "思考中" }
                val label = "$base ${sec}s"
                runCatching {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(RUN_NOTIFICATION_ID, buildRunning(this@RunService, label, null, silentUpdate = true))
                }
            }
            // #19 保活通知跨进程 IPC 较贵，8s→20s；状态文字变化另有 updateStatus 即时刷新
            main.postDelayed(this, 20_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        runStartedAt = System.currentTimeMillis()
        ensureChannels(this)
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(IDLE_ISLAND_NOTIFICATION_ID)
        }
        acquireWakeLock()
        val notification = buildRunning(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                RUN_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(RUN_NOTIFICATION_ID, notification)
        }
        main.postDelayed(islandKeepAlive, 20_000L)
    }

    private fun hasRuns() = (application as AgyApp).session.runs.isNotEmpty()

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 移除界面不等于用户点击停止。最后一个任务结束时由会话关闭服务。
        if (!hasRuns()) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        main.removeCallbacks(islandKeepAlive)
        if (instance === this) instance = null
        hideOverlay()
        releaseWakeLock()
        cancelIsland(this)
        super.onDestroy()
    }

    private fun acquireWakeLock(timeoutMs: Long = WAKE_LOCK_TIMEOUT_MS) {
        runCatching {
            val wl = wakeLock ?: run {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "agy:run_service").apply {
                    setReferenceCounted(false)
                }.also { wakeLock = it }
            }
            wl.acquire(timeoutMs)
            wakeLockExpiresAt = SystemClock.elapsedRealtime() + timeoutMs
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
        wakeLockExpiresAt = 0L
    }

    /** 悬浮胶囊（「agy · 思考中 + 停止」）按用户要求移除：运行状态看通知栏，
     *  需要停止时回应用内点停止键；权限审批仍在应用内 PermissionBottomSheet。 */

    private fun applyPendingPerm(perm: PermRequest?) {
        (statusDotView?.background as? GradientDrawable)?.setColor(
            if (perm != null) 0xFFFFB300.toInt() else 0xFFC8A24B.toInt(),
        )
        if (perm != null) {
            val label = perm.tool.ifEmpty { perm.title }.take(14)
            statusView?.text = "审批: $label"
            stopBtnView?.visibility = View.GONE
            val allowId = perm.options.firstOrNull { it.first.contains("allow", ignoreCase = true) }?.first
                ?: perm.options.firstOrNull()?.first
                ?: "allow"
            val denyId = perm.options.firstOrNull {
                it.first.contains("reject", ignoreCase = true) ||
                    it.first.contains("deny", ignoreCase = true) ||
                    it.first.contains("cancel", ignoreCase = true)
            }?.first ?: perm.options.lastOrNull()?.first ?: "reject"
            allowBtnView?.apply {
                visibility = View.VISIBLE
                setOnClickListener {
                    AgentHaptics.confirm(this@RunService)
                    (application as? AgyApp)?.session?.approvePerm(allowId)
                }
            }
            denyBtnView?.apply {
                visibility = View.VISIBLE
                setOnClickListener {
                    AgentHaptics.warn(this@RunService)
                    (application as? AgyApp)?.session?.approvePerm(denyId)
                }
            }
        } else {
            statusView?.text = currentStatus
            stopBtnView?.visibility = View.VISIBLE
            allowBtnView?.visibility = View.GONE
            denyBtnView?.visibility = View.GONE
        }
    }

    private fun hideOverlay() {
        statusDotView = null
        runCatching { overlay?.let { wm?.removeView(it) } }
        overlay = null
        statusView = null
        stopBtnView = null
        allowBtnView = null
        denyBtnView = null
        wm = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_RUN -> {
                runCatching { (application as? AgyApp)?.session?.stop() }
                if (!hasRuns()) stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_APPROVE_PERM -> {
                val opt = intent.getStringExtra(EXTRA_PERM_OPTION) ?: "allow"
                runCatching { (application as? AgyApp)?.session?.approvePerm(opt) }
                return START_NOT_STICKY
            }
            ACTION_DENY_PERM -> {
                val opt = intent.getStringExtra(EXTRA_PERM_OPTION) ?: "deny"
                runCatching { (application as? AgyApp)?.session?.approvePerm(opt) }
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        const val ACTION_STOP_RUN = "com.agyapp.client.STOP_RUN"
        const val ACTION_APPROVE_PERM = "com.agyapp.client.APPROVE_PERM"
        const val ACTION_DENY_PERM = "com.agyapp.client.DENY_PERM"
        const val EXTRA_PERM_OPTION = "perm_option"
        const val KEY_FOCUS_PARAM = "miui.focus.param"
        const val RUN_NOTIFICATION_ID = 1001
        const val DONE_NOTIFICATION_ID = 1002
        const val IDLE_ISLAND_NOTIFICATION_ID = 1003
        const val QUOTA_NOTIFICATION_ID = 1004
        private const val WAKE_LOCK_TIMEOUT_MS = 5 * 60 * 1000L
        private const val CHANNEL_RUN = "agy_run"
        private const val CHANNEL_ISLAND = "agy_island"
        private const val CHANNEL_DONE = "agy_done"

        @Volatile
        private var instance: RunService? = null

        @Volatile
        private var overlayHidden = false

        @Volatile
        private var currentStatus = "agy · 运行中"

        @Volatile
        private var currentPendingPerm: PermRequest? = null

        fun setOverlayHidden(hidden: Boolean) {
            overlayHidden = hidden
            val svc = instance ?: return
            svc.main.post {
                svc.overlay?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
            }
        }

        @Volatile
        private var lastStatusNotifyAt = 0L

        @Volatile
        private var lastNotifiedStatus: String = ""

        fun updateStatus(text: String) {
            val next = text.take(40)
            // #19 文字没变就不跨进程 notify（工具密集时每个事件都会调到这里）
            if (next == lastNotifiedStatus) {
                currentStatus = next
                return
            }
            currentStatus = next
            val svc = instance ?: return
            val now = System.currentTimeMillis()
            if (now - lastStatusNotifyAt < 500L) return
            lastStatusNotifyAt = now
            lastNotifiedStatus = next
            svc.main.post {
                if (currentPendingPerm == null) {
                    svc.statusView?.text = currentStatus.take(24)
                }
                runCatching {
                    val nm = svc.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(RUN_NOTIFICATION_ID, buildRunning(svc, currentStatus))
                }
            }
        }

        fun updatePendingPerm(perm: PermRequest?) {
            currentPendingPerm = perm
            val svc = instance ?: return
            svc.main.post {
                svc.applyPendingPerm(perm)
                runCatching {
                    val nm = svc.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(RUN_NOTIFICATION_ID, buildRunning(svc, currentStatus, perm))
                }
            }
        }

        fun cancelIsland(ctx: Context) {
            runCatching {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(RUN_NOTIFICATION_ID)
                nm.cancel(IDLE_ISLAND_NOTIFICATION_ID)
            }
        }

        fun start(ctx: Context) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, RunService::class.java))
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, RunService::class.java)) }
        }

        fun notifyDone(ctx: Context, title: String, body: String, sessionId: String? = null) {
            ensureChannels(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val open = PendingIntent.getActivity(
                ctx, 1,
                Intent(ctx, MainActivity::class.java).putExtra("sessionId", sessionId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val builder = NotificationCompat.Builder(ctx, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(open)
            if (!sessionId.isNullOrEmpty()) {
                // 通知栏直接回复：结果经 DirectReplyReceiver 转发到对应会话继续发送
                val replyIntent = Intent(ctx, DirectReplyReceiver::class.java)
                    .setAction(DirectReplyReceiver.ACTION_REPLY)
                    .putExtra(DirectReplyReceiver.EXTRA_SESSION_ID, sessionId)
                val replyPi = PendingIntent.getBroadcast(
                    ctx, 20, replyIntent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val remoteInput = RemoteInput.Builder(DirectReplyReceiver.KEY_REPLY)
                    .setLabel("回复")
                    .build()
                val replyAction = NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send, "回复", replyPi,
                ).addRemoteInput(remoteInput).build()
                builder.addAction(replyAction)
            }
            runCatching { nm.notify(DONE_NOTIFICATION_ID, builder.build()) }
        }

        /** 额度偏低的系统通知（复用「回复完成」通道）。没有通知权限时静默跳过。 */
        fun notifyQuota(ctx: Context, title: String, body: String) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) return
                ensureChannels(ctx)
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val open = PendingIntent.getActivity(
                    ctx, 2,
                    Intent(ctx, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val n = NotificationCompat.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setContentIntent(open)
                    .build()
                nm.notify(QUOTA_NOTIFICATION_ID, n)
            }
        }

        private fun buildHyperOsFocusParam(
            status: String,
            perm: PermRequest?,
            silentUpdate: Boolean = false,
        ): String {
            return runCatching {
                val isPerm = perm != null
                val cleanStatus = status
                    .removePrefix("agy · ")
                    .removePrefix("agy·")
                    .trim()
                    .ifBlank { "思考中" }
                val shortRight = if (isPerm) "需批准" else cleanStatus.take(10)
                val highlight = if (isPerm) "#FF9800" else "#5B8CFF"

                val textInfoLeft = JSONObject().put("title", "agy")
                val left = JSONObject().put("type", 1).put("textInfo", textInfoLeft)

                val textInfoRight = JSONObject()
                    .put("title", shortRight)
                    .put("showHighlightColor", true)
                val right = JSONObject().put("type", 2).put("textInfo", textInfoRight)

                val bigIslandArea = JSONObject()
                    .put("imageTextInfoLeft", left)
                    .put("imageTextInfoRight", right)

                val paramIsland = JSONObject()
                    .put("business", "agy_task")
                    .put("islandProperty", 1)
                    .put("highlightColor", highlight)
                    .put("bigIslandArea", bigIslandArea)

                val baseInfo = JSONObject()
                    .put("type", 2)
                    .put("title", if (perm != null) "需要批准" else "agy")
                    .put("subTitle", if (perm != null) perm.tool.ifBlank { "工具调用" }.take(18) else cleanStatus.take(18))
                    .put("content", if (perm != null) perm.title.ifBlank { "请在岛上允许或拒绝" }.take(44) else "轻点回到对话 · 展开可停止任务")
                    .put("colorTitle", highlight)

                val paramV2 = JSONObject()
                    .put("protocol", 1)
                    .put("business", "agy_task")
                    .put("isShowNotification", true)
                    .put("enableFloat", !silentUpdate)
                    .put("islandFirstFloat", !silentUpdate)
                    .put("updatable", true)
                    .put("param_island", paramIsland)
                    .put("baseInfo", baseInfo)

                JSONObject().put("param_v2", paramV2).toString()
            }.getOrDefault("{}")
        }

        private fun buildRunning(
            ctx: Context,
            status: String = currentStatus,
            perm: PermRequest? = currentPendingPerm,
            silentUpdate: Boolean = false,
        ): Notification {
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val isPerm = perm != null
            val islandOn = ctx.getSharedPreferences("agy", 0).getBoolean("super_island_enabled", true)
            val channelId = if (islandOn) CHANNEL_ISLAND else CHANNEL_RUN
            val builder = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(if (perm != null) "需要批准 · ${perm.tool.ifBlank { "工具" }}" else "agy 正在执行")
                .setContentText(if (perm != null) perm.title.ifBlank { "点击查看详情" } else status.ifBlank { "点开回到对话" })
                .setOngoing(true)
                .setOnlyAlertOnce(!isPerm)
                .setPriority(if (islandOn) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(open)

            if (perm != null) {
                val allowId = perm.options.firstOrNull { it.first.contains("allow", ignoreCase = true) }?.first
                    ?: perm.options.firstOrNull()?.first ?: "allow"
                val denyId = perm.options.firstOrNull {
                    it.first.contains("reject", ignoreCase = true) ||
                        it.first.contains("deny", ignoreCase = true) ||
                        it.first.contains("cancel", ignoreCase = true)
                }?.first ?: perm.options.lastOrNull()?.first ?: "deny"

                val allowPi = PendingIntent.getService(
                    ctx, 3,
                    Intent(ctx, RunService::class.java).setAction(ACTION_APPROVE_PERM).putExtra(EXTRA_PERM_OPTION, allowId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val denyPi = PendingIntent.getService(
                    ctx, 4,
                    Intent(ctx, RunService::class.java).setAction(ACTION_DENY_PERM).putExtra(EXTRA_PERM_OPTION, denyId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "拒绝", denyPi)
                builder.addAction(android.R.drawable.ic_menu_send, "允许", allowPi)
            } else {
                val stopIntent = PendingIntent.getService(
                    ctx,
                    2,
                    Intent(ctx, RunService::class.java).setAction(ACTION_STOP_RUN),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopIntent)
            }

            return builder.build().apply {
                if (islandOn) {
                    extras.putString(KEY_FOCUS_PARAM, buildHyperOsFocusParam(status, perm, silentUpdate))
                    extras.putBoolean("android.requestPromotedOngoing", true)
                }
            }
        }

        fun ensureChannels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_RUN) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_RUN, "agy 运行中", NotificationManager.IMPORTANCE_LOW),
                )
            }
            if (nm.getNotificationChannel(CHANNEL_ISLAND) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ISLAND, "agy 超级岛", NotificationManager.IMPORTANCE_HIGH).apply {
                        setSound(null, null)
                        enableVibration(false)
                        enableLights(false)
                    },
                )
            }
            if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_DONE, "agy 回复完成", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
        }
    }
}
