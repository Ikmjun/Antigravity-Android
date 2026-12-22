package com.agyapp.client

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.util.Date

internal fun AgySession.start(session: Session, prompt: String, images: List<Uri>) {
    val isFirstTurn = session.turns.isEmpty() && (session.id != currentId || turns.isEmpty())
    if (session.turns.isEmpty()) {
        maybeUpdateAutoTitle(session, prompt)
    }
    // 角色设定只在首轮带一次：它是稳定的人设，重复注入没有信息增量。
    val personaPrompt = if (isFirstTurn) currentPersona().prompt.trim() else ""
    // 每轮都提醒模型用 ```webview 围栏输出可视化（不写文件、不给链接）；本轮消息命中图表相关关键词时给加强版（含最小骨架 + 硬约束）
    val vizHint = if (prompt.isNotBlank()) {
        if (WEBVIEW_VIZ_RE.containsMatchIn(prompt)) WEBVIEW_VIZ_HINT_STRONG else WEBVIEW_VIZ_HINT_SHORT
    } else ""
    if (isDefaultSessionTitle(session.title) && prompt.isNotBlank()) {
        val autoTitle = prompt.trim().replace(Regex("\\s+"), " ").take(12)
        if (autoTitle.isNotEmpty()) {
            session.title = autoTitle
        }
    }
    val host = workspaces.getOrElse(session.workspace) { workspaces[0] }.host

    // 先把「用户气泡 + 助手占位」挂上屏；记忆读取、附件转存/压缩、工作区文档检查
    // 全部下沉到后台线程，点发送后主线程不再卡在文件 I/O、Bitmap 解码与 su 调用上。
    val userTurn = Turn(
        Role.User,
        if (prompt.isNotEmpty()) prompt else "（图片）",
        clock.format(Date()),
        id = java.util.UUID.randomUUID().toString(),
    )
    val agentTurn = Turn(
        Role.Agent,
        "",
        "agy · 连接中",
        status = RunStatus.RUNNING,
        id = java.util.UUID.randomUUID().toString(),
    )
    if (session.id == currentId) {
        turns.add(userTurn); turns.add(agentTurn)
    } else {
        session.turns = session.turns + userTurn + agentTurn
    }
    val idx = if (session.id == currentId) turns.lastIndex else session.turns.lastIndex
    val ctx = RunCtx(session.id, idx, prompt, emptyList(), retried = false)
    runs[session.id] = ctx
    if (!runningSessions.contains(session.id)) runningSessions.add(session.id)
    touchActivity()
    (context.applicationContext as? AgyApp)?.setTaskRunning(true)
    RunService.updateStatus("agy · 思考中")
    RunService.start(context)
    save()

    // Git 快照与 prompt 发送并行：不再把 4 条 su 命令排在 runPrompt 前面
    Thread { captureGitSnapshot(session, ctx) }.start()

    Thread {
        // 长期记忆：**每轮都注入核心区**，并按预算截断。
        //
        // 两层设计（对齐成熟 Agent 客户端的做法）：
        //  · 核心区（MEMORY.md 里 `# 核心记忆` 那段）——每次全量注入，放最常用的稳定事实；
        //  · 细节区（其余内容）——不占 prompt，改为告诉 Agent 文件在哪，需要时自己读。
        val coreText = if (memoryEnabled) {
            runCatching { MemoryStore.coreSection(context, memoryBudget) }.getOrDefault("")
        } else ""
        val memFile = runCatching { MemoryStore.file(context).absolutePath }.getOrDefault("")
        val acpPrompt = if (prompt.isNotBlank() && (personaPrompt.isNotEmpty() || coreText.isNotEmpty() || vizHint.isNotEmpty())) {
            buildString {
                if (personaPrompt.isNotEmpty()) {
                    append("[角色设定] ")
                    append(personaPrompt)
                    append("\n\n")
                }
                if (vizHint.isNotEmpty()) {
                    append(vizHint)
                    append("\n\n")
                }
                if (coreText.isNotEmpty()) {
                    append("[长期记忆·核心]\n")
                    append(coreText)
                    append("\n")
                    // 告诉 Agent 细节在哪、怎么读——这是"按需读取"能成立的前提
                    if (memFile.isNotEmpty()) {
                        append("[记忆文件] 完整记忆（含更细的记录）在 ")
                        append(memFile)
                        append("，需要时自行读取；有新发现值得长期记住的内容，可在核心区追加。\n\n")
                    }
                }
                append(prompt)
            }
        } else {
            prompt
        }
        val attachDir = File(context.cacheDir, "attachments").apply { mkdirs() }
        val copiedImages = mutableListOf<Pair<String, String>>()
        val copiedFiles = mutableListOf<TurnFileAttachment>()
        val filePromptBlocks = mutableListOf<String>()

        images.forEachIndexed { idxImg, uri ->
            safeRunUnit("Attachment.copy") {
                val mime = resolveAttachmentMime(uri)
                val name = resolveAttachmentName(uri, mime, idxImg)
                if (mime.startsWith("image/", ignoreCase = true)) {
                    val compressed = compressImageAttachment(uri, attachDir, idxImg)
                    if (compressed != null) {
                        copiedImages.add(compressed to "image/jpeg")
                    }
                } else {
                    val safeExt = name.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 10 }
                        ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
                    val base = name.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_").take(40).ifBlank { "file" }
                    val outName = if (safeExt.isNotBlank()) "${base}_${System.currentTimeMillis()}_$idxImg.$safeExt" else "${base}_${System.currentTimeMillis()}_$idxImg"
                    val outFile = File(attachDir, outName)
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        outFile.outputStream().use { outs -> ins.copyTo(outs) }
                    }
                    if (outFile.exists()) {
                        val size = outFile.length()
                        copiedFiles.add(TurnFileAttachment(name = name, sizeBytes = size, mime = mime, path = outFile.absolutePath))
                        val isText = isTextAttachment(mime, safeExt)
                        if (isText) {
                            val maxBytes = 20 * 1024
                            val rawBytes = outFile.inputStream().use { ins ->
                                val buf = ByteArray(maxBytes)
                                val read = ins.read(buf)
                                if (read > 0) buf.copyOf(read) else ByteArray(0)
                            }
                            val textContent = rawBytes.toString(Charsets.UTF_8)
                            val truncHint = if (size > maxBytes) "\n...（已截断，仅展示前 20 KB，完整文件位于 ${outFile.absolutePath}）" else ""
                            filePromptBlocks.add("[附件] $name\n```\n$textContent$truncHint\n```")
                        } else {
                            filePromptBlocks.add("[附件] $name（路径：${outFile.absolutePath}），需要时用 read_file 读取")
                        }
                    }
                }
            }
        }
        val finalAcpPrompt = if (filePromptBlocks.isEmpty()) {
            acpPrompt
        } else {
            buildString {
                if (acpPrompt.isNotBlank()) {
                    append(acpPrompt)
                    append("\n\n")
                }
                append(filePromptBlocks.joinToString("\n\n"))
            }
        }
        val paths = copiedImages.map { it.first }
        ctx.imageFiles = copiedImages
        // 附件信息回填用户气泡（主线程）
        val bubble = when {
            prompt.isNotEmpty() -> prompt
            copiedFiles.isNotEmpty() -> "（文件）"
            else -> "（图片）"
        }
        main.post {
            val ui = idx - 1
            if (ui >= 0) {
                getTurn(session.id, ui)?.let { old ->
                    setTurn(session.id, ui, old.copy(
                        text = bubble,
                        imagePath = paths.firstOrNull(),
                        imagePaths = paths,
                        files = copiedFiles,
                    ))
                }
            }
        }
        ensureWorkspaceDocs(host)
        runPrompt(session, finalAcpPrompt, copiedImages)
    }.start()
}

internal fun AgySession.resolveAttachmentMime(uri: Uri): String {
    val fromCr = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (!fromCr.isNullOrBlank() && fromCr != "application/octet-stream") return fromCr
    val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: (fromCr ?: "application/octet-stream")
}

internal fun AgySession.resolveAttachmentName(uri: Uri, mime: String, idx: Int): String {
    val queried = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
    if (!queried.isNullOrBlank()) return queried
    val seg = uri.lastPathSegment?.substringAfterLast('/')
    if (!seg.isNullOrBlank()) return seg
    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
    return if (ext.isNotBlank()) "attachment_$idx.$ext" else "attachment_$idx"
}

internal fun AgySession.isTextAttachment(mime: String, ext: String): Boolean {
    val lowMime = mime.lowercase()
    val lowExt = ext.lowercase()
    return lowMime.startsWith("text/") ||
        lowMime == "application/json" ||
        lowExt in setOf("md", "txt", "kt", "py", "sh", "log", "json", "xml", "yaml", "yml", "gradle", "kts", "java", "js", "ts", "css", "html", "csv")
}

internal fun AgySession.compressImageAttachment(uri: Uri, dir: File, idx: Int): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { ins ->
        BitmapFactory.decodeStream(ins, null, bounds)
    }
    val origW = bounds.outWidth
    val origH = bounds.outHeight
    if (origW <= 0 || origH <= 0) return null

    // #5 附件图压小一档：长边 2048→1280、质量 85→75（超 800KB 再降到 60）。
    //    多图时 base64 后体积直接决定上传/首 token 延迟；1280 对模型读图仍足够清晰。
    val maxSide = 1280
    val sample = computeImageSampleSize(origW, origH, maxSide)
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    var bmp = context.contentResolver.openInputStream(uri)?.use { ins ->
        BitmapFactory.decodeStream(ins, null, decodeOpts)
    } ?: return null
    val longest = maxOf(bmp.width, bmp.height)
    if (longest > maxSide) {
        val scale = maxSide.toFloat() / longest
        val scaled = runCatching {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        }.getOrNull()
        if (scaled != null && scaled !== bmp) {
            bmp.recycle()
            bmp = scaled
        }
    }

    val outFile = File(dir, "img_${System.currentTimeMillis()}_$idx.jpg")
    try {
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 75, fos)
        }
        if (outFile.length() > 800_000L) {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 60, fos)
            }
        }
        return outFile.absolutePath
    } finally {
        if (!bmp.isRecycled) bmp.recycle()
    }
}

internal fun computeImageSampleSize(origW: Int, origH: Int, maxSide: Int = 2048): Int {
    var sample = 1
    val longest = maxOf(origW, origH)
    while (longest / sample > maxSide) {
        sample *= 2
    }
    return sample
}

/** 每轮注入的 WebView 可视化提醒：普通轮一行短提示；命中图表关键词时用含最小骨架与硬约束的加强版。 */
internal val WEBVIEW_VIZ_RE = Regex(
    "(?i)webview|html|图表|柱状|折线|饼图|条形|雷达|热力|可视化|画个|画一个|画张|图示|流程图|时间线|趋势图|chart|graph|plot|diagram|svg|callout|compare|sources|对比|结论卡|ui|卡片|排行|排行榜|时间轴|趋势|统计|指标"
)

internal val WEBVIEW_VIZ_HINT_SHORT =
    "[可视化] 要画图表/图示时，直接在回复正文输出 ```webview 围栏，别写文件、别存 Download、别只给「打开 xxx」链接；围栏后的数字是卡片高度 dp（默认 320），不是宽度。结论卡用 ```callout、对比用 ```compare、来源用 ```sources 围栏（原生卡片，比 webview 快）。写 HTML 时必须包在 ```webview 围栏里，绝不能裸写 <!doctype html>。结构化卡片优先用 ```ui 围栏输出 JSON（原生渲染，30 种 type 见工作区 AGENTS.md）。${PromptPolicy.UI_CARD_RULES}；${PromptPolicy.TIMELINE_PREFERENCE}HTML 必须透明背景、围栏可带标题（```webview 320 标题）。"

internal val WEBVIEW_VIZ_HINT_STRONG = """[可视化·硬要求] 用户要图表/图示时，必须直接在回复正文里输出下面这种 ```webview 围栏，直接输出围栏即可，不需要调用任何工具：
```webview 320
<!doctype html><html><head><meta charset="utf-8"></head><body style="margin:0;background:transparent;color:#333;font-family:sans-serif;font-size:13px">在此写完整 HTML（内联样式；可用内联 SVG 或纯 JS 手绘，不依赖网络）</body></html>
```
硬约束：严禁为此写 .html 文件、严禁保存到 /sdcard/Download、严禁只给「打开 xxx」链接、不要为此调用任何命令或写文件工具；围栏语言写 webview，后面的数字是卡片高度 dp（120–900，默认 320），不是宽度，宽度自动适配屏幕；手机屏窄且支持深色模式，背景透明或低对比、字号不小于 12px。结论卡用 ```callout、对比用 ```compare、来源用 ```sources 围栏（原生卡片，比 webview 快）。写 HTML 时必须包在 ```webview 围栏里，绝不能裸写 <!doctype html>。需要结论/指标/对比/排行/预测等结构化内容时，优先用 ```ui 围栏输出 JSON 数组（每个对象含 type/title/data）；时间线/流程图按下面的偏好用 webview HTML；简单问答不要用卡片。${PromptPolicy.UI_CARD_RULES}；${PromptPolicy.TIMELINE_PREFERENCE}HTML 必须透明背景、围栏可带标题（```webview 320 标题）。"""
