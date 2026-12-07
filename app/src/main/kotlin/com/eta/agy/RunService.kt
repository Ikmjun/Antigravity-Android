package com.eta.agy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
    private var statusView: TextView? = null
    private var wm: WindowManager? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
        ensureChannels(this)
        startForeground(RUN_NOTIFICATION_ID, buildRunning(this))
        showOverlay()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        hideOverlay()
        super.onDestroy()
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
                setPadding(dp(14), dp(8), dp(10), dp(8))
                visibility = if (overlayHidden) View.INVISIBLE else View.VISIBLE
                background = GradientDrawable().apply {
                    setColor(0xEB141619.toInt())
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), 0x88C8A24B.toInt())
                }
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
                setTextColor(0xFF101215.toInt())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(0xFFC8A24B.toInt())
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener {
                    (application as? AgyApp)?.session?.stop()
                }
            }
            pill.addView(tv)
            pill.addView(stopBtn)

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(24)
                y = dp(48)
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
            statusView = tv
            wm = manager
        }
    }

    private fun hideOverlay() {
        runCatching { overlay?.let { wm?.removeView(it) } }
        overlay = null
        statusView = null
        wm = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    companion object {
        const val RUN_NOTIFICATION_ID = 1001
        const val DONE_NOTIFICATION_ID = 1002
        private const val CHANNEL_RUN = "agy_run"
        private const val CHANNEL_DONE = "agy_done"

        @Volatile
        private var instance: RunService? = null

        @Volatile
        private var overlayHidden = false

        @Volatile
        private var currentStatus = "agy · 运行中"

        fun setOverlayHidden(hidden: Boolean) {
            overlayHidden = hidden
            val svc = instance ?: return
            svc.main.post {
                svc.overlay?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
            }
        }

        fun updateStatus(text: String) {
            currentStatus = text.take(24)
            val svc = instance ?: return
            svc.main.post {
                svc.statusView?.text = currentStatus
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

        private fun buildRunning(ctx: Context): Notification {
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL_RUN)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("agy 正在跑")
                .setContentText("点开回到对话")
                .setOngoing(true)
                .setContentIntent(open)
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
