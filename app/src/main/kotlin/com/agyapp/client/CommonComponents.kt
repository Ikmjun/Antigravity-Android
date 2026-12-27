package com.agyapp.client
import com.itos.coui.shape.CouiShape

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 渲染已缓存的 Google 头像；若本地文件不存在则渲染首字母圆形徽章。
 */
@Composable
fun AccountAvatar(
    account: SavedAccount?,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val cs = CouiTheme.colorScheme
    val bmp = remember(account?.avatarLocalPath) {
        val path = account?.avatarLocalPath.orEmpty()
        if (path.isNotBlank() && File(path).exists()) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        } else {
            null
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = account?.displayName?.ifBlank { account.email } ?: "账号头像",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape),
        )
    } else {
        val label = account?.displayName?.ifBlank { account.email }
            ?.trim()
            ?.firstOrNull()
            ?.uppercaseChar()
            ?.toString()
            ?: "A"
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(cs.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                kind = if (size >= 36.dp) CouiTextKind.ItemTitle else CouiTextKind.ItemValue,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/**
 * 写入系统「下载」目录（MediaStore.Downloads，Android 10+ 免存储权限；不再裸写 /sdcard/Download）。
 * 返回 media store 里的显示文件名。
 */
internal fun writeBytesToDownloads(ctx: Context, displayName: String, mime: String, bytes: ByteArray): String {
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, displayName)
        put(MediaStore.Downloads.MIME_TYPE, mime)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("无法在下载目录创建文件")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("无法写入下载目录")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    } catch (t: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw t
    }
    return displayName
}

/** 会话导出内容（文件名、MIME 与字节），供「下载目录」与 SAF「另存为」共用。 */
internal data class SessionExport(val fileName: String, val mime: String, val bytes: ByteArray)

/**
 * 构造会话导出内容（纯函数）。[format] 取 md / txt / json / html。
 */
internal fun buildSessionExport(session: Session, format: String): SessionExport {
    val safeTitle = session.title.ifBlank { "未命名会话" }
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        .take(28)
    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
    return when (format) {
        "md", "txt" -> {
            val asMarkdown = format == "md"
            val ext = if (asMarkdown) "md" else "txt"
            val sb = StringBuilder()
            if (asMarkdown) {
                sb.append("# ").append(session.title.ifBlank { "未命名会话" }).append("\n\n")
            } else {
                sb.append(session.title.ifBlank { "未命名会话" }).append("\n").append("=".repeat(24)).append("\n\n")
            }
            session.turns.forEach { t ->
                val roleLabel = if (t.role == Role.User) "用户" else "FoldAgy"
                if (asMarkdown) {
                    sb.append("## ").append(roleLabel).append("\n\n")
                    sb.append(t.text.trim()).append("\n\n")
                    if (t.tools.isNotEmpty()) {
                        sb.append("<details><summary>工具调用 (${t.tools.size})</summary>\n\n")
                        t.tools.forEach { c ->
                            sb.append("- **").append(c.name).append("**: `").append(c.detail).append("`\n")
                        }
                        sb.append("\n</details>\n\n")
                    }
                } else {
                    sb.append("[").append(roleLabel).append("]\n")
                    sb.append(t.text.trim()).append("\n\n")
                }
            }
            SessionExport(
                "FoldAgy_${safeTitle}_$ts.$ext",
                if (asMarkdown) "text/markdown" else "text/plain",
                sb.toString().toByteArray(Charsets.UTF_8),
            )
        }
        "html", "json" -> {
            val asHtml = format == "html"
            val ext = if (asHtml) "html" else "json"
            SessionExport(
                "FoldAgy_${safeTitle}_$ts.$ext",
                if (asHtml) "text/html" else "application/json",
                (if (asHtml) exportSessionHtml(session) else exportSessionJson(session)).toByteArray(Charsets.UTF_8),
            )
        }
        else -> error("不支持的导出格式: $format")
    }
}

/** 将已构造的导出内容通过 SAF 目标 URI 写入用户选择的位置。 */
internal fun exportSessionToUri(ctx: Context, uri: Uri, export: SessionExport): Result<String> = runCatching {
    ctx.contentResolver.openOutputStream(uri)?.use { out ->
        out.write(export.bytes)
        out.flush()
    } ?: error("无法写入所选位置")
    export.fileName
}

/** 导出会话为 Markdown 或纯文本文件到系统下载目录。 */
fun exportSessionToFile(ctx: Context, session: Session, asMarkdown: Boolean): Result<String> = runCatching {
    val export = buildSessionExport(session, if (asMarkdown) "md" else "txt")
    writeBytesToDownloads(ctx, export.fileName, export.mime, export.bytes)
}

/** 导出会话为 JSON 或 HTML 文件到系统下载目录。 */
fun exportSessionStructured(ctx: Context, session: Session, asHtml: Boolean): Result<String> = runCatching {
    val export = buildSessionExport(session, if (asHtml) "html" else "json")
    writeBytesToDownloads(ctx, export.fileName, export.mime, export.bytes)
}

/**
 * 发图前大图自动压缩：超过 1600px 或 800KB 时缩放并压缩为 JPEG 缓存，减少上传耗时与 Token 消耗。
 */
fun compressImageIfNeeded(ctx: Context, srcPath: String, maxDim: Int = 1600, quality: Int = 82): String {
    val srcFile = File(srcPath)
    if (!srcFile.exists()) return srcPath
    if (srcFile.length() <= 800 * 1024L) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(srcPath, opts)
        if (opts.outWidth <= maxDim && opts.outHeight <= maxDim) return srcPath
    }
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(srcPath, bounds)
        var inSample = 1
        while (bounds.outWidth / inSample > maxDim * 2 || bounds.outHeight / inSample > maxDim * 2) {
            inSample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            srcPath,
            BitmapFactory.Options().apply { inSampleSize = inSample },
        ) ?: return srcPath
        val scale = minOf(1f, maxDim.toFloat() / maxOf(decoded.width, decoded.height).coerceAtLeast(1))
        val finalBmp = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
        val outDir = File(ctx.cacheDir, "compressed_imgs").apply { mkdirs() }
        val outFile = File(outDir, "img_${System.currentTimeMillis()}_${srcFile.nameWithoutExtension}.jpg")
        FileOutputStream(outFile).use { fos ->
            finalBmp.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        }
        if (finalBmp !== decoded) finalBmp.recycle()
        decoded.recycle()
        outFile.absolutePath
    }.getOrDefault(srcPath)
}
