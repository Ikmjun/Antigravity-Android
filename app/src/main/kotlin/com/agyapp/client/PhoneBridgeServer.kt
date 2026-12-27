package com.agyapp.client

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * 本地仅回环 HTTP Bridge（127.0.0.1 + 随机端口 + X-FoldAgy-Token 鉴权）：
 * 供 shell 内的 phone-ctl 调用无障碍节点、剪贴板 UTF-8 注入、应用名解析、
 * dumpsys View Hierarchy 兜底与 SoM 标号截图压缩。
 */
class PhoneBridgeServer(
    private val context: Context,
    private val onPortReady: (Int) -> Unit = {},
) {

    private val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
    private val main = Handler(Looper.getMainLooper())
    private val pool: ExecutorService = Executors.newFixedThreadPool(8) { r ->
        Thread(r, "agy-bridge-conn").apply { isDaemon = true }
    }
    private val overlay = OverlayController(context)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    @Synchronized
    fun start() {
        if (running) return
        running = true
        Thread({
            runCatching {
                val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
                serverSocket = ss
                activePort = ss.localPort
                writeEnvFile(ss.localPort, token)
                main.post { onPortReady(ss.localPort) }
                while (running && !ss.isClosed) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    pool.execute {
                        runCatching { handle(sock) }.onFailure { e ->
                            Log.w("agy-bridge", "handle failed", e)
                            runCatching { writeHttp(sock, 500, "INTERNAL_ERROR") }
                        }
                    }
                }
            }
            running = false
            activePort = 0
        }, "agy-bridge").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        activePort = 0
    }

    // 注意：bridge.env 会被 Linux 后端 chroot 通过 /usr/local/lib/agyapp/host 挂载读取，
    // 不修改它的权限与 bind 结构（见 Backends.runnerScript）。
    private fun writeEnvFile(port: Int, tok: String) {
        val env = File(context.filesDir, "bridge.env")
        env.writeText("BRIDGE_PORT=$port\nBRIDGE_TOKEN=$tok\n")
        env.setReadable(true, true)
        bridgeEnvPath = env.absolutePath
    }

    private fun handle(sock: Socket) {
        sock.use { s ->
            s.soTimeout = 15000
            val ins = s.getInputStream()
            val headerBytes = readUntilHeaderEnd(ins) ?: return
            val headerText = headerBytes.toString(Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val first = lines.firstOrNull()?.split(" ") ?: return
            if (first.size < 2) return
            val method = first[0].uppercase()
            val rawTarget = first[1]
            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = parseQuery(if (qIdx >= 0) rawTarget.substring(qIdx + 1) else "")

            var reqToken = ""
            var contentLen = 0
            for (i in 1 until lines.size) {
                val line = lines[i]
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val k = line.substring(0, colon).trim().lowercase()
                val v = line.substring(colon + 1).trim()
                if (k == "x-foldagy-token") reqToken = v
                if (k == "content-length") contentLen = v.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            }

            if (token.isEmpty() || !MessageDigest.isEqual(
                    reqToken.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8),
                )
            ) {
                writeHttp(s, 403, "Forbidden")
                return
            }
            if (path !in ALLOWED_PATHS) {
                writeHttp(s, 404, "NOT_FOUND")
                return
            }
            if (requiresPost(path) && method != "POST") {
                writeHttp(s, 405, "METHOD_NOT_ALLOWED")
                return
            }

            val body = if (contentLen > 0) readExact(ins, contentLen).toString(Charsets.UTF_8) else ""
            val (code, resp) = dispatch(method, path, query, body)
            writeHttp(s, code, resp)
        }
    }

    private fun dispatch(
        method: String,
        path: String,
        query: Map<String, String>,
        body: String,
    ): Pair<Int, String> {
        return when (path) {
            "/a11y_ready" -> 200 to if (AgyAccessibilityService.isReady()) "1" else "0"

            "/ui_sig" -> 200 to (AgyAccessibilityService.instance?.currentSig() ?: "NONE")

            "/wait_change" -> {
                val prev = query["sig"].orEmpty()
                val maxMs = (query["max"]?.toLongOrNull() ?: 850L).coerceIn(50L, 5000L)
                val changed = AgyAccessibilityService.waitChange(prev, maxMs)
                200 to if (changed) "CHANGED" else "TIMEOUT"
            }

            "/target_bounds" -> {
                val r = AgyAccessibilityService.instance?.currentTargetBounds()?.takeIf { !it.isEmpty }
                    ?: UiSnapshotHolder.targetBounds
                if (r.isEmpty) 200 to "NO_BOUNDS"
                else 200 to "${r.left} ${r.top} ${r.right} ${r.bottom}"
            }

            "/parse_ui" -> {
                val pkg = query["pkg"].orEmpty()
                if (SecurityGuard.isBlockedTarget(pkg)) return 200 to "[SECURITY_BLOCKED]"
                val a11yText = AgyAccessibilityService.instance?.captureUiText().orEmpty()
                if (a11yText == "[SECURITY_BLOCKED]") return 200 to "[SECURITY_BLOCKED]"
                if (a11yText.isNotEmpty()) return 200 to a11yText
                val vhPath = query["vh"].orEmpty()
                if (vhPath.isNotEmpty()) {
                    if (!isAllowedReadPath(vhPath)) return 403 to "FORBIDDEN_PATH"
                    val vhOut = parseViewHierarchyFile(File(vhPath), pkg)
                    if (vhOut.isNotEmpty()) return 200 to vhOut
                }
                val srcPath = query["src"].orEmpty()
                if (srcPath.isNotEmpty()) {
                    if (!isAllowedReadPath(srcPath)) return 403 to "FORBIDDEN_PATH"
                    val ocrNodes = OcrFallback.recognizeNodes(srcPath, pkg, context)
                    if (ocrNodes.isNotEmpty()) {
                        val combinedText = ocrNodes.joinToString(" ") { it.text }
                        if (SecurityGuard.isBlockedScreenText(combinedText)) {
                            return 200 to "[SECURITY_BLOCKED]"
                        }
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(srcPath, opts)
                        val dm = context.resources.displayMetrics
                        val rw = if (opts.outWidth > 0) opts.outWidth else dm.widthPixels
                        val rh = if (opts.outHeight > 0) opts.outHeight else dm.heightPixels
                        val rootRect = Rect(0, 0, rw, rh)
                        UiSnapshotHolder.update("ocr", pkg, rootRect, ocrNodes)
                        return 200 to AgyAccessibilityService.formatNodes("ocr", pkg, rootRect, ocrNodes)
                    }
                }
                200 to ""
            }

            "/node_click" -> {
                val id = query["id"]?.toIntOrNull() ?: return 200 to "NOT_FOUND"
                val svc = AgyAccessibilityService.instance
                if (svc != null) {
                    val res = svc.clickNode(id)
                    if (res != "NOT_FOUND") return 200 to res
                }
                val item = UiSnapshotHolder.findById(id) ?: return 200 to "NOT_FOUND"
                if (SecurityGuard.isBlockedTarget(item.pkg) || SecurityGuard.isBlockedScreenText(item.text)) {
                    return 200 to "[SECURITY_BLOCKED]"
                }
                200 to "FALLBACK_TAP ${item.cx} ${item.cy}"
            }

            "/node_set_text" -> {
                val id = query["id"]?.toIntOrNull() ?: return 200 to "FAIL"
                val svc = AgyAccessibilityService.instance ?: return 200 to "FAIL"
                200 to svc.setNodeText(id, body)
            }

            "/click_send" -> {
                val svc = AgyAccessibilityService.instance
                if (svc != null) return 200 to svc.clickSend()
                200 to "NOT_FOUND"
            }

            "/find_node" -> {
                val role = query["role"].orEmpty()
                val checkChat = query["check_chat"] == "1"
                val svc = AgyAccessibilityService.instance
                if (svc != null) return 200 to svc.findNode(body, role, checkChat)
                200 to findInSnapshot(body, role)
            }

            "/clipboard" -> {
                val latch = CountDownLatch(1)
                var ok = false
                main.post {
                    runCatching {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("agy", body))
                        ok = true
                    }
                    latch.countDown()
                }
                latch.await(2, TimeUnit.SECONDS)
                200 to if (ok) "ok" else "fail"
            }

            "/resolve_app" -> 200 to resolveLauncherApp(body.trim())

            "/compress_screen" -> {
                val som = query["som"] != "0"
                val src = query["src"].orEmpty().ifEmpty {
                    File(context.cacheDir, "screen_raw.png").absolutePath
                }
                if (!isAllowedReadPath(src)) return 403 to "FORBIDDEN_PATH"
                200 to compressScreen(src, som)
            }

            "/overlay/hide" -> {
                RunService.setOverlayHidden(true)
                200 to "ok"
            }

            "/overlay/show" -> {
                RunService.setOverlayHidden(false)
                200 to "ok"
            }

            "/fx/tap" -> {
                val x = query["x"]?.toFloatOrNull()
                val y = query["y"]?.toFloatOrNull()
                if (validCoord(x) && validCoord(y)) overlay.showTap(x!!, y!!)
                200 to "ok"
            }

            "/fx/longpress" -> {
                val x = query["x"]?.toFloatOrNull()
                val y = query["y"]?.toFloatOrNull()
                val dur = (query["dur"]?.toLongOrNull() ?: 700L).coerceIn(50L, 2000L)
                if (validCoord(x) && validCoord(y)) overlay.showLongPress(x!!, y!!, dur)
                200 to "ok"
            }

            "/fx/swipe" -> {
                val x1 = query["x1"]?.toFloatOrNull()
                val y1 = query["y1"]?.toFloatOrNull()
                val x2 = query["x2"]?.toFloatOrNull()
                val y2 = query["y2"]?.toFloatOrNull()
                val dur = (query["dur"]?.toLongOrNull() ?: 320L).coerceIn(50L, 2000L)
                if (validCoord(x1) && validCoord(y1) && validCoord(x2) && validCoord(y2)) {
                    overlay.showSwipe(x1!!, y1!!, x2!!, y2!!, dur)
                }
                200 to "ok"
            }

            "/confirm" -> {
                val msg = body.trim().ifEmpty { "确认执行此敏感操作？" }
                val ok = overlay.confirm(msg, 30L)
                200 to if (ok) "APPROVED" else "DENIED"
            }

            "/vdisplay/status" -> {
                val id = VirtualDisplayManager.currentDisplayId()
                200 to if (id > 0) "ON $id" else "OFF"
            }

            "/vdisplay/start" -> {
                val sess = (context.applicationContext as? AgyApp)?.session
                val enabled = sess?.virtualDisplayMode ?: true
                if (!enabled) {
                    200 to "DISABLED"
                } else {
                    val id = VirtualDisplayManager.ensureStarted(context)
                    if (id > 0) sess?.let { it.virtualDisplayId = id }
                    200 to if (id > 0) "OK $id" else "ERR"
                }
            }

            "/vdisplay/stop" -> {
                VirtualDisplayManager.stop()
                (context.applicationContext as? AgyApp)?.session?.let {
                    it.virtualDisplayId = -1
                    it.virtualDisplayPaused = false
                }
                200 to "OK"
            }

            "/vdisplay/capture" -> {
                val out = query["out"].orEmpty()
                if (out.isEmpty()) return 200 to "ERR"
                if (!isAllowedCapturePath(out)) return 403 to "FORBIDDEN_PATH"
                val ok = VirtualDisplayManager.captureToFile(out)
                200 to if (ok) "OK" else "ERR"
            }

            "/vdisplay/show" -> {
                val sess = (context.applicationContext as? AgyApp)?.session
                val enabled = sess?.virtualDisplayMode ?: true
                if (!enabled) {
                    200 to "DISABLED"
                } else {
                    val id = VirtualDisplayManager.ensureStarted(context)
                    if (id > 0 && sess != null) {
                        sess.virtualDisplayId = id
                        sess.requestShowVdisp()
                        200 to "OK"
                    } else {
                        200 to "ERR"
                    }
                }
            }

            "/vdisplay/tap" -> {
                val x = query["x"]?.toFloatOrNull()
                val y = query["y"]?.toFloatOrNull()
                val longPress = query["long"] == "1"
                val displayId = VirtualDisplayManager.currentDisplayId()
                val ok = if (validCoord(x) && validCoord(y) && displayId > 0) {
                    val dur = if (longPress) 650L else 55L
                    AgyAccessibilityService.current()?.gestureTap(x!!, y!!, durationMs = dur, displayId = displayId)?.ok == true
                } else false
                200 to if (ok) "OK" else "TAP_UNSUPPORTED"
            }

            "/vdisplay/swipe" -> {
                val x1 = query["x1"]?.toFloatOrNull()
                val y1 = query["y1"]?.toFloatOrNull()
                val x2 = query["x2"]?.toFloatOrNull()
                val y2 = query["y2"]?.toFloatOrNull()
                val dur = (query["dur"]?.toLongOrNull() ?: 320L).coerceIn(50L, 2000L)
                val displayId = VirtualDisplayManager.currentDisplayId()
                val ok = if (validCoord(x1) && validCoord(y1) && validCoord(x2) && validCoord(y2) && displayId > 0) {
                    AgyAccessibilityService.current()?.gestureSwipe(x1!!, y1!!, x2!!, y2!!, durationMs = dur, displayId = displayId)?.ok == true
                } else false
                200 to if (ok) "OK" else "TAP_UNSUPPORTED"
            }

            else -> 404 to "NOT_FOUND"
        }
    }

    private fun validCoord(v: Float?): Boolean =
        v != null && v.isFinite() && v >= 0f && v <= 4096f

    private fun isAllowedReadPath(raw: String): Boolean {
        if (raw.isBlank()) return false
        val canonical = runCatching { File(raw).canonicalPath }.getOrNull() ?: return false
        val roots = listOf(
            "/data/local/tmp",
            "/sdcard/Android/data/${context.packageName}",
            context.cacheDir.absolutePath,
        )
        return roots.any { root ->
            val r = runCatching { File(root).canonicalPath }.getOrDefault(root)
            canonical == r || canonical.startsWith(r.trimEnd('/') + "/")
        }
    }

    private fun isAllowedCapturePath(raw: String): Boolean {
        if (raw.isBlank()) return false
        val canonical = runCatching { File(raw).canonicalPath }.getOrNull() ?: return false
        val roots = listOf("/data/local/tmp", context.cacheDir.absolutePath)
        return roots.any { root ->
            val r = runCatching { File(root).canonicalPath }.getOrDefault(root)
            canonical == r || canonical.startsWith(r.trimEnd('/') + "/")
        }
    }

    private fun findInSnapshot(query: String, role: String): String {
        val list = UiSnapshotHolder.nodes
        if (list.isEmpty()) return "NOT_FOUND"
        if (role == "edit") {
            val e = list.lastOrNull { it.editable } ?: return "NOT_FOUND"
            return "FOUND ${e.id} ${e.cx} ${e.cy}"
        }
        val q = query.trim()
        if (q.isEmpty()) return "NOT_FOUND"
        val hit = list.firstOrNull {
            it.text.contains(q, true) || it.desc.contains(q, true) || it.viewId.contains(q, true)
        } ?: return "NOT_FOUND"
        return "FOUND ${hit.id} ${hit.cx} ${hit.cy}"
    }

    private fun resolveLauncherApp(query: String): String {
        if (query.isEmpty()) return "NOT_FOUND"
        if (SecurityGuard.isBlockedTarget(query)) return "[SECURITY_BLOCKED]"
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = runCatching {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        }.getOrDefault(emptyList())
        val entries = apps.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == "android" || pkg == "com.android.systemui") return@mapNotNull null
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            pkg to label
        }
        entries.firstOrNull { it.first.equals(query, true) }?.let { return it.first }
        val exact = entries.filter { it.second.equals(query, true) }.map { it.first }.distinct()
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return "NOT_FOUND"
        val fuzzy = entries.filter {
            it.second.contains(query, true) || it.first.contains(query, true)
        }.map { it.first }.distinct()
        return if (fuzzy.size == 1) fuzzy.first() else "NOT_FOUND"
    }

    /**
     * 解析 dumpsys activity <pkg> 的 View Hierarchy（用于无障碍受限界面如微信/Canvas 兜底）。
     */
    private fun parseViewHierarchyFile(file: File, pkg: String): String {
        if (!isAllowedReadPath(file.path)) return ""
        if (pkg.isNotEmpty() && !PKG_RE.matches(pkg)) return ""
        if (!file.exists() || !file.canRead()) return ""
        val lines = runCatching { file.readLines() }.getOrNull() ?: return ""
        val block = extractActiveHierarchyLines(lines)
        if (block.isEmpty()) return ""

        val dm = context.resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels
        val stack = ArrayList<Triple<Int, Int, Int>>() // indent, absLeft, absTop
        val out = ArrayList<UiNodeInfo>(64)
        var rootRect = Rect(0, 0, sw, sh)
        var first = true

        for (raw in block) {
            if (out.size >= 140) break
            val m = VH_LINE_RE.find(raw) ?: continue
            val indent = m.groupValues[1].length
            val clsFull = m.groupValues[2]
            val flags = m.groupValues[3]
            val l = m.groupValues[4].toIntOrNull() ?: continue
            val t = m.groupValues[5].toIntOrNull() ?: continue
            val r = m.groupValues[6].toIntOrNull() ?: continue
            val b = m.groupValues[7].toIntOrNull() ?: continue
            val vid = m.groupValues[8].substringAfterLast('/').trim()

            while (stack.isNotEmpty() && stack.last().first >= indent) {
                stack.removeAt(stack.lastIndex)
            }
            val parentX = stack.lastOrNull()?.second ?: 0
            val parentY = stack.lastOrNull()?.third ?: 0
            val absL = parentX + l
            val absT = parentY + t
            val absR = parentX + r
            val absB = parentY + b
            stack.add(Triple(indent, absL, absT))

            if (first) {
                rootRect = Rect(absL.coerceAtLeast(0), absT.coerceAtLeast(0), absR.coerceAtMost(sw), absB.coerceAtMost(sh))
                first = false
            }

            if (!flags.startsWith("V")) continue
            val clipped = Rect(
                absL.coerceIn(0, sw),
                absT.coerceIn(0, sh),
                absR.coerceIn(0, sw),
                absB.coerceIn(0, sh),
            )
            if (clipped.width() < 24 || clipped.height() < 24) continue

            val cls = clsFull.substringAfterLast('.')
            val clickable = flags.contains('C')
            val editable = cls.contains("EditText", true)
            val scrollable = cls.contains("RecyclerView", true) || cls.contains("ListView", true) || cls.contains("ScrollView", true)
            if (!clickable && !editable && vid.isEmpty()) continue
            if (clipped.width() >= sw - 20 && clipped.height() >= sh - 80 && !editable) continue

            out.add(
                UiNodeInfo(
                    id = out.size + 1,
                    pkg = pkg,
                    className = cls,
                    text = "",
                    desc = "",
                    viewId = vid,
                    bounds = clipped,
                    clickable = clickable,
                    editable = editable,
                    scrollable = scrollable,
                    checkable = false,
                    checked = false,
                    node = null,
                ),
            )
        }

        if (out.isEmpty()) return ""
        UiSnapshotHolder.update("vh", pkg, rootRect, out)
        return AgyAccessibilityService.formatNodes("vh", pkg, rootRect, out)
    }

    private fun extractActiveHierarchyLines(lines: List<String>): List<String> {
        val sections = ArrayList<Pair<Boolean, List<String>>>()
        var currentResumed = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.contains("mResumed=true")) currentResumed = true
            else if (line.contains("mResumed=false")) currentResumed = false
            if (line.trimStart().startsWith("View Hierarchy:")) {
                val baseIndent = line.indexOf("View Hierarchy:")
                val collected = ArrayList<String>()
                var j = i + 1
                while (j < lines.size) {
                    val sub = lines[j]
                    if (sub.isNotBlank() && sub.indexOfFirst { !it.isWhitespace() } <= baseIndent) break
                    if (sub.contains('{') && sub.contains('}')) collected.add(sub)
                    j++
                }
                if (collected.isNotEmpty()) sections.add(currentResumed to collected)
                i = j
                continue
            }
            i++
        }
        return sections.lastOrNull { it.first }?.second ?: sections.lastOrNull()?.second ?: emptyList()
    }

    private fun compressScreen(srcPath: String, som: Boolean): String {
        val src = File(srcPath)
        if (!src.exists() || !src.canRead()) return "ERR_NO_SRC"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.absolutePath, bounds)
        val origW = bounds.outWidth
        val origH = bounds.outHeight
        if (origW <= 0 || origH <= 0) return "ERR_DECODE"
        var sample = 1
        while (max(origW, origH) / (sample * 2) >= 1440) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(src.absolutePath, decodeOpts) ?: return "ERR_DECODE"
        val scale = min(1f, 1440f / max(origW, origH).toFloat())
        val dstW = max(1, (origW * scale).toInt())
        val dstH = max(1, (origH * scale).toInt())

        val outBmp = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.drawBitmap(decoded, null, Rect(0, 0, dstW, dstH), Paint(Paint.FILTER_BITMAP_FLAG))
        if (decoded !== outBmp) decoded.recycle()

        // 若目标应用仅占分屏一侧（例如右半屏），将非目标区域半透明压暗隔离
        val tb = UiSnapshotHolder.targetBounds
        if (!tb.isEmpty && (tb.width() < origW - 40 || tb.height() < origH - 200)) {
            val scrim = Paint().apply { color = Color.argb(120, 0, 0, 0); style = Paint.Style.FILL }
            val l = tb.left * scale
            val t = tb.top * scale
            val r = tb.right * scale
            val b = tb.bottom * scale
            if (l > 4f) canvas.drawRect(0f, 0f, l, dstH.toFloat(), scrim)
            if (r < dstW - 4f) canvas.drawRect(r, 0f, dstW.toFloat(), dstH.toFloat(), scrim)
            if (t > 4f) canvas.drawRect(l, 0f, r, t, scrim)
            if (b < dstH - 4f) canvas.drawRect(l, b, r, dstH.toFloat(), scrim)
        }

        drawRuler(canvas, origW, origH, scale)

        if (som) {
            drawSomBoxes(canvas, scale)
        }

        cleanupOldSomImages()
        val outFile = File(context.cacheDir, "som_${System.currentTimeMillis()}.jpg")
        outFile.outputStream().use { outBmp.compress(Bitmap.CompressFormat.JPEG, 78, it) }
        outBmp.recycle()
        if (src.name == "screen_raw.png") runCatching { src.delete() }
        return "PATH=${outFile.absolutePath} SIZE=${origW}x${origH}"
    }

    private fun drawRuler(canvas: Canvas, origW: Int, origH: Int, scale: Float) {
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 0, 229, 255)
            strokeWidth = 2f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 0, 229, 255)
            textSize = 20f
            typeface = Typeface.MONOSPACE
            setShadowLayer(2f, 1f, 1f, Color.BLACK)
        }
        var x = 200
        while (x < origW) {
            val sx = x * scale
            canvas.drawLine(sx, 0f, sx, 16f, tickPaint)
            canvas.drawText(x.toString(), sx + 3f, 22f, textPaint)
            x += 200
        }
        var y = 200
        while (y < origH) {
            val sy = y * scale
            canvas.drawLine(0f, sy, 16f, sy, tickPaint)
            canvas.drawText(y.toString(), 18f, sy + 7f, textPaint)
            y += 200
        }
    }

    private fun drawSomBoxes(canvas: Canvas, scale: Float) {
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 244, 67, 54)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 229, 57, 53)
            style = Paint.Style.FILL
        }
        val idPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val candidates = UiSnapshotHolder.nodes.filter {
            it.clickable || it.editable || it.checkable || it.text.isNotEmpty() || it.desc.isNotEmpty()
        }.take(48)

        for (n in candidates) {
            val l = n.bounds.left * scale
            val t = n.bounds.top * scale
            val r = n.bounds.right * scale
            val b = n.bounds.bottom * scale
            canvas.drawRect(l, t, r, b, boxPaint)
            val tag = "[${n.id}]"
            val tw = idPaint.measureText(tag) + 10f
            val th = 24f
            val px = l.coerceIn(0f, max(0f, canvas.width - tw))
            val py = (t - th).let { if (it < 0f) t else it }.coerceIn(0f, max(0f, canvas.height - th))
            canvas.drawRoundRect(RectF(px, py, px + tw, py + th), 4f, 4f, pillPaint)
            canvas.drawText(tag, px + 5f, py + th - 6f, idPaint)
        }
    }

    private fun cleanupOldSomImages() {
        val cutoff = System.currentTimeMillis() - 5 * 60_000L
        context.cacheDir.listFiles { f ->
            (f.name.startsWith("som_") && f.name.endsWith(".jpg")) ||
                f.name == "screen_raw.png" || f.name.startsWith("screen_raw")
        }?.forEach { f -> if (f.lastModified() < cutoff) f.delete() }
    }

    private fun readUntilHeaderEnd(ins: InputStream): ByteArray? {
        val buf = ByteArrayOutputStream(512)
        var state = 0
        while (buf.size() < 32 * 1024) {
            val b = ins.read()
            if (b < 0) return null
            buf.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (state == 4) return buf.toByteArray()
        }
        return null
    }

    private fun readExact(ins: InputStream, len: Int): ByteArray {
        val out = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = ins.read(out, off, len - off)
            if (n <= 0) break
            off += n
        }
        return if (off == len) out else out.copyOf(off)
    }

    private fun writeHttp(sock: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = when (code) {
            200 -> "200 OK"
            403 -> "403 Forbidden"
            405 -> "405 Method Not Allowed"
            500 -> "500 Internal Server Error"
            else -> "404 Not Found"
        }
        val header = ("HTTP/1.1 $status\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
        runCatching {
            val os = sock.getOutputStream()
            os.write(header)
            os.write(bytes)
            os.flush()
        }
    }

    private fun parseQuery(qs: String): Map<String, String> {
        if (qs.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (part in qs.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val k = decode(if (eq >= 0) part.substring(0, eq) else part)
            if (map.containsKey(k)) continue
            val v = decode(if (eq >= 0) part.substring(eq + 1) else "")
            map[k] = v
        }
        return map
    }

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    companion object {
        private val ALLOWED_PATHS = setOf(
            "/a11y_ready", "/ui_sig", "/wait_change", "/target_bounds", "/parse_ui",
            "/node_click", "/node_set_text", "/click_send", "/find_node", "/clipboard",
            "/resolve_app", "/compress_screen", "/overlay/hide", "/overlay/show",
            "/fx/tap", "/fx/longpress", "/fx/swipe", "/confirm",
            "/vdisplay/status", "/vdisplay/start", "/vdisplay/stop", "/vdisplay/capture",
            "/vdisplay/show", "/vdisplay/tap", "/vdisplay/swipe",
        )
        private val PKG_RE = Regex("^[A-Za-z0-9._]+$")

        private fun requiresPost(path: String): Boolean =
            path == "/node_click" || path == "/node_set_text" || path == "/clipboard" ||
                path == "/confirm" || path.startsWith("/vdisplay/") || path.startsWith("/fx/")

        @Volatile
        var activePort: Int = 0
            private set

        @Volatile
        var bridgeEnvPath: String = ""
            private set

        private val VH_LINE_RE = Regex(
            """^(\s*)([^\s{]+)\{[0-9a-fA-F]+\s+(\S+)\s+\S+\s+(-?\d+),(-?\d+)-(-?\d+),(-?\d+)(?:\s+#[0-9a-fA-F]+\s+([^\s}]+))?""",
        )
    }
}
