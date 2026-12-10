package com.agyapp.client

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把消息里出现的文件路径交给系统打开（mp4 → 播放器，docx → WPS，pdf → 阅读器…）。
 *
 * **全程不使用 root**：权限一律走系统授权。
 * - 首次点文件时由调用方向用户申请媒体权限（[storageRuntimePermissions]）；
 * - Android 11+ 要读"下载"里的文档，需要用户在"所有文件访问"里授权（[openAllFilesSetting]）。
 *
 * 打开顺序：MediaStore 按文件名查 → 命中直接用 content:// 交付（不复制、大视频秒开）；
 * 查不到再按路径找文件，读得到就用 FileProvider 交付。
 */
internal fun openLocalFile(ctx: Context, rawPath: String): Boolean {
    val path = rawPath.trim().removePrefix("file://").trim()
    if (path.isBlank()) return false
    val name = path.substringAfterLast('/').ifBlank { return false }

    // 1) MediaStore
    queryMediaStore(ctx, name)?.let { uri ->
        if (launchView(ctx, uri, mimeOf(name))) return true
    }

    // 2) 按路径定位
    val candidates = buildList {
        add(path)
        if (!path.startsWith("/")) {
            add("/data/local/tmp/eta/agyapp/$path")
            add("/data/local/tmp/eta/$path")
        }
        add("/sdcard/Download/$name")
        add("/storage/emulated/0/Download/$name")
    }.map { File(it) }.distinctBy { it.absolutePath }

    val src = candidates.firstOrNull { it.exists() } ?: return false
    if (!canRead(src)) return false

    val uri = runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", src)
    }.getOrNull() ?: return false
    return launchView(ctx, uri, mimeOf(name))
}

/** 按文件类型选择要申请的存储权限。 */
internal fun storageRuntimePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

internal fun missingStoragePermissions(ctx: Context): List<String> =
    storageRuntimePermissions().filter {
        ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }

/** Android 11+ 读下载目录里的文档需要"所有文件访问"；更低版本不需要。 */
internal fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

/** 跳到本应用的"所有文件访问"授权页（没有该系统页时退回应用详情页）。 */
internal fun openAllFilesSetting(ctx: Context) {
    val pkgUri = Uri.parse("package:${ctx.packageName}")
    val candidates = buildList {
        if (Build.VERSION.SDK_INT >= 30) {
            add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri))
            add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
    }
    candidates.forEach { intent ->
        val ok = runCatching {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) return
    }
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

/** 真的读一个字节：FUSE 下 exists() 会撒谎，只有 open 才知道有没有权限。 */
private fun canRead(f: File): Boolean = runCatching {
    f.inputStream().use { it.read() }
    true
}.getOrDefault(false)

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
