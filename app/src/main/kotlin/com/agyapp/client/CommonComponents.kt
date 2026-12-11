package com.agyapp.client
import com.itos.coui.shape.CouiShape

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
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
 * 上下文 Token 明细弹窗：估算系统提示、对话正文、工具输出占比，并支持一键压缩。
 */
@Composable
fun TokenDetailDialog(
    turns: List<Turn>,
    usedTokens: Int,
    limitTokens: Int,
    busy: Boolean,
    onCompress: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val (userChars, agentChars, toolChars) = remember(turns) {
        var u = 0
        var a = 0
        var t = 0
        turns.forEach { turn ->
            if (turn.role == Role.User) {
                u += turn.text.length
            } else {
                a += turn.text.length + turn.thoughtText.length
                turn.tools.forEach { call ->
                    t += call.detail.length + call.output.length
                }
            }
        }
        Triple(u, a, t)
    }
    val totalChars = (userChars + agentChars + toolChars).coerceAtLeast(1)
    val safeLimit = limitTokens.coerceAtLeast(1)
    val ratio = (usedTokens.toFloat() / safeLimit.toFloat()).coerceIn(0f, 1f)
    val pct = (ratio * 100f).toInt()

    Dialog(
        onDismissRequest = onDismiss,
        title = "上下文 Token 明细",
        confirmAction = CouiDialogAction(
            text = if (busy) "运行中…" else "一键压缩",
            enabled = !busy && turns.isNotEmpty(),
            onClick = {
                onDismiss()
                onCompress()
            },
        ),
        dismissAction = CouiDialogAction("关闭", onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = "已用 / 上限", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                Text(text = "${usedTokens / 1000}K / ${safeLimit / 1000}K ($pct%)", kind = CouiTextKind.ItemSummary, color = cs.onSurface)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CouiShape(3.dp, 3f))
                    .background(cs.outlineVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                        .height(6.dp)
                        .clip(CouiShape(3.dp, 3f))
                        .background(if (pct >= 80) ThemeTokens.danger(CouiTheme.isDark) else cs.accent),
                )
            }
            Spacer(Modifier.height(2.dp))
            TokenRow("用户消息", "${userChars} 字符", "${userChars * 100 / totalChars}%")
            TokenRow("助手回复与思考", "${agentChars} 字符", "${agentChars * 100 / totalChars}%")
            TokenRow("工具调用与输出", "${toolChars} 字符", "${toolChars * 100 / totalChars}%")
            TokenRow("总轮次", "${turns.size} 条", "")
        }
    }
}

@Composable
private fun TokenRow(label: String, value: String, pct: String) {
    val cs = CouiTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        Text(
            text = if (pct.isNotEmpty()) "$value · $pct" else value,
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurface,
        )
    }
}

/**
 * 导出会话为 Markdown 或纯文本文件到 /sdcard/Download。
 */
fun exportSessionToFile(ctx: Context, session: Session, asMarkdown: Boolean): Result<File> = runCatching {
    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        ?.takeIf { it.exists() || it.mkdirs() }
        ?: ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: ctx.filesDir
    val safeTitle = session.title.ifBlank { "未命名会话" }
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        .take(28)
    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
    val ext = if (asMarkdown) "md" else "txt"
    val outFile = File(dir, "FoldAgy_${safeTitle}_$ts.$ext")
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
    outFile.writeText(sb.toString())
    outFile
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
