package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.agyapp.client.scheduler.ScheduledTaskStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断包：把排障需要的东西打成一个 zip，方便用户发给作者。
 * 包含：设备/版本信息、最近错误、崩溃记录、最近 diag 日志、已启用的设置摘要、定时任务列表（脱敏）。
 * 不包含：账号凭据、token、密码、聊天正文。
 */
internal object DiagnosticsPackage {

    /** 生成诊断包到 cacheDir/diag/，返回文件。必须在 IO 线程调用。 */
    fun build(ctx: Context): File {
        val dir = File(ctx.cacheDir, "diag").apply { mkdirs() }
        // 只留最近几份，避免越积越多
        runCatching {
            dir.listFiles()?.filter { f -> f.name.startsWith("agyapp-diag-") && f.name.endsWith(".zip") }
                ?.sortedBy { it.lastModified() }?.dropLast(2)?.forEach { it.delete() }
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val out = File(dir, "agyapp-diag-$stamp.zip")
        ZipOutputStream(out.outputStream().buffered()).use { zos ->
            fun put(name: String, text: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("info.txt", deviceInfo(ctx))
            put("recent_errors.json", recentErrorsJson())
            put("crashes.txt", crashesText(ctx))
            put("scheduled_tasks.txt", scheduledTasksText(ctx))
            put("settings.txt", settingsSummary(ctx))
            put("recent_logs.txt", recentLogs(ctx))
        }
        return out
    }

    /** 系统分享面板：把诊断包发出去。 */
    fun share(ctx: Context, file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "agyapp 诊断包")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "分享诊断包").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun deviceInfo(ctx: Context): String = buildString {
        appendLine("生成时间: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()))
        appendLine("应用: " + ctx.packageName)
        appendLine("版本: " + appVersion(ctx))
        appendLine("设备: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("系统: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("rootMode: ${RuntimeEnv.rootMode}")
        appendLine("runtimeReady: ${File(NATIVE).exists()}")
    }

    private fun recentErrorsJson(): String = runCatching {
        ErrorLogStore.load().let { list ->
            val arr = JSONArray()
            list.take(50).forEach { e ->
                arr.put(JSONObject().put("timestamp", e.timestamp).put("tag", e.tag).put("message", e.message))
            }
            arr.toString(2)
        }
    }.getOrDefault("[]")

    private fun crashesText(ctx: Context): String = runCatching {
        CrashLogger.pendingCrashes(ctx).take(5).joinToString("\n\n=====\n\n") { f ->
            "--- ${f.name} ---\n" + f.readText().take(20_000)
        }.ifBlank { "（无崩溃记录）" }
    }.getOrDefault("")

    private fun scheduledTasksText(ctx: Context): String = runCatching {
        ScheduledTaskStore.load(ctx).joinToString("\n") { t ->
            "- [${if (t.enabled) "启用" else "停用"}] ${t.name} | 触发=${t.schedule.kind} | 上次=${t.lastStatus?.wireValue ?: "-"} | " +
                "能力=${t.capabilities}"
        }.ifBlank { "（无定时任务）" }
    }.getOrDefault("")

    private fun settingsSummary(ctx: Context): String = runCatching {
        ctx.getSharedPreferences("agy", Context.MODE_PRIVATE).all.entries
            .filter { (k, _) -> k !in SECRET_KEYS }
            .joinToString("\n") { (k, v) -> "$k = $v" }
    }.getOrDefault("")

    private fun recentLogs(ctx: Context): String = runCatching {
        val p = RuntimeEnv.exec("logcat -d -t 200 --pid=${android.os.Process.myPid()} 2>/dev/null")
        val out = p.inputStream.bufferedReader().readText().also { p.waitFor() }
        out.take(60_000).ifBlank { "（无日志）" }
    }.getOrDefault("")

    private val SECRET_KEYS = setOf("proxy_url", "token", "password")
}
