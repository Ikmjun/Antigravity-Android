package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 主版包名：只有主版走应用内下载安装；自改版（selfdev）等跳过。 */
internal const val MAIN_PACKAGE = "com.agyapp.client"

private const val REPO_RELEASES = "https://github.com/Ikmjun/Antigravity-Android/releases/download"

/** Release 资产里的 APK 直链。 */
internal fun appApkUrl(tag: String): String =
    "$REPO_RELEASES/v${tag.trim().removePrefix("v")}/app-fast.apk"

/** Release 资产里的校验和清单。 */
internal fun appShaUrl(tag: String): String =
    "$REPO_RELEASES/v${tag.trim().removePrefix("v")}/SHA256SUMS.txt"

/** 把 GitHub Release atom 的 HTML 内容转成纯文本（供界面展示更新内容）。 */
internal fun parseReleaseNotes(html: String): String {
    var s = html
    // 换行语义的标签先转成换行
    s = Regex("(?i)<br\\s*/?>").replace(s, "\n")
    s = Regex("(?i)</(p|li|h[1-6]|div|tr)>").replace(s, "\n")
    // 其余标签去掉
    s = Regex("<[^>]+>").replace(s, "")
    // 常见实体解码
    s = s.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
    // 压缩连续空行
    s = s.lines().map { it.trimEnd() }.joinToString("\n")
    s = Regex("\n{3,}").replace(s, "\n\n").trim()
    return s.take(1500)
}

/** 下载 Release 里的 app-fast.apk 到 cache/app_update，带进度回调；有 SHA256SUMS 则校验。 */
internal fun downloadApk(
    ctx: Context,
    tag: String,
    openConn: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
    onProgress: (Float) -> Unit,
): Result<String> {
    val dir = File(ctx.cacheDir, "app_update").apply { mkdirs() }
    val part = File(dir, "app-fast.apk.part")
    val finalFile = File(dir, "app-fast.apk")
    if (part.exists()) part.delete()
    return runCatching {
        val conn = openConn(appApkUrl(tag))
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "agyapp")
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastReported = 0L
            val lastTime = LongArray(1)
            conn.inputStream.use { ins ->
                part.outputStream().use { outs ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        outs.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (downloaded - lastReported >= 256 * 1024 || now - lastTime[0] >= 300) {
                            lastReported = downloaded
                            lastTime[0] = now
                            onProgress(if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f)
                        }
                    }
                }
            }
            onProgress(1f)
        } finally {
            conn.disconnect()
        }
        // 校验：拿不到 SHA256SUMS 就跳过，不阻塞
        val expected = runCatching {
            val conn = openConn(appShaUrl(tag))
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "agyapp")
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.lines()?.firstNotNullOfOrNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 2 && parts.last() == "app-fast.apk") parts.first().lowercase() else null
        }
        if (expected != null) {
            val actual = sha256Of(part).lowercase()
            if (actual != expected) {
                part.delete()
                throw IOException("校验失败")
            }
        }
        if (finalFile.exists()) finalFile.delete()
        if (!part.renameTo(finalFile)) {
            part.copyTo(finalFile, overwrite = true)
            part.delete()
        }
        finalFile.absolutePath
    }
}

private fun sha256Of(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { ins ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

/** 拉起系统安装器安装已下载的 APK。 */
internal fun installApk(ctx: Context, apkPath: String): Boolean = runCatching {
    val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(apkPath))
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    ctx.startActivity(intent)
    true
}.getOrDefault(false)
