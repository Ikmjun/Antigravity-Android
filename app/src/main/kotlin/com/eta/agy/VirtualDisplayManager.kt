package com.eta.agy

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.view.Display
import android.view.Surface
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 离屏虚拟屏（VirtualDisplay）后台控机管理器。
 * 提供线程安全的虚拟屏启停、动态 Surface 切换（TextureView 60fps 实时预览 / ImageReader 零拷贝截屏）、
 * 触摸与滑动定向注入、当前前台应用追踪以及迁移至物理主屏能力。
 */
object VirtualDisplayManager {

    const val WIDTH = 1080
    const val HEIGHT = 2340
    private const val MAX_IMAGES = 2
    private const val DISPLAY_NAME = "FoldAgyVirtualDisplay"

    private val lock = Any()
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var displayId: Int = -1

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

    fun attachPreviewSurface(surface: Surface) = synchronized(lock) {
        previewSurface = surface
        val vd = virtualDisplay ?: return@synchronized
        runCatching { vd.surface = surface }
    }

    fun detachPreviewSurface(surface: Surface? = null) = synchronized(lock) {
        if (surface != null && previewSurface !== surface) return@synchronized
        previewSurface = null
        val vd = virtualDisplay ?: return@synchronized
        val readerSurface = imageReader?.surface
        if (readerSurface != null && readerSurface.isValid) {
            runCatching { vd.surface = readerSurface }
        }
    }

    fun ensureStarted(ctx: Context): Int = synchronized(lock) {
        val existing = virtualDisplay
        if (existing != null && displayId >= 0) {
            return displayId
        }
        releaseLocked()
        return runCatching {
            val dm = ctx.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val densityDpi = ctx.resources.displayMetrics.densityDpi.takeIf { it > 0 } ?: 420
            val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, MAX_IMAGES)
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            val targetSurface = previewSurface?.takeIf { it.isValid } ?: reader.surface
            val vd = dm.createVirtualDisplay(
                DISPLAY_NAME,
                WIDTH,
                HEIGHT,
                densityDpi,
                targetSurface,
                flags,
            )
            val id = vd?.display?.displayId ?: -1
            if (vd == null || id < 0) {
                runCatching { vd?.release() }
                runCatching { reader.close() }
                -1
            } else {
                imageReader = reader
                virtualDisplay = vd
                displayId = id
                id
            }
        }.getOrElse {
            releaseLocked()
            -1
        }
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
        val outFile = File(outPath)
        outFile.parentFile?.mkdirs()

        val capturedFromReader = synchronized(lock) {
            if (previewSurface != null) return@synchronized false
            val reader = imageReader ?: return@synchronized false
            runCatching {
                val image = reader.acquireLatestImage() ?: return@runCatching false
                image.use { img ->
                    val plane = img.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * img.width
                    val paddedWidth = img.width + if (pixelStride > 0) rowPadding / pixelStride else 0
                    val rawBmp = Bitmap.createBitmap(paddedWidth, img.height, Bitmap.Config.ARGB_8888)
                    var finalBmp: Bitmap = rawBmp
                    try {
                        rawBmp.copyPixelsFromBuffer(buffer)
                        if (paddedWidth != img.width) {
                            finalBmp = Bitmap.createBitmap(rawBmp, 0, 0, img.width, img.height)
                            rawBmp.recycle()
                        }
                        FileOutputStream(outFile).use { fos ->
                            finalBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                        outFile.setReadable(true, false)
                        outFile.exists() && outFile.length() > 0L
                    } finally {
                        if (!finalBmp.isRecycled) finalBmp.recycle()
                        if (!rawBmp.isRecycled) rawBmp.recycle()
                    }
                }
            }.getOrDefault(false)
        }
        if (capturedFromReader) return true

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
        val id = currentDisplayId()
        if (id < 0) return
        val x = (normX.coerceIn(0f, 1f) * (WIDTH - 1)).roundToInt().coerceIn(0, WIDTH - 1)
        val y = (normY.coerceIn(0f, 1f) * (HEIGHT - 1)).roundToInt().coerceIn(0, HEIGHT - 1)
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
        val id = currentDisplayId()
        if (id < 0) return
        val x1 = (startX.coerceIn(0f, 1f) * (WIDTH - 1)).roundToInt().coerceIn(0, WIDTH - 1)
        val y1 = (startY.coerceIn(0f, 1f) * (HEIGHT - 1)).roundToInt().coerceIn(0, HEIGHT - 1)
        val x2 = (endX.coerceIn(0f, 1f) * (WIDTH - 1)).roundToInt().coerceIn(0, WIDTH - 1)
        val y2 = (endY.coerceIn(0f, 1f) * (HEIGHT - 1)).roundToInt().coerceIn(0, HEIGHT - 1)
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
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        virtualDisplay = null
        imageReader = null
        previewSurface = null
        displayId = -1
        paused = false
        currentAppLabel = ""
        currentPackageName = ""
    }
}
