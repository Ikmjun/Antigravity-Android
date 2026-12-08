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
import org.json.JSONObject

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
    @Volatile
    private var wakeLockExpiresAt: Long = 0L
    private var runStartedAt: Long = 0L
    private val main = Handler(Looper.getMainLooper())
    private val islandKeepAlive = object : Runnable {
        override fun run() {
            if (instance !== this@RunService) return
            if (currentPendingPerm == null && getSharedPreferences("agy", 0).getBoolean("super_island_enabled", true)) {
                val sec = ((System.currentTimeMillis() - runStartedAt) / 1000L).coerceAtLeast(1L)
                val base = currentStatus.removePrefix("agy · ").removePrefix("agy·").trim().ifBlank { "思考中" }
                val label = "$base ${sec}s"
                runCatching {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(RUN_NOTIFICATION_ID, buildRunning(this@RunService, label, null, silentUpdate = true))
                }
            }
            main.postDelayed(this, 8_000L)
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
        showOverlay()
        main.postDelayed(islandKeepAlive, 8_000L)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching { (application as? AgyApp)?.session?.stop() }
        stopSelf()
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
            wakeLockExpiresAt = System.currentTimeMillis() + timeoutMs
        }
    }

    private fun renewWakeLockIfNearExpiry() {
        val now = System.currentTimeMillis()
        if (wakeLock == null || now >= wakeLockExpiresAt - 30_000L) {
            acquireWakeLock(WAKE_LOCK_RENEW_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
        wakeLockExpiresAt = 0L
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
                    setColor(ThemeTokens.ViewColors.PILL_BG)
                    cornerRadius = dp(24).toFloat()
                    setStroke(dp(1), 0x33FFFFFF.toInt())
                }
            }
            val statusDot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ThemeTokens.ViewColors.BRASS)
                }
            }
            val dotLp = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(8)
            }
            val tv = TextView(this).apply {
                text = currentStatus
                textSize = 12f
                maxLines = 1
                setTextColor(ThemeTokens.ViewColors.TEXT_LIGHT)
                setPadding(0, 0, dp(10), 0)
            }
            val stopBtn = TextView(this).apply {
                text = "停止"
                textSize = 12f
                setTextColor(ThemeTokens.ViewColors.TEXT_LIGHT)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(ThemeTokens.ViewColors.BTN_DARK_BG)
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
                setTextColor(ThemeTokens.ViewColors.TEXT_INK)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(ThemeTokens.ViewColors.ALLOW_GREEN)
                    cornerRadius = dp(12).toFloat()
                }
                visibility = View.GONE
            }
            val denyBtn = TextView(this).apply {
                text = "拒绝"
                textSize = 12f
                setTextColor(ThemeTokens.ViewColors.TEXT_LIGHT)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    setColor(ThemeTokens.ViewColors.DENY_RED)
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
                stopSelf()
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
        private const val WAKE_LOCK_TIMEOUT_MS = 5 * 60 * 1000L
        private const val WAKE_LOCK_RENEW_MS = 60 * 1000L
        private const val NOTIFICATION_TIMEOUT_MS = 6 * 60 * 1000L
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

        fun updateStatus(text: String) {
            currentStatus = text.take(40)
            val svc = instance ?: return
            val now = System.currentTimeMillis()
            if (now - lastStatusNotifyAt < 500L) return
            lastStatusNotifyAt = now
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

        fun renewWakeLockIfNeeded() {
            val svc = instance ?: return
            svc.renewWakeLockIfNearExpiry()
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
                .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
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
