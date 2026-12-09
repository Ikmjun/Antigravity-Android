package com.agyapp.client

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 端侧 OCR 兜底识别：
 * 当无障碍树与 dumpsys View Hierarchy 均无法解析（如游戏、Canvas、自绘界面）时，
 * 通过 MLKit 中文 OCR（若已引入）提取屏幕文字及坐标框，转换为与 /parse_ui 一致的 UiNodeInfo 列表。
 * 使用反射调用 MLKit，确保在无 MLKit 依赖的离线环境中仍可正常编译并安全降级。
 */
object OcrFallback {
    private const val TAG = "OcrFallback"
    private const val OCR_TIMEOUT_SECONDS = 5L
    private const val MIN_INTERVAL_NORMAL_MS = 5_000L
    private const val MIN_INTERVAL_POWER_SAVE_MS = 15_000L
    private const val MAX_NODES = 120

    private val rateLock = Any()
    private val lastRunByPkg = HashMap<String, Long>()

    fun recognizeNodes(srcPath: String, pkg: String = "", ctx: Context? = null): List<UiNodeInfo> {
        val key = pkg.ifBlank { "_global_" }
        val minInterval = if (ctx != null && isPowerSaveMode(ctx)) {
            MIN_INTERVAL_POWER_SAVE_MS
        } else {
            MIN_INTERVAL_NORMAL_MS
        }
        val now = System.currentTimeMillis()
        synchronized(rateLock) {
            val prev = lastRunByPkg[key] ?: 0L
            if (now - prev < minInterval) {
                return emptyList()
            }
            lastRunByPkg[key] = now
        }
        val file = File(srcPath)
        if (!file.exists() || !file.canRead()) return emptyList()
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return emptyList()
        return try {
            recognizeWithMlKit(bitmap, pkg)
        } catch (t: Throwable) {
            Log.w(TAG, "OCR fallback unavailable or failed: ${t.message}")
            emptyList()
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun recognizeWithMlKit(bitmap: Bitmap, pkg: String): List<UiNodeInfo> {
        val optsBuilderCls = Class.forName("com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions\$Builder")
        val optsBuilder = optsBuilderCls.getDeclaredConstructor().newInstance()
        val options = optsBuilderCls.getMethod("build").invoke(optsBuilder)

        val optsInterface = Class.forName("com.google.mlkit.vision.text.TextRecognizerOptionsInterface")
        val recognitionCls = Class.forName("com.google.mlkit.vision.text.TextRecognition")
        val client = recognitionCls.getMethod("getClient", optsInterface).invoke(null, options)
        try {
            val inputImageCls = Class.forName("com.google.mlkit.vision.common.InputImage")
            val inputImage = inputImageCls
                .getMethod("fromBitmap", Bitmap::class.java, Int::class.javaPrimitiveType)
                .invoke(null, bitmap, 0)

            val task = client.javaClass.getMethod("process", inputImageCls).invoke(client, inputImage)
            val taskCls = Class.forName("com.google.android.gms.tasks.Task")
            val tasksCls = Class.forName("com.google.android.gms.tasks.Tasks")
            val textResult = tasksCls
                .getMethod("await", taskCls, Long::class.javaPrimitiveType, TimeUnit::class.java)
                .invoke(null, task, OCR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                ?: return emptyList()

            val blocks = textResult.javaClass.getMethod("getTextBlocks").invoke(textResult) as? List<*>
                ?: return emptyList()

            val out = ArrayList<UiNodeInfo>(32)
            val bmpW = bitmap.width
            val bmpH = bitmap.height

            for (block in blocks) {
                if (block == null || out.size >= MAX_NODES) break
                val lines = block.javaClass.getMethod("getLines").invoke(block) as? List<*> ?: continue
                for (line in lines) {
                    if (line == null || out.size >= MAX_NODES) break
                    val txt = (line.javaClass.getMethod("getText").invoke(line) as? String)?.trim().orEmpty()
                    if (txt.isEmpty()) continue
                    val box = line.javaClass.getMethod("getBoundingBox").invoke(line) as? Rect ?: continue
                    val clipped = Rect(
                        box.left.coerceIn(0, bmpW),
                        box.top.coerceIn(0, bmpH),
                        box.right.coerceIn(0, bmpW),
                        box.bottom.coerceIn(0, bmpH),
                    )
                    if (clipped.width() < 8 || clipped.height() < 8) continue

                    out.add(
                        UiNodeInfo(
                            id = out.size + 1,
                            pkg = pkg,
                            className = "OcrText",
                            text = txt,
                            desc = "",
                            viewId = "",
                            bounds = clipped,
                            clickable = true,
                            editable = false,
                            scrollable = false,
                            checkable = false,
                            checked = false,
                            node = null,
                        ),
                    )
                }
            }
            return out
        } finally {
            runCatching { client.javaClass.getMethod("close").invoke(client) }
        }
    }
}
