package com.agyapp.client

import android.content.Context
import android.graphics.Bitmap
import android.view.Display
import android.view.Surface
import com.agyapp.client.overlay.VirtualDisplayOverlayHost
import com.agyapp.client.virtualdisplay.VirtualDisplayController
import com.agyapp.client.virtualdisplay.VirtualDisplaySnapshot
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream

/**
 * 虚拟屏对外门面：全部委托给移植自 Eta 的 [VirtualDisplayController]。
 * 已移除旧版 30 秒空闲自动销毁、Surface 切换、screencap -d 截图、MAX_LONG_SIDE 缩放与 awk move-stack。
 */
object VirtualDisplayManager {

    internal val snapshots: StateFlow<VirtualDisplaySnapshot>
        get() = VirtualDisplayController.snapshots

    @Volatile
    var paused: Boolean = false
        private set

    @Volatile
    var currentAppLabel: String = "桌面"
        private set

    val width: Int
        get() = VirtualDisplayController.snapshots.value.width.takeIf { it > 0 } ?: 1080

    val height: Int
        get() = VirtualDisplayController.snapshots.value.height.takeIf { it > 0 } ?: 2400

    fun setStageExpanded(expanded: Boolean) {
        VirtualDisplayController.setStageExpanded(expanded)
    }

    fun setUserControlling(controlling: Boolean) {
        VirtualDisplayController.setUserControlling(controlling)
    }

    fun togglePause(): Boolean {
        paused = !paused
        return paused
    }

    fun setPaused(p: Boolean) {
        paused = p
    }

    @Suppress("UNUSED_PARAMETER")
    fun attachPreviewSurface(surface: Surface) {
        // 新版由 ImageReader 持续提供缓存帧，预览直接渲染 Bitmap，不再切换 Surface
        VirtualDisplayController.setStageExpanded(true)
    }

    @Suppress("UNUSED_PARAMETER")
    fun detachPreviewSurface(surface: Surface? = null) {
        VirtualDisplayController.setStageExpanded(false)
    }

    fun ensureStarted(ctx: Context): Int {
        val id = VirtualDisplayController.ensureVirtualDisplay(ctx.applicationContext) ?: Display.INVALID_DISPLAY
        if (id > 0) {
            (ctx.applicationContext as? AgyApp)?.setVirtualDisplayActive(true)
            VirtualDisplayOverlayHost.show(ctx.applicationContext)
        }
        return id
    }

    fun stop() {
        VirtualDisplayOverlayHost.hide()
        val ctx = AppCtx.get()
        if (ctx != null) {
            VirtualDisplayController.release(ctx)
            (ctx.applicationContext as? AgyApp)?.setVirtualDisplayActive(false)
        }
        paused = false
        currentAppLabel = "桌面"
    }

    fun currentDisplayId(): Int = VirtualDisplayController.currentDisplayId()

    fun isActive(): Boolean = VirtualDisplayController.snapshots.value.active && currentDisplayId() > 0

    fun captureToFile(outPath: String): Boolean {
        if (!isActive()) return false
        val bmp = VirtualDisplayController.captureScreenshotBitmap(waitUpToMs = 450L) ?: return false
        return runCatching {
            val f = File(outPath)
            f.parentFile?.mkdirs()
            FileOutputStream(f).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            f.exists() && f.length() > 0L
        }.getOrDefault(false)
    }

    fun injectTap(normX: Float, normY: Float, longPress: Boolean = false) {
        VirtualDisplayController.dispatchUserTapOnCanvas(normX, normY, longPress = longPress)
    }

    fun injectSwipe(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        durationMs: Int = 260,
    ) {
        VirtualDisplayController.dispatchUserSwipeOnCanvas(
            startNormX, startNormY, endNormX, endNormY, durationMs = durationMs,
        )
    }

    fun refreshCurrentAppLabel(ctx: Context): String {
        val pkg = VirtualDisplayController.snapshots.value.packageName
        if (pkg.isBlank()) {
            currentAppLabel = "桌面"
            return currentAppLabel
        }
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
        currentAppLabel = label
        return label
    }

    fun moveToMainDisplay(ctx: Context? = null): Boolean {
        val appCtx = ctx ?: AppCtx.get() ?: return false
        return VirtualDisplayController.handoffToMainDisplay(appCtx)
    }
}
