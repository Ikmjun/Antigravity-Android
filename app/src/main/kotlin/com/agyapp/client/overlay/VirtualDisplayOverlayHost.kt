package com.agyapp.client.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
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
import com.agyapp.client.VirtualDisplayManager
import com.agyapp.client.virtualdisplay.VirtualDisplayController
import com.itos.coui.theme.CouiTheme
import kotlin.math.roundToInt

/**
 * 精简虚拟屏实时预览悬浮窗宿主：
 * - 优先使用无障碍服务上下文挂载 TYPE_ACCESSIBILITY_OVERLAY（无需额外授权悬浮窗）；
 * - 退化时使用 TYPE_APPLICATION_OVERLAY（需 SYSTEM_ALERT_WINDOW）；
 * - 内部直接承载移植自 Eta 的 [VirtualDisplayStageSection]。
 */
object VirtualDisplayOverlayHost {

    private const val TAG = "agy"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var composeView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var owner: OverlayLifecycleOwner? = null

    fun show(context: Context) {
        val appCtx = context.applicationContext
        runOnMain {
            if (composeView != null) return@runOnMain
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
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (dm.widthPixels * 0.06f).roundToInt()
                y = (dm.heightPixels * 0.14f).roundToInt()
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
                        var paused by remember { mutableStateOf(VirtualDisplayManager.paused) }
                        val outerShape = RoundedCornerShape(24.dp)

                        Column(
                            modifier = Modifier
                                .width(236.dp)
                                .shadow(12.dp, outerShape)
                                .clip(outerShape)
                                .background(cs.background)
                                .padding(bottom = 8.dp),
                        ) {
                            // 顶部拖动手柄 + 关闭按钮
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            updatePosition(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (snap.active) "虚拟屏 #${snap.displayId}" else "虚拟屏",
                                    color = cs.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(cs.surface)
                                        .clickable {
                                            VirtualDisplayManager.stop()
                                            (appCtx as? AgyApp)?.session?.let { sess ->
                                                if (sess.virtualDisplayMode) {
                                                    sess.toggleVirtualDisplayMode()
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = "关闭",
                                        color = cs.onSurfaceVariant,
                                        fontSize = 11.sp,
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

    private fun updatePosition(dx: Int, dy: Int) {
        val wm = windowManager ?: return
        val v = composeView ?: return
        val lp = layoutParams ?: return
        lp.x += dx
        lp.y += dy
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
