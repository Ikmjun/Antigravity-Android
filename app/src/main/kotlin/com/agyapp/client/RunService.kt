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
import androidx.core.content.ContextCompat

/**
 * 跑任务期间的前台服务：只为保住进程、给系统一个正在干活的信号。
 * 真正的执行在 AgySession 里，服务本身不做计算。
 */
class RunService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    private var overlay: View? = null
    private var statusDotView: View? = null
    private var dotPulseAnimator: ObjectAnimator? = null
    private var statusView: TextView? = null
    private var stopBtnView: TextView? = null
    private var allowBtnView: TextView? = null
    private var denyBtnView: TextView? = null
    private var wm: WindowManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
        ensureChannels(this)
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
        showOverlay()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching { (application as? AgyApp)?.session?.stop() }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        hideOverlay()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "agy:run_service")
            wl.setReferenceCounted(false)
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            wakeLock = wl
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this) || overlay != null) return
        runCatching {
            val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            fun dp(v: Int): Int = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics,
            ).toInt()

            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(10), dp(8))
                visibility = if (overlayHidden) View.INVISIBLE else View.VISIBLE
                background = GradientDrawable().apply {
                    setColor(0xEB18191C.toInt())
                    cornerRadius = dp(24).toFloat()
                    setStroke(dp(1), 0x33FFFFFF.toInt())
                }
            }
            val statusDot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFFC8A24B.toInt())
                }
            }
            val dotLp = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(8)
            }
            val pulse = ObjectAnimator.ofFloat(statusDot, View.ALPHA, 1f, 0.35f).apply {
                duration = 900L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            val tv = TextView(this).apply {
                text = currentStatus
                textSize = 12f
                maxLines = 1
                setTextColor(0xFFF1EFEA.toInt())
                setPadding(0, 0, dp(10), 0)
            }
            val stopBtn = TextView(this).apply {
                text = "停止"
                textSize = 12f
                setTextColor(0xFFF1EFEA.toInt())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(0xFF2B2D31.toInt())
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), 0x44FFFFFF.toInt())
                }
                setOnClickListener {
                    AgentHaptics.warn(this@RunService)
                    (application as? AgyApp)?.session?.stop()
                }
            }
            val allowBtn = TextView(this).apply {
                text = "允许"
                textSize = 12f
                setTextColor(0xFF101215.toInt())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(0xFF66BB6A.toInt())
                    cornerRadius = dp(12).toFloat()
                }
                visibility = View.GONE
            }
            val denyBtn = TextView(this).apply {
                text = "拒绝"
                textSize = 12f
                setTextColor(0xFFF1EFEA.toInt())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(0xFFE53935.toInt())
                    cornerRadius = dp(12).toFloat()
                }
                visibility = View.GONE
            }
            val denyLp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) }
            pill.addView(statusDot, dotLp)
            pill.addView(tv)
            pill.addView(stopBtn)
            pill.addView(allowBtn)
            pill.addView(denyBtn, denyLp)

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(16)
                y = dp(120)
            }

            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            var moved = false
            tv.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.rawX; downY = ev.rawY
                        startX = lp.x; startY = lp.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - downX).toInt()
                        val dy = (ev.rawY - downY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        if (moved) {
                            lp.x = startX + dx
                            lp.y = startY + dy
                            runCatching { manager.updateViewLayout(pill, lp) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            startActivity(
                                Intent(this@RunService, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        true
                    }
                    else -> false
                }
            }

            manager.addView(pill, lp)
            overlay = pill
            statusDotView = statusDot
            dotPulseAnimator = pulse
            statusView = tv
            stopBtnView = stopBtn
            allowBtnView = allowBtn
            denyBtnView = denyBtn
            wm = manager
            applyPendingPerm(currentPendingPerm)
        }
    }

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
        runCatching { dotPulseAnimator?.cancel() }
        dotPulseAnimator = null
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
        if (intent?.action == ACTION_STOP_RUN) {
            runCatching { (application as? AgyApp)?.session?.stop() }
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    companion object {
        const val ACTION_STOP_RUN = "com.agyapp.client.STOP_RUN"
        const val RUN_NOTIFICATION_ID = 1001
        const val DONE_NOTIFICATION_ID = 1002
        private const val WAKE_LOCK_TIMEOUT_MS = 30 * 60 * 1000L
        private const val CHANNEL_RUN = "agy_run"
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

        fun updateStatus(text: String) {
            currentStatus = text.take(40)
            val svc = instance ?: return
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
            val n = NotificationCompat.Builder(ctx, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching { nm.notify(DONE_NOTIFICATION_ID, n) }
        }

        private fun buildRunning(ctx: Context, status: String = currentStatus): Notification {
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val stopIntent = PendingIntent.getService(
                ctx,
                2,
                Intent(ctx, RunService::class.java).setAction(ACTION_STOP_RUN),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL_RUN)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("FoldAgy 正在执行")
                .setContentText(status.ifBlank { "点开回到对话" })
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopIntent)
                .build()
        }

        fun ensureChannels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_RUN) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_RUN, "agy 运行中", NotificationManager.IMPORTANCE_LOW),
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
