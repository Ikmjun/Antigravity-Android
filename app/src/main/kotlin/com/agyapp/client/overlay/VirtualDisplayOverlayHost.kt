package com.agyapp.client.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import android.view.MotionEvent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.agyapp.client.AgyAccessibilityService
import com.agyapp.client.AgyApp
import com.agyapp.client.ThemeTokens
import com.agyapp.client.VirtualDisplayManager
import com.agyapp.client.virtualdisplay.VirtualDisplayController
import com.itos.coui.theme.CouiTheme
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 精简虚拟屏实时预览悬浮窗宿主（单窗口「展开 ↔ 贴边收起」双形态）：
 * - 优先使用无障碍服务上下文挂载 TYPE_ACCESSIBILITY_OVERLAY；
 * - 退化时使用 TYPE_APPLICATION_OVERLAY；
 * - 展开态承载 [VirtualDisplayStageSection]，收起态为贴边竖窄条实时预览。
 */
object VirtualDisplayOverlayHost {

    private const val TAG = "agy"
    private const val SIDE_PIP_WIDTH_DP = 48f
    private const val SIDE_PIP_HEIGHT_DP = 86f
    private const val EDGE_PEEK_WIDTH_DP = 14f
    private const val EDGE_PEEK_HEIGHT_DP = 64f
    private const val SIDE_MARGIN_DP = 8f
    private const val SIDE_VERTICAL_FRACTION = 0.12f
    private const val AUTO_SIDE_PARK_DELAY_MS = 1600L

    private val SmoothOutEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var draggingState = false
    private var userDockedManually = false
    private var parkAnimator: android.animation.ValueAnimator? = null
    private val autoSideParkRunnable = Runnable { maybeAutoPark() }

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var owner: OverlayLifecycleOwner? = null
    private var screenW: Int = 1080
    private var screenH: Int = 2400
    private var density: Float = 3f
    private var lastExpandedX: Int = 64
    private var lastExpandedY: Int = 320

    private var expandedState by mutableStateOf(true)
    private var edgeHiddenState by mutableStateOf(false)
    private var closingState by mutableStateOf(false)

    fun show(context: Context) {
        val appCtx = context.applicationContext
        runOnMain {
            if (composeView != null) {
                expandedState = true
                closingState = false
                syncWindowBounds(expanded = true)
                return@runOnMain
            }
            val service = AgyAccessibilityService.current()
            val overlayContext = service ?: appCtx
            val overlayType = if (service != null) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                if (!Settings.canDrawOverlays(appCtx)) {
                    Log.w(TAG, "[vdisp-overlay] 无障碍未连接且未授予悬浮窗权限，跳过挂载")
                    return@runOnMain
                }
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            val wm = overlayContext.getSystemService(WindowManager::class.java) ?: return@runOnMain
            val dm = overlayContext.resources.displayMetrics
            screenW = dm.widthPixels.coerceAtLeast(720)
            screenH = dm.heightPixels.coerceAtLeast(1280)
            density = dm.density.coerceAtLeast(1f)
            lastExpandedX = (screenW * 0.06f).roundToInt()
            lastExpandedY = (screenH * 0.14f).roundToInt()
            expandedState = true
            closingState = false

            val expandedW = (236f * density).roundToInt()
            val params = WindowManager.LayoutParams(
                expandedW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = lastExpandedX
                y = lastExpandedY
            }

            val lifecycleOwner = OverlayLifecycleOwner()
            lifecycleOwner.onCreate()
            lifecycleOwner.onResume()

            val view = ComposeView(overlayContext).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setContent {
                    val dark = isSystemInDarkTheme()
                    CouiTheme(darkTheme = dark) {
                        val cs = CouiTheme.colorScheme
                        val snap by VirtualDisplayController.snapshots.collectAsState()
                        var wasMaterializing by remember { mutableStateOf(false) }

                        LaunchedEffect(snap.materializingToMain) {
                            if (snap.materializingToMain) {
                                wasMaterializing = true
                                applyMaterializeWindowMode(true)
                            } else if (wasMaterializing) {
                                wasMaterializing = false
                                hide()
                                (appCtx as? AgyApp)?.session?.let { sess ->
                                    sess.virtualDisplayId = -1
                                    sess.virtualDisplayPaused = false
                                }
                            }
                        }

                        if (snap.materializingToMain) {
                            val corners = remember { resolveScreenCornerRadii(overlayContext) }
                            VirtualDisplayMaterializeOverlay(snap, corners)
                            return@CouiTheme
                        }
                        var paused by remember { mutableStateOf(VirtualDisplayManager.paused) }
                        var entered by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { entered = true }

                        val enterAlpha by animateFloatAsState(
                            targetValue = if (entered) 1f else 0f,
                            animationSpec = tween(durationMillis = 240, easing = SmoothOutEasing),
                            label = "vd_overlay_enter",
                        )
                        val expandFraction by animateFloatAsState(
                            targetValue = if (expandedState) 1f else 0f,
                            animationSpec = spring(
                                dampingRatio = 0.88f,
                                stiffness = 420f,
                                visibilityThreshold = 0.002f,
                            ),
                            finishedListener = {
                                if (closingState && !expandedState) {
                                    finalizeClose(appCtx)
                                } else if (!expandedState && !closingState) {
                                    // 收起动画完成后一次性吸边（窗口中心 vs 屏幕中线只算这一次）
                                    snapToNearestEdge(SIDE_PIP_WIDTH_DP)
                                }
                            },
                            label = "vd_overlay_expand",
                        )

                        // 位置只在 expandedState 真正变化时算一次，与尺寸完全解耦
                        LaunchedEffect(expandedState) {
                            if (!closingState) {
                                VirtualDisplayController.setStageExpanded(expandedState)
                                if (expandedState) {
                                    cancelAutoSidePark()
                                    restoreExpandedPosition()
                                } else {
                                    recordExpandedAnchor()
                                }
                            }
                        }

                        var pressed by remember { mutableStateOf(false) }
                        val pressScale by animateFloatAsState(
                            targetValue = if (pressed) 0.95f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 720f,
                            ),
                            label = "vd_overlay_press",
                        )

                        // A5: 仅负责尺寸（width/height），不改 lp.x/lp.y
                        LaunchedEffect(expandedState, expandFraction, edgeHiddenState) {
                            if (!closingState) {
                                syncWindowBoundsForFraction(expandedState)
                            }
                        }

                        // A1: 内容切换阈值 0.003f（与 Eta AgentOverlayCapsule.kt:215 一致）
                        if (expandedState || expandFraction > 0.003f) {
                            // A3: 圆角 16dp -> 24dp 连续过渡
                            val outerShape = RoundedCornerShape(lerp(16f, 24f, expandFraction).dp)
                            Column(
                                modifier = Modifier
                                    .width(236.dp)
                                    .graphicsLayer {
                                        alpha = enterAlpha * (0.25f + 0.75f * expandFraction)
                                        // A2 + A4: 展开缩放 0.68..1.0 并乘以按压缩放 0.95
                                        val s = (0.68f + 0.32f * expandFraction) * pressScale
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .clip(outerShape)
                                    .background(cs.background)
                                    .padding(bottom = 8.dp),
                            ) {
                                // 顶部手柄：用屏幕绝对坐标 MotionEvent.rawX/rawY 拖动（零延迟反馈、绝对不抖），轻点收起
                                var dragStartRawX by remember { mutableStateOf(0f) }
                                var dragStartRawY by remember { mutableStateOf(0f) }
                                var dragStartLpX by remember { mutableStateOf(0) }
                                var dragStartLpY by remember { mutableStateOf(0) }
                                var dragMoved by remember { mutableStateOf(false) }
                                @OptIn(ExperimentalComposeUiApi::class)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .pointerInteropFilter { ev ->
                                            val lp = this@VirtualDisplayOverlayHost.layoutParams ?: return@pointerInteropFilter false
                                            when (ev.actionMasked) {
                                                MotionEvent.ACTION_DOWN -> {
                                                    pressed = true
                                                    dragStartRawX = ev.rawX
                                                    dragStartRawY = ev.rawY
                                                    dragStartLpX = lp.x
                                                    dragStartLpY = lp.y
                                                    dragMoved = false
                                                    true
                                                }
                                                MotionEvent.ACTION_MOVE -> {
                                                    val dx = ev.rawX - dragStartRawX
                                                    val dy = ev.rawY - dragStartRawY
                                                    if (!dragMoved && hypot(dx, dy) >= 8f * density) {
                                                        dragMoved = true
                                                    }
                                                    if (dragMoved) {
                                                        setAbsolutePosition(
                                                            (dragStartLpX + dx).roundToInt(),
                                                            (dragStartLpY + dy).roundToInt(),
                                                        )
                                                    }
                                                    true
                                                }
                                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                                    pressed = false
                                                    if (ev.actionMasked == MotionEvent.ACTION_UP && !dragMoved) {
                                                        expandedState = false
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (paused) ThemeTokens.warning(dark) else ThemeTokens.success(dark)),
                                        )
                                        Text(
                                            text = if (paused) "已暂停 · #${snap.displayId}" else "运行中 · #${snap.displayId}",
                                            color = cs.onSurface,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    // 红色关闭按钮 ×：先收起动画，finishedListener 里按 Eta 顺序收尾
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(ThemeTokens.danger(dark))
                                            .clickable {
                                                if (!closingState) {
                                                    closingState = true
                                                    expandedState = false
                                                }
                                            },
                                    ) {
                                        Text(
                                            text = "×",
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }

                                VirtualDisplayStageSection(
                                    snapshot = snap,
                                    accent = cs.accent,
                                    isPaused = paused,
                                    onTakeOver = {
                                        paused = true
                                        VirtualDisplayManager.setPaused(true)
                                        VirtualDisplayController.setUserControlling(true)
                                    },
                                    onResumeAuto = {
                                        paused = false
                                        VirtualDisplayManager.setPaused(false)
                                        VirtualDisplayController.setUserControlling(false)
                                    },
                                    onFullscreen = {
                                        VirtualDisplayManager.moveToMainDisplay(appCtx)
                                    },
                                    onTapCanvas = { nx, ny, longPress ->
                                        VirtualDisplayController.dispatchUserTapOnCanvas(nx, ny, longPress = longPress)
                                    },
                                    onSwipeCanvas = { sx, sy, ex, ey, dur ->
                                        VirtualDisplayController.dispatchUserSwipeOnCanvas(sx, sy, ex, ey, durationMs = dur)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                )
                            }
                        } else if (edgeHiddenState) {
                            // 15. 贴边隐身态：14x64dp 极窄边缘把手，轻点即可唤醒 48x86dp 小窗
                            val onLeft = (this@VirtualDisplayOverlayHost.layoutParams?.x ?: screenW) < screenW / 2
                            val peekShape = if (onLeft) {
                                RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp)
                            } else {
                                RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp)
                            }
                            val indicatorColor = if (snap.active) cs.accent else cs.onSurfaceVariant
                            Box(
                                modifier = Modifier
                                    .width(EDGE_PEEK_WIDTH_DP.dp)
                                    .height(EDGE_PEEK_HEIGHT_DP.dp)
                                    .clip(peekShape)
                                    .background(cs.surface.copy(alpha = 0.86f))
                                    .clickable {
                                        edgeHiddenState = false
                                        snapToNearestEdge(SIDE_PIP_WIDTH_DP)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(indicatorColor),
                                )
                            }
                        } else {
                            // C1 + C2: Eta 精确规格 48x86dp 侧边 PiP、12dp 圆角、顶部 2dp 状态点
                            val stripShape = RoundedCornerShape(12.dp)
                            LaunchedEffect(expandedState, snap.active) {
                                if (!expandedState && snap.active && !closingState) {
                                    scheduleAutoSidePark()
                                }
                            }

                            var pipStartRawX by remember { mutableStateOf(0f) }
                            var pipStartRawY by remember { mutableStateOf(0f) }
                            var pipStartLpX by remember { mutableStateOf(0) }
                            var pipStartLpY by remember { mutableStateOf(0) }
                            var pipMoved by remember { mutableStateOf(false) }

                            @OptIn(ExperimentalComposeUiApi::class)
                            Box(
                                modifier = Modifier
                                    .width(SIDE_PIP_WIDTH_DP.dp)
                                    .height(SIDE_PIP_HEIGHT_DP.dp)
                                    .graphicsLayer {
                                        alpha = enterAlpha
                                        scaleX = pressScale
                                        scaleY = pressScale
                                    }
                                    .clip(stripShape)
                                    .background(cs.surface)
                                    .pointerInteropFilter { ev ->
                                        val lp = this@VirtualDisplayOverlayHost.layoutParams ?: return@pointerInteropFilter false
                                        when (ev.actionMasked) {
                                            MotionEvent.ACTION_DOWN -> {
                                                pressed = true
                                                pipStartRawX = ev.rawX
                                                pipStartRawY = ev.rawY
                                                pipStartLpX = lp.x
                                                pipStartLpY = lp.y
                                                pipMoved = false
                                                true
                                            }
                                            MotionEvent.ACTION_MOVE -> {
                                                val dx = ev.rawX - pipStartRawX
                                                val dy = ev.rawY - pipStartRawY
                                                if (!pipMoved && hypot(dx, dy) >= 8f * density) {
                                                    pipMoved = true
                                                    draggingState = true
                                                    cancelAutoSidePark()
                                                }
                                                if (pipMoved) {
                                                    setAbsolutePosition(
                                                        (pipStartLpX + dx).roundToInt(),
                                                        (pipStartLpY + dy).roundToInt(),
                                                    )
                                                }
                                                true
                                            }
                                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                                pressed = false
                                                draggingState = false
                                                if (ev.actionMasked == MotionEvent.ACTION_UP) {
                                                    if (!pipMoved) {
                                                        cancelAutoSidePark()
                                                        edgeHiddenState = false
                                                        expandedState = true
                                                    } else {
                                                        val netDx = ev.rawX - pipStartRawX
                                                        val nearRight = lp.x + (SIDE_PIP_WIDTH_DP * density) >= screenW - 20f * density
                                                        val nearLeft = lp.x <= 20f * density
                                                        val pushToEdge = (nearRight && netDx > 24f * density) || (nearLeft && netDx < -24f * density)
                                                        if (pushToEdge) {
                                                            cancelAutoSidePark()
                                                            userDockedManually = true
                                                            edgeHiddenState = true
                                                            val peekW = (EDGE_PEEK_WIDTH_DP * density).roundToInt()
                                                            lp.x = if (nearLeft) 0 else (screenW - peekW).coerceAtLeast(0)
                                                            runCatching { windowManager?.updateViewLayout(composeView, lp) }
                                                        } else {
                                                            val defaultX = defaultSideParkX()
                                                            val defaultY = defaultSideParkY()
                                                            val dist = hypot((lp.x - defaultX).toFloat(), (lp.y - defaultY).toFloat())
                                                            if (dist > 24f * density) {
                                                                userDockedManually = true
                                                            }
                                                            snapToNearestEdge(SIDE_PIP_WIDTH_DP)
                                                        }
                                                    }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                            ) {
                                val frame = snap.frame
                                if (frame != null) {
                                    Image(
                                        bitmap = frame,
                                        contentDescription = "虚拟屏预览",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                // 顶部 2dp 状态点（运行中绿 / 暂停橙）
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 4.dp)
                                        .size(2.dp)
                                        .clip(CircleShape)
                                        .background(if (paused) ThemeTokens.warning(dark) else ThemeTokens.success(dark)),
                                )
                            }
                        }
                    }
                }
            }

            runCatching {
                wm.addView(view, params)
                windowManager = wm
                composeView = view
                layoutParams = params
                owner = lifecycleOwner
                VirtualDisplayController.setStageExpanded(true)
                Log.i(TAG, "[vdisp-overlay] mounted type=$overlayType")
            }.onFailure { e ->
                Log.w(TAG, "[vdisp-overlay] addView failed: ${e.message}", e)
                lifecycleOwner.onDestroy()
            }
        }
    }

    private fun finalizeClose(appCtx: Context) {
        runOnMain {
            VirtualDisplayController.setStageExpanded(false)
            hide()
            (appCtx as? AgyApp)?.session?.let { sess ->
                // 点 × 关掉虚拟屏 = 同时停掉仍在跑的会话：否则 agent 还会在后台继续跑、继续操作刚被关掉的虚拟屏。
                // waiting 里排队的消息也清掉，避免取消回执触发 pumpWaiting 又把会话拉起来。
                val running = sess.runningSessions.toList()
                running.forEach { sid ->
                    runCatching { sess.waiting.remove(sid) }
                    runCatching { sess.cancel(sid) }
                }
                // 手动接管（已暂停）的标记一并复位，下次再开虚拟屏恢复正常自动执行
                VirtualDisplayController.setUserControlling(false)
                VirtualDisplayManager.setPaused(false)
                sess.virtualDisplayMode = false
                sess.virtualDisplayId = -1
                sess.virtualDisplayPaused = false
                appCtx.getSharedPreferences("agy", 0).edit()
                    .putBoolean("virtual_display_mode", false)
                    .apply()
            }
            VirtualDisplayManager.stop()
            closingState = false
        }
    }

    private fun resolveScreenCornerRadii(ctx: Context): ScreenCornerRadii {
        val fallbackPx = 28f * density
        val radiusPx = runCatching {
            val disp = ctx.display ?: return@runCatching fallbackPx
            val positions = listOf(
                android.view.RoundedCorner.POSITION_TOP_LEFT,
                android.view.RoundedCorner.POSITION_TOP_RIGHT,
                android.view.RoundedCorner.POSITION_BOTTOM_LEFT,
                android.view.RoundedCorner.POSITION_BOTTOM_RIGHT,
            )
            positions.mapNotNull { pos -> disp.getRoundedCorner(pos)?.radius?.toFloat() }
                .filter { it > 0f }
                .maxOrNull() ?: fallbackPx
        }.getOrDefault(fallbackPx)
        return ScreenCornerRadii(radius = radiusPx)
    }

    private fun applyMaterializeWindowMode(materializing: Boolean) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        if (materializing) {
            lp.width = WindowManager.LayoutParams.MATCH_PARENT
            lp.height = WindowManager.LayoutParams.MATCH_PARENT
            lp.x = 0
            lp.y = 0
            lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            lastAppliedW = lp.width
            lastAppliedH = lp.height
            runCatching { wm.updateViewLayout(v, lp) }
        }
    }

    fun hide() {
        runOnMain {
            VirtualDisplayController.setStageExpanded(false)
            val v = composeView
            val wm = windowManager
            composeView = null
            windowManager = null
            layoutParams = null
            if (v != null && wm != null) {
                runCatching { wm.removeViewImmediate(v) }
            }
            owner?.onDestroy()
            owner = null
        }
    }

    fun destroy() = hide()

    private var lastAppliedW: Int = -1
    private var lastAppliedH: Int = -1

    private fun defaultSideParkX(): Int {
        val wPx = (SIDE_PIP_WIDTH_DP * density).roundToInt()
        val marginPx = (SIDE_MARGIN_DP * density).roundToInt()
        return (screenW - wPx - marginPx).coerceAtLeast(0)
    }

    private fun defaultSideParkY(): Int {
        val hPx = (SIDE_PIP_HEIGHT_DP * density).roundToInt()
        val avail = (screenH - hPx).coerceAtLeast(0)
        return (avail * SIDE_VERTICAL_FRACTION).roundToInt()
    }

    private fun scheduleAutoSidePark() {
        mainHandler.removeCallbacks(autoSideParkRunnable)
        mainHandler.postDelayed(autoSideParkRunnable, AUTO_SIDE_PARK_DELAY_MS)
    }

    private fun cancelAutoSidePark() {
        mainHandler.removeCallbacks(autoSideParkRunnable)
        parkAnimator?.cancel()
        parkAnimator = null
    }

    private fun maybeAutoPark() {
        if (!VirtualDisplayController.snapshots.value.active) return
        if (expandedState || draggingState || closingState || userDockedManually) return
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val startX = lp.x
        val startY = lp.y
        val targetX = defaultSideParkX()
        val targetY = defaultSideParkY()
        if (startX == targetX && startY == targetY) return
        parkAnimator?.cancel()
        parkAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360L
            interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                lp.x = (startX + (targetX - startX) * f).roundToInt()
                lp.y = (startY + (targetY - startY) * f).roundToInt()
                runCatching { wm.updateViewLayout(v, lp) }
            }
            start()
        }
    }

    private fun recordExpandedAnchor() {
        val lp = layoutParams ?: return
        lastExpandedX = lp.x
        lastExpandedY = lp.y
    }

    private fun restoreExpandedPosition() {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val wPx = (236f * density).roundToInt()
        val targetX = lastExpandedX.coerceIn(0, (screenW - wPx).coerceAtLeast(0))
        val targetY = lastExpandedY.coerceIn(0, (screenH - 200).coerceAtLeast(0))
        val startX = lp.x
        val startY = lp.y
        if (startX == targetX && startY == targetY) return
        parkAnimator?.cancel()
        parkAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240L
            interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                lp.x = (startX + (targetX - startX) * f).roundToInt()
                lp.y = (startY + (targetY - startY) * f).roundToInt()
                runCatching { wm.updateViewLayout(v, lp) }
            }
            start()
        }
    }

    private fun syncWindowBoundsForFraction(expanded: Boolean) {
        if (parkAnimator?.isRunning == true) return
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val newW = when {
            expanded -> (236f * density).roundToInt()
            edgeHiddenState -> (EDGE_PEEK_WIDTH_DP * density).roundToInt()
            else -> (SIDE_PIP_WIDTH_DP * density).roundToInt()
        }
        val newH = when {
            expanded -> WindowManager.LayoutParams.WRAP_CONTENT
            edgeHiddenState -> (EDGE_PEEK_HEIGHT_DP * density).roundToInt()
            else -> (SIDE_PIP_HEIGHT_DP * density).roundToInt()
        }
        if (newW == lastAppliedW && newH == lastAppliedH) return
        lp.width = newW
        lp.height = newH
        lastAppliedW = newW
        lastAppliedH = newH
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun syncWindowBounds(expanded: Boolean, aspectRatio: Float = 9f / 19.5f) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val marginPx = (6f * density).roundToInt()
        if (expanded) {
            val wPx = (236f * density).roundToInt()
            lp.width = wPx
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT
            lp.x = lastExpandedX.coerceIn(0, (screenW - wPx).coerceAtLeast(0))
            lp.y = lastExpandedY.coerceIn(0, (screenH - 200).coerceAtLeast(0))
        } else {
            // 记录展开前位置，并吸附到最近屏幕边缘
            lastExpandedX = lp.x
            lastExpandedY = lp.y
            val wDp = ((screenW / density) / 5f).coerceIn(88f, 112f)
            val maxHDp = (screenH / density) * 0.60f
            val hDp = (wDp / aspectRatio.coerceIn(0.38f, 0.75f)).coerceIn(140f, maxHDp)
            val wPx = (wDp * density).roundToInt()
            val hPx = (hDp * density).roundToInt()
            lp.width = wPx
            lp.height = hPx
            val center = lp.x + wPx / 2
            lp.x = if (center < screenW / 2) marginPx else (screenW - wPx - marginPx).coerceAtLeast(0)
            lp.y = lp.y.coerceIn(marginPx, (screenH - hPx - marginPx).coerceAtLeast(marginPx))
        }
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun snapToNearestEdge(collapsedWidthDp: Float) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val marginPx = (6f * density).roundToInt()
        val wPx = (collapsedWidthDp * density).roundToInt()
        val center = lp.x + wPx / 2
        lp.x = if (center < screenW / 2) marginPx else (screenW - wPx - marginPx).coerceAtLeast(0)
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun setAbsolutePosition(absX: Int, absY: Int) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        val clampedX = absX.coerceIn(0, (screenW - 80).coerceAtLeast(0))
        val clampedY = absY.coerceIn(0, (screenH - 120).coerceAtLeast(0))
        if (lp.x == clampedX && lp.y == clampedY) return
        lp.x = clampedX
        lp.y = clampedY
        if (expandedState) {
            lastExpandedX = lp.x
            lastExpandedY = lp.y
        }
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun updatePosition(dx: Int, dy: Int) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        lp.x = (lp.x + dx).coerceIn(0, (screenW - 80).coerceAtLeast(0))
        lp.y = (lp.y + dy).coerceIn(0, (screenH - 120).coerceAtLeast(0))
        if (expandedState) {
            lastExpandedX = lp.x
            lastExpandedY = lp.y
        }
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val store = ViewModelStore()
        private val savedStateController = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore: ViewModelStore get() = store
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun onCreate() {
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }

        fun onResume() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onDestroy() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            store.clear()
        }
    }
}
