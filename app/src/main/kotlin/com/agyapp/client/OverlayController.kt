package com.agyapp.client

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 全局悬浮视觉反馈与确认弹窗：
 * - 点击/长按/滑动时绘制不拦截触摸的半透明波纹或轨迹；
 * - phone-ctl ask 时弹出全局确认卡（允许 / 拒绝），阻塞等待结果。
 */
class OverlayController(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val wm: WindowManager
        get() = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun showTap(x: Float, y: Float) {
        if (!Settings.canDrawOverlays(context)) return
        main.post {
            showFxView(420L) { canvas, p ->
                val r = 18f + 56f * p
                val alpha = ((1f - p) * 220f).toInt().coerceIn(0, 255)
                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha, 200, 162, 75)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f * (1f - p * 0.4f)
                }
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha, 0, 229, 255)
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(x, y, r, ring)
                canvas.drawCircle(x, y, 10f * (1f - p * 0.5f), dot)
            }
        }
    }

    fun showLongPress(x: Float, y: Float, durMs: Long) {
        if (!Settings.canDrawOverlays(context)) return
        val dur = durMs.coerceIn(300L, 2000L)
        main.post {
            showFxView(dur) { canvas, p ->
                val r = 24f + 44f * p
                val alpha = ((1f - p * 0.7f) * 220f).toInt().coerceIn(0, 255)
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha / 3, 200, 162, 75)
                    style = Paint.Style.FILL
                }
                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha, 200, 162, 75)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawCircle(x, y, r, fill)
                canvas.drawCircle(x, y, r, ring)
            }
        }
    }

    fun showSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durMs: Long) {
        if (!Settings.canDrawOverlays(context)) return
        val dur = (durMs + 160L).coerceIn(280L, 1800L)
        main.post {
            showFxView(dur) { canvas, p ->
                val curX = x1 + (x2 - x1) * p
                val curY = y1 + (y2 - y1) * p
                val alpha = ((1f - p * 0.5f) * 230f).toInt().coerceIn(0, 255)
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha, 0, 229, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = 8f
                    strokeCap = Paint.Cap.ROUND
                }
                val head = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(alpha, 200, 162, 75)
                    style = Paint.Style.FILL
                }
                canvas.drawLine(x1, y1, curX, curY, line)
                canvas.drawCircle(curX, curY, 16f, head)
            }
        }
    }

    private fun showFxView(durationMs: Long, draw: (Canvas, Float) -> Unit) {
        runCatching {
            val view = object : View(context) {
                var progress = 0f
                override fun onDraw(canvas: Canvas) {
                    draw(canvas, progress)
                }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            val manager = wm
            manager.addView(view, lp)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    view.progress = it.animatedValue as Float
                    view.invalidate()
                }
                start()
            }
            main.postDelayed({ runCatching { manager.removeView(view) } }, durationMs + 40L)
        }
    }

    /** 弹出全局确认卡，阻塞等待用户点「允许」或「拒绝」（超时默认拒绝）。 */
    fun confirm(message: String, timeoutSec: Long = 55L): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val latch = CountDownLatch(1)
        val approved = AtomicBoolean(false)
        var cardView: View? = null

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
        ).toInt()

        main.post {
            runCatching {
                val manager = wm
                val root = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(18), dp(20), dp(16))
                    background = GradientDrawable().apply {
                        setColor(ThemeTokens.ViewColors.OVERLAY_CARD_BG)
                        cornerRadius = dp(18).toFloat()
                        setStroke(dp(1), 0xFFC8A24B.toInt())
                    }
                }
                val title = TextView(context).apply {
                    text = "agy 请求确认"
                    textSize = 16f
                    setTextColor(ThemeTokens.ViewColors.TEXT_LIGHT)
                }
                val body = TextView(context).apply {
                    text = message
                    textSize = 14f
                    setTextColor(ThemeTokens.ViewColors.TEXT_MUTED)
                    setPadding(0, dp(10), 0, dp(16))
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                fun finish(ok: Boolean) {
                    approved.set(ok)
                    cardView?.let { runCatching { manager.removeView(it) } }
                    cardView = null
                    latch.countDown()
                }
                val denyBtn = TextView(context).apply {
                    text = "拒绝"
                    textSize = 14f
                    setTextColor(ThemeTokens.ViewColors.TEXT_WARM)
                    setPadding(dp(18), dp(10), dp(18), dp(10))
                    background = GradientDrawable().apply {
                        setColor(ThemeTokens.ViewColors.RULE_BG)
                        cornerRadius = dp(12).toFloat()
                    }
                    setOnClickListener { finish(false) }
                }
                val allowBtn = TextView(context).apply {
                    text = "允许"
                    textSize = 14f
                    setTextColor(ThemeTokens.ViewColors.TEXT_INK)
                    setPadding(dp(18), dp(10), dp(18), dp(10))
                    background = GradientDrawable().apply {
                        setColor(ThemeTokens.ViewColors.BRASS)
                        cornerRadius = dp(12).toFloat()
                    }
                    setOnClickListener { finish(true) }
                }
                val gap = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(12), 1)
                }
                row.addView(denyBtn)
                row.addView(gap)
                row.addView(allowBtn)
                root.addView(title)
                root.addView(body)
                root.addView(row)

                val widthPx = (context.resources.displayMetrics.widthPixels * 0.88f).toInt()
                val lp = WindowManager.LayoutParams(
                    widthPx,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.CENTER
                }
                manager.addView(root, lp)
                cardView = root
            }.onFailure {
                latch.countDown()
            }
        }

        val done = latch.await(timeoutSec, TimeUnit.SECONDS)
        if (!done) {
            main.post {
                cardView?.let { runCatching { wm.removeView(it) } }
                cardView = null
            }
            return false
        }
        return approved.get()
    }
}
