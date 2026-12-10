package com.agyapp.client

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把消息里出现的文件路径交给系统打开（mp4 → 播放器，docx → WPS，pdf → 阅读器…）。
 *
 * 打开顺序：
 * 1. **MediaStore 查同一文件名**，命中就直接用它的 `content://` 交给目标应用 —— 不复制、不占空间，
 *    大视频也是秒开。MediaStore 需要存储权限，这里借 root 一次性补上
 *    （`pm grant` 媒体权限 + `appops set MANAGE_EXTERNAL_STORAGE allow` 拿"所有文件"）；
 * 2. MediaStore 里没有（例如刚写入还没入库），退回按路径找文件；
 * 3. 文件在但读不到（是别的应用写的），借 root 复制到 cache 再用 FileProvider 打开。
 *
 * 全程不产生 `file://` URI：Android 7+ 那样会抛 FileUriExposedException。
 */
internal fun openLocalFile(ctx: Context, rawPath: String): Boolean {
    val path = rawPath.trim().removePrefix("file://").trim()
    if (path.isBlank()) return false
    val name = path.substringAfterLast('/').ifBlank { return false }

    // 1) MediaStore（首次调用会把权限补齐）
    ensureStorageAccess(ctx)
    queryMediaStore(ctx, name)?.let { uri ->
        if (launchView(ctx, uri, mimeOf(name))) return true
    }

    // 2) 按路径定位真实文件
    val candidates = buildList {
        add(path)
        if (!path.startsWith("/")) {
            add("/data/local/tmp/eta/agyapp/$path")
            add("/data/local/tmp/agy/$path")
        }
        add("/sdcard/Download/$name")
        add("/storage/emulated/0/Download/$name")
    }.map { File(it) }.distinctBy { it.absolutePath }

    val src = candidates.firstOrNull { it.exists() } ?: findByShell(name) ?: return false

    // 3) 读得到就直接交付，读不到就借 root 复制到 cache
    val target = if (canRead(src)) src else copyToCacheViaRoot(ctx, src) ?: return false
    val uri = runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", target)
    }.getOrNull() ?: return false
    return launchView(ctx, uri, mimeOf(name))
}

private fun launchView(ctx: Context, uri: Uri, mime: String): Boolean = runCatching {
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
    true
}.getOrDefault(false)

/** MediaStore 里按显示名找一次；找不到返回 null。 */
private fun queryMediaStore(ctx: Context, name: String): Uri? = runCatching {
    val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val projection = arrayOf(MediaStore.MediaColumns._ID)
    ctx.contentResolver.query(
        collection,
        projection,
        "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
        arrayOf(name),
        null,
    )?.use { c ->
        if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null
    }
}.getOrNull()

/**
 * 借 root 把存储权限一次补齐：
 * 媒体权限用 `pm grant`；Android 11+ 的"所有文件访问"用 `appops set … MANAGE_EXTERNAL_STORAGE allow`，
 * 避免每次都弹权限框或跳设置页。
 */
private fun ensureStorageAccess(ctx: Context) {
    val wanted = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_VIDEO)
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    val missing = wanted.filter {
        ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }
    val needAllFiles = Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()
    if (missing.isEmpty() && !needAllFiles) return

    val cmd = buildString {
        missing.forEach { append("pm grant ").append(ctx.packageName).append(' ').append(it).append("; ") }
        if (needAllFiles) {
            append("appops set ").append(ctx.packageName).append(" MANAGE_EXTERNAL_STORAGE allow; ")
        }
    }
    runCatching {
        ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start().waitFor()
    }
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
