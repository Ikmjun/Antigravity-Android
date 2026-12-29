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
    // #102 状态变更统一在主线程执行；后台掉进来的调用转发回主线程
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
        main.post { start(session, prompt, images) }
        return
    }
    // #101 同一会话已有进行中的 run：拒绝重复启动
    if (runs.containsKey(session.id)) return
    val isFirstTurn = session.turns.isEmpty() && (session.id != currentId || turns.isEmpty())
    // 角色设定只在首轮带一次：它是稳定的人设，重复注入没有信息增量。
    val personaPrompt = if (isFirstTurn) currentPersona().prompt.trim() else ""
    // 按场景拼提示：基础一句 + 命中场景才附加对应段落（PromptPolicy.hintFor）
    val vizHint = if (prompt.isNotBlank()) PromptPolicy.hintFor(prompt) else ""
    // #104 标题生成统一走 maybeUpdateAutoTitle（内部按默认标题判断 + 清理空白）
    if (prompt.isNotBlank()) maybeUpdateAutoTitle(session, prompt)
    val host = workspaces.getOrElse(session.workspace) { workspaces[0] }.host

    // 先把「用户气泡 + 助手占位」挂上屏；记忆读取、附件转存/压缩、工作区文档检查
    // 全部下沉到后台线程，点发送后主线程不再卡在文件 I/O、Bitmap 解码与 su 调用上。
    val activeBackendId = Backends.activeId(context)
    val userTurn = Turn(
        Role.User,
        if (prompt.isNotEmpty()) prompt else "（图片）",
        clock.format(Date()),
        id = java.util.UUID.randomUUID().toString(),
        backendId = activeBackendId,
    )
    val agentTurn = Turn(
        Role.Agent,
        "",
        "agy · 连接中",
        status = RunStatus.RUNNING,
        id = java.util.UUID.randomUUID().toString(),
        backendId = activeBackendId,
    )
    if (session.id == currentId) {
        turns.add(userTurn); turns.add(agentTurn)
    } else {
        session.turns = session.turns + userTurn + agentTurn
    }
    val idx = if (session.id == currentId) turns.lastIndex else session.turns.lastIndex
    val ctx = RunCtx(session.id, idx, prompt, emptyList(), retried = false)
    ctx.turnId = agentTurn.id
    ctx.backendId = activeBackendId
    ctx.lastEventAt = android.os.SystemClock.elapsedRealtime()
    runs[session.id] = ctx
    // render_cards 工具校验通过后，把卡片围栏追加到当前回复的流式缓冲区（与 agent_message_chunk 同一路径，避免被下一次 flush 覆盖）
    LocalMcpServer.onCardsAccepted = { raw ->
        // #103 只接受当前仍指向本次 run 的回调，多会话并发时不串台
        if (runs[session.id] === ctx) {
            val text = "\n\n```ui\n" + raw.trim() + "\n```\n"
            synchronized(ctx) {
                ctx.acc.append(text)
                appendTextBlock(ctx.blocks, text)
            }
            scheduleStreamFlush(session.id, ctx)
        }
    }
    if (!runningSessions.contains(session.id)) runningSessions.add(session.id)
    touchActivity()
    (context.applicationContext as? AgyApp)?.setTaskRunning(true)
    RunService.updateStatus("agy · 思考中")
    RunService.start(context)
    save()

    // Git 快照与 prompt 发送并行：不再把 4 条 su 命令排在 runPrompt 前面
    Thread { captureGitSnapshot(session, ctx) }.start()

    Thread {
        runCatching {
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
            val attachOk = runCatching {
                val mime = resolveAttachmentMime(uri)
                val name = resolveAttachmentName(uri, mime, idxImg)
                if (mime.startsWith("image/", ignoreCase = true)) {
                    val compressed = compressImageAttachment(uri, attachDir, idxImg)
                    if (compressed != null) {
                        copiedImages.add(compressed to "image/jpeg")
                    }
                } else {
                    val rawExt = name.substringAfterLast('.', "")
                    val safeExt = rawExt.takeIf { it.length in 1..10 && it.all { c -> c.isLetterOrDigit() } }
                        ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
                            .takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() } }
                            .orEmpty()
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
                            val longestRun = Regex("`+").findAll(textContent).maxOfOrNull { it.value.length } ?: 0
                            val fence = "`".repeat(maxOf(3, longestRun + 1))
                            filePromptBlocks.add("[附件] $name\n$fence\n$textContent$truncHint\n$fence")
                        } else {
                            filePromptBlocks.add("[附件] $name（路径：${outFile.absolutePath}），需要时用 read_file 读取")
                        }
                    }
                }
            }.onFailure { t ->
                android.util.Log.w("agy", "[Attachment.copy] ${t.message}", t)
            }.isSuccess
            // #107 单个附件失败不再静默吞掉，在 prompt 里留一行失败提示
            if (!attachOk) filePromptBlocks.add("[附件 ${idxImg + 1} 处理失败]")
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
        val userId = userTurn.id
        main.post {
            // #106 按 Turn.id 定位用户气泡，列表删除/重排后下标不再可靠
            val ui = if (session.id == currentId) turns.indexOfFirst { it.id == userId }
                else sessionOf(session.id)?.turns?.indexOfFirst { it.id == userId } ?: -1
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
        }.onFailure { t ->
            // #105 后台线程异常统一转成失败回复，避免 turn 永远停在 RUNNING
            main.post { fail(session, "准备请求失败：${t.message ?: t.javaClass.simpleName}") }
        }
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
    // #108 读取 EXIF 方向，压缩前先按方向摆正
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { ins ->
            android.media.ExifInterface(ins).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: android.media.ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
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

    // #108 按 EXIF 旋转/翻转
    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
    }
    if (!matrix.isIdentity) {
        val rotated = runCatching {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        }.getOrNull()
        if (rotated != null && rotated !== bmp) {
            bmp.recycle()
            bmp = rotated
        }
    }

    // #109 文件名加随机后缀，避免同一毫秒内多图冲突覆盖
    val outFile = File(dir, "img_${System.currentTimeMillis()}_${idx}_${java.util.UUID.randomUUID().toString().take(6)}.jpg")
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

internal fun computeImageSampleSize(origW: Int, origH: Int, maxSide: Int = 1280): Int {
    var sample = 1
    val longest = maxOf(origW, origH)
    while (longest / sample > maxSide) {
        sample *= 2
    }
    return sample
}
