package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把消息里出现的文件路径交给系统打开（mp4 → 播放器，docx → WPS，pdf → 阅读器…）。
 *
 * 踩过的两个坑：
 * 1. 这些文件多在 /sdcard/Download，本应用没有存储权限，读不到别人的文件；
 * 2. `file://` URI 在 Android 7+ 会触发 FileUriExposedException。
 *
 * 所以：先试直接读；读不到就用 root 复制一份到 cache（FileProvider 已声明 cache-path），
 * 再用 content:// + FLAG_GRANT_READ_URI_PERMISSION 拉起目标应用。
 */
internal fun openLocalFile(ctx: Context, rawPath: String): Boolean {
    val path = rawPath.trim().removePrefix("file://").trim()
    if (path.isBlank()) return false
    val name = path.substringAfterLast('/').ifBlank { return false }

    val candidates = buildList {
        add(path)
        if (!path.startsWith("/")) {
            add("/data/local/tmp/eta/agyapp/$path")
            add("/data/local/tmp/agy/$path")
        }
        add("/sdcard/Download/$name")
        add("/storage/emulated/0/Download/$name")
    }.map { File(it) }.distinctBy { it.absolutePath }

    // 精确路径不存在时，按文件名在常见根目录里找一次（agent 产出常在 /data/local/tmp/eta 下）
    val src = candidates.firstOrNull { it.exists() }
        ?: findByShell(name)
        ?: return false
    val target = if (canRead(src)) src else copyToCacheViaRoot(ctx, src) ?: return false

    val uri = runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", target)
    }.getOrNull() ?: return false

    return runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeOf(name))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        true
    }.getOrDefault(false)
}

/** 用 root 按文件名找一次，命中就返回真实路径。 */
private fun findByShell(name: String): File? {
    val quoted = shellQuote(name)
    val cmd = "find /sdcard/Download /sdcard/Documents /data/local/tmp/eta -maxdepth 6 -name " +
        quoted + " -print -quit 2>/dev/null"
    val out = runCatching {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
    }.getOrDefault("")
    val hit = out.lineSequence().firstOrNull { it.startsWith("/") } ?: return null
    return File(hit).takeIf { it.exists() }
}

/** 真的读一个字节：FUSE 下 exists()/canRead() 都会说谎，只有 open 才知道有没有权限。 */
private fun canRead(f: File): Boolean = runCatching {
    f.inputStream().use { it.read() }
    true
}.getOrDefault(false)

/** 借 root 复制到 cache/open/，返回副本；失败返回 null。 */
private fun copyToCacheViaRoot(ctx: Context, src: File): File? {
    val dir = File(ctx.cacheDir, "open").apply { mkdirs() }
    // 只保留最近一次要打开的文件，避免 cache 被视频撑大
    runCatching { dir.listFiles()?.forEach { it.delete() } }
    val dst = File(dir, src.name)
    val cmd = "mkdir -p " + shellQuote(dir.absolutePath) +
        " && cp -f " + shellQuote(src.absolutePath) + " " + shellQuote(dst.absolutePath) +
        " && chmod 644 " + shellQuote(dst.absolutePath)
    return runCatching {
        ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start().waitFor()
        if (dst.exists() && dst.length() > 0L) dst else null
    }.getOrNull()
}

private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

private val ExtraMimes = mapOf(
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "doc" to "application/msword",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "xls" to "application/vnd.ms-excel",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "ppt" to "application/vnd.ms-powerpoint",
    "pdf" to "application/pdf",
    "mp4" to "video/mp4",
    "mov" to "video/quicktime",
    "mkv" to "video/x-matroska",
    "mp3" to "audio/mpeg",
    "wav" to "audio/wav",
    "m4a" to "audio/mp4",
    "zip" to "application/zip",
    "apk" to "application/vnd.android.package-archive",
    "md" to "text/markdown",
    "txt" to "text/plain",
    "json" to "application/json",
    "html" to "text/html",
    "css" to "text/css",
    "js" to "text/javascript",
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "gif" to "image/gif",
    "webp" to "image/webp",
)

private fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isBlank()) return "*/*"
    ExtraMimes[ext]?.let { return it }
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
}
