package com.agyapp.client

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Display
import android.view.Surface
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 离屏虚拟屏（VirtualDisplay）后台控机管理器。
 * 提供线程安全的虚拟屏启停、动态 Surface 切换（TextureView 60fps 实时预览 / ImageReader 零拷贝截屏）、
 * 触摸与滑动定向注入、当前前台应用追踪以及迁移至物理主屏能力。
 */
object VirtualDisplayManager {

    private const val MAX_LONG_SIDE = 1440
    private const val MAX_IMAGES = 2
    private const val DISPLAY_NAME = "FoldAgyVirtualDisplay"

    private val lock = Any()
    private val captureLock = Object()
    private val main = Handler(android.os.Looper.getMainLooper())
    private val surfaceExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FoldAgyVdSurface").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastControlAt: Long = 0L

    private val idleStopRunnable = Runnable {
        val shouldStop = synchronized(lock) {
            virtualDisplay != null &&
                previewSurface == null &&
                (System.currentTimeMillis() - lastControlAt) >= 30_000L
        }
        if (shouldStop) {
            stop()
        }
    }

    private fun markControlActivity() {
        lastControlAt = System.currentTimeMillis()
        main.removeCallbacks(idleStopRunnable)
    }

    private fun scheduleIdleStopAfterDetach() {
        main.removeCallbacks(idleStopRunnable)
        main.postDelayed(idleStopRunnable, 30_000L)
    }

    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var readerThread: HandlerThread? = null
    private var readerHandler: Handler? = null
    private var previewSurface: Surface? = null
    private var displayId: Int = -1

    @Volatile
    var width: Int = 1080
        private set

    @Volatile
    var height: Int = 2340
        private set

    @Volatile
    private var captureRequested: Boolean = false

    private var cachedBitmap: Bitmap? = null

    @Volatile
    var paused: Boolean = false
        private set

    @Volatile
    var currentAppLabel: String = ""
        private set

    @Volatile
    var currentPackageName: String = ""
        private set

    fun togglePause(): Boolean {
        paused = !paused
        return paused
    }

    fun setPaused(p: Boolean) {
        paused = p
    }

    fun attachPreviewSurface(surface: Surface) {
        val ctx = appContext
        if (ctx != null && isPowerSaveMode(ctx)) {
            // 省电模式下禁用虚拟屏预览，仅保留后台控机能力
            return
        }
        markControlActivity()
        val vd = synchronized(lock) {
            previewSurface = surface
            virtualDisplay
        } ?: return
        surfaceExecutor.execute {
            runCatching {
                if (surface.isValid) {
                    vd.surface = surface
                }
            }
        }
    }

    fun detachPreviewSurface(surface: Surface? = null) {
        val pair = synchronized(lock) {
            if (surface != null && previewSurface !== surface) return
            previewSurface = null
            val vd = virtualDisplay ?: return
            val readerSurface = imageReader?.surface ?: return
            vd to readerSurface
        }
        scheduleIdleStopAfterDetach()
        surfaceExecutor.execute {
            val (vd, readerSurface) = pair
            runCatching {
                if (readerSurface.isValid) {
                    vd.surface = readerSurface
                }
            }
        }
    }

    fun ensureStarted(ctx: Context): Int = synchronized(lock) {
        appContext = ctx.applicationContext
        markControlActivity()
        val existing = virtualDisplay
        if (existing != null && displayId >= 0) {
            return displayId
        }
        releaseLocked()
        return runCatching {
            val dm = ctx.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val metrics = ctx.resources.displayMetrics
            val densityDpi = metrics.densityDpi.takeIf { it > 0 } ?: 420
            val rawW = metrics.widthPixels.takeIf { it > 0 } ?: 1080
            val rawH = metrics.heightPixels.takeIf { it > 0 } ?: 2340
            val maxSide = maxOf(rawW, rawH)
            val scale = if (maxSide > MAX_LONG_SIDE) MAX_LONG_SIDE.toFloat() / maxSide.toFloat() else 1f
            val targetW = ((rawW * scale).roundToInt().coerceAtLeast(320)) and 1.inv()
            val targetH = ((rawH * scale).roundToInt().coerceAtLeast(320)) and 1.inv()

            val thread = HandlerThread("FoldAgyVirtualDisplayReader").apply { start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, MAX_IMAGES)
            reader.setOnImageAvailableListener({ r ->
                val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                img.use { frame ->
                    if (captureRequested) {
                        val bmp = runCatching { imageToBitmap(frame) }.getOrNull()
                        synchronized(captureLock) {
                            cachedBitmap?.let { old -> if (!old.isRecycled) old.recycle() }
                            cachedBitmap = bmp
                            captureRequested = false
                            captureLock.notifyAll()
                        }
                    }
                }
            }, handler)

            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            val targetSurface = previewSurface?.takeIf { it.isValid } ?: reader.surface
            val vd = dm.createVirtualDisplay(
                DISPLAY_NAME,
                targetW,
                targetH,
                densityDpi,
                targetSurface,
                flags,
            )
            val id = vd?.display?.displayId ?: -1
            if (vd == null || id < 0) {
                runCatching { vd?.release() }
                runCatching { reader.setOnImageAvailableListener(null, null) }
                runCatching { reader.close() }
                runCatching { thread.quitSafely() }
                -1
            } else {
                width = targetW
                height = targetH
                readerThread = thread
                readerHandler = handler
                imageReader = reader
                virtualDisplay = vd
                displayId = id
                (appContext as? AgyApp)?.setVirtualDisplayActive(true)
                id
            }
        }.getOrElse {
            releaseLocked()
            -1
        }
    }

    private fun imageToBitmap(img: Image): Bitmap {
        val plane = img.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * img.width
        val paddedWidth = img.width + if (pixelStride > 0) rowPadding / pixelStride else 0
        val rawBmp = Bitmap.createBitmap(paddedWidth, img.height, Bitmap.Config.ARGB_8888)
        rawBmp.copyPixelsFromBuffer(buffer)
        if (paddedWidth != img.width) {
            val cropped = Bitmap.createBitmap(rawBmp, 0, 0, img.width, img.height)
            rawBmp.recycle()
            return cropped
        }
        return rawBmp
    }

    fun stop() = synchronized(lock) {
        releaseLocked()
    }

    fun currentDisplayId(): Int = synchronized(lock) {
        if (virtualDisplay != null) displayId else -1
    }

    fun isActive(): Boolean = synchronized(lock) {
        virtualDisplay != null && displayId >= 0
    }

    fun captureToFile(outPath: String): Boolean {
        markControlActivity()
        val outFile = File(outPath)
        outFile.parentFile?.mkdirs()

        val canUseReader = synchronized(lock) {
            previewSurface == null && imageReader != null
        }
        if (canUseReader) {
            val bmp = synchronized(captureLock) {
                cachedBitmap?.let { old -> if (!old.isRecycled) old.recycle() }
                cachedBitmap = null
                captureRequested = true
                runCatching { captureLock.wait(250L) }
                val result = cachedBitmap
                cachedBitmap = null
                captureRequested = false
                result
            }
            if (bmp != null && !bmp.isRecycled) {
                val ok = runCatching {
                    FileOutputStream(outFile).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    }
                    outFile.setReadable(true, false)
                    outFile.exists() && outFile.length() > 0L
                }.getOrDefault(false)
                if (!bmp.isRecycled) bmp.recycle()
                if (ok) return true
            }
        }

        val id = currentDisplayId()
        if (id < 0) return false
        return runCatching {
            val safePath = outPath.replace("\"", "\\\"")
            val proc = ProcessBuilder("su", "-c", "screencap -d $id -p \"$safePath\"")
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(5, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@runCatching false
            }
            outFile.setReadable(true, false)
            outFile.exists() && outFile.length() > 0L
        }.getOrDefault(false)
    }

    fun injectTap(normX: Float, normY: Float, longPress: Boolean = false) {
        markControlActivity()
        val id = currentDisplayId()
        if (id < 0) return
        val w = width
        val h = height
        val x = (normX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val y = (normY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        Thread {
            runCatching {
                val cmd = if (longPress) {
                    "input -d $id swipe $x $y $x $y 650"
                } else {
                    "input -d $id tap $x $y"
                }
                val proc = ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start()
                if (!proc.waitFor(3, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                }
            }
        }.start()
    }

    fun injectSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Int = 320,
    ) {
        markControlActivity()
        val id = currentDisplayId()
        if (id < 0) return
        val w = width
        val h = height
        val x1 = (startX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val y1 = (startY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        val x2 = (endX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val y2 = (endY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        val safeDuration = durationMs.coerceIn(140, 1000)
        Thread {
            runCatching {
                val proc = ProcessBuilder(
                    "su",
                    "-c",
                    "input -d $id swipe $x1 $y1 $x2 $y2 $safeDuration",
                )
                    .redirectErrorStream(true)
                    .start()
                if (!proc.waitFor(4, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                }
            }
        }.start()
    }

    fun refreshCurrentAppLabel(ctx: Context): String {
        val id = currentDisplayId()
        if (id < 0) return currentAppLabel
        val pkg = queryTopPackageOnDisplay(id)
        if (!pkg.isNullOrBlank()) {
            val label = runCatching {
                val pm = ctx.applicationContext.packageManager
                val info = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(info).toString().trim()
            }.getOrNull().orEmpty().ifBlank { pkg }
            currentPackageName = pkg
            currentAppLabel = label
        }
        return currentAppLabel
    }

    private fun queryTopPackageOnDisplay(id: Int): String? = runCatching {
        val script = """
            dumpsys activity containers 2>/dev/null | awk -v d="Display #$id" '
                index(${'$'}0, d) { in_d=1; next }
                in_d && /Display #[0-9]+/ { in_d=0 }
                in_d && match(${'$'}0, /ActivityRecord\{[0-9a-f]+ u[0-9]+ ([a-zA-Z0-9_.]+)\//) {
                    s=substr(${'$'}0, RSTART, RLENGTH);
                    sub(/.*u[0-9]+ /, "", s);
                    sub(/\/.*/, "", s);
                    print s;
                    exit
                }
            '
        """.trimIndent()
        val proc = ProcessBuilder("su", "-c", script)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        if (!proc.waitFor(3, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            return@runCatching null
        }
        out.lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotBlank() && it.contains('.') }
    }.getOrNull()

    fun moveToMainDisplay(ctx: Context? = null) {
        val id = currentDisplayId()
        if (id < 0) return
        val appContext = ctx?.applicationContext
        Thread {
            runCatching {
                val topPkg = queryTopPackageOnDisplay(id) ?: currentPackageName
                val script = """
                    tid=${'$'}(dumpsys activity containers 2>/dev/null | awk -v d="Display #$id" '
                        index(${'$'}0, d) { in_d=1; next }
                        in_d && /Display #[0-9]+/ { in_d=0 }
                        in_d && match(${'$'}0, /Task=\{[0-9a-f]+ #([0-9]+)/) {
                            s=substr(${'$'}0, RSTART, RLENGTH);
                            sub(/.*#/, "", s);
                            print s;
                            exit
                        }
                    ')
                    if [ -n "${'$'}tid" ]; then
                        am display move-stack "${'$'}tid" 0 && exit 0
                    fi
                    exit 1
                """.trimIndent()
                val proc = ProcessBuilder("su", "-c", script)
                    .redirectErrorStream(true)
                    .start()
                val ok = proc.waitFor(5, TimeUnit.SECONDS) && proc.exitValue() == 0
                if (!ok) {
                    if (proc.isAlive) proc.destroyForcibly()
                    if (!topPkg.isNullOrBlank() && appContext != null) {
                        val intent = appContext.packageManager.getLaunchIntentForPackage(topPkg)
                            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        if (intent != null) {
                            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                            appContext.startActivity(intent, opts.toBundle())
                        }
                    }
                }
            }
        }.start()
    }

    private fun releaseLocked() {
        main.removeCallbacks(idleStopRunnable)
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        runCatching { virtualDisplay?.release() }
        (appContext as? AgyApp)?.setVirtualDisplayActive(false)
        runCatching { readerThread?.quitSafely() }
        synchronized(captureLock) {
            cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
            cachedBitmap = null
            captureRequested = false
            captureLock.notifyAll()
        }
        virtualDisplay = null
        imageReader = null
        readerThread = null
        readerHandler = null
        previewSurface = null
        displayId = -1
        paused = false
        currentAppLabel = ""
        currentPackageName = ""
    }
}
