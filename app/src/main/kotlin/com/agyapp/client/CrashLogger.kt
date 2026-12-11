package com.agyapp.client

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃兜底日志：进程内未捕获异常落盘到 `filesDir/crash/crash-<时间戳>.txt`，
 * 只保留最近 [MAX_FILES] 个，写完后仍然调用原有 handler（不吞异常、不改变系统行为）。
 *
 * 只写应用私有目录，不需要任何新权限。
 */
object CrashLogger {

    private const val TAG = "AgyCrash"

    /** 最多保留的崩溃文件数。 */
    const val MAX_FILES = 10

    /** 崩溃目录名（位于 filesDir 下）。 */
    const val DIR_NAME = "crash"

    private val lock = Any()

    @Volatile
    private var installed = false

    /** 崩溃记录目录：`<filesDir>/crash`。 */
    fun dir(context: Context): File = File(context.filesDir, DIR_NAME)

    /**
     * 幂等安装全局未捕获异常处理器；重复调用只生效一次。
     * 捕获到的异常先落盘，再转发给安装前的 handler。
     */
    fun install(context: Context) {
        val appCtx = context.applicationContext ?: context
        synchronized(lock) {
            if (installed) return
            installed = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching { writeCrashFile(appCtx, thread, throwable) }
                    .onFailure { Log.e(TAG, "崩溃日志写入失败", it) }
                // 不吞崩溃：交回原有 handler（通常是系统的 KillApplicationHandler）
                if (previous != null) {
                    previous.uncaughtException(thread, throwable)
                } else {
                    runCatching {
                        android.os.Process.killProcess(android.os.Process.myPid())
                        kotlin.system.exitProcess(10)
                    }
                }
            }
            Log.i(TAG, "崩溃兜底处理器已安装，目录=${dir(appCtx).absolutePath}")
        }
    }

    /** 尚未处理的崩溃记录，按时间从新到旧。 */
    fun pendingCrashes(context: Context): List<File> = runCatching {
        val d = dir(context)
        if (!d.isDirectory) return emptyList()
        d.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }.getOrDefault(emptyList())

    /** 删除指定崩溃记录（例如 UI 里"已读"后清理）。 */
    fun delete(context: Context, file: File): Boolean =
        runCatching { file.exists() && file.canonicalPath.startsWith(dir(context).canonicalPath) && file.delete() }
            .getOrDefault(false)

    private fun writeCrashFile(context: Context, thread: Thread, throwable: Throwable) {
        val d = dir(context)
        if (!d.isDirectory && !d.mkdirs()) {
            Log.e(TAG, "无法创建崩溃目录: ${d.absolutePath}")
            return
        }
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(now))
        // 同一毫秒可能重复，追加线程 id 降低撞名概率
        val file = File(d, "crash-$stamp-${thread.id}.txt")

        val chain = StringWriter()
        PrintWriter(chain).use { throwable.printStackTrace(it) }

        val body = buildString(512) {
            append("时间: ")
            append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(now)))
            append(" (epoch=").append(now).append(")\n")
            append("包名: ").append(context.packageName).append('\n')
            append("版本: ").append(versionName(context)).append('\n')
            append("线程: ").append(thread.name).append(" (id=").append(thread.id).append(")\n")
            append("设备: ").append(Build.MODEL).append(" / ").append(Build.MANUFACTURER)
            append(" / Android ").append(Build.VERSION.RELEASE)
            append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
            append("异常类型: ").append(throwable.javaClass.name).append('\n')
            append("\n---- 异常链 ----\n")
            append(chain.toString())
            append("\n---- AndroidRuntime 摘要 ----\n")
            append(Log.getStackTraceString(throwable))
            append('\n')
        }
        file.writeText(SensitiveDataRedactor.redactLine(body) ?: body)
        Log.e(TAG, "崩溃已记录: ${file.absolutePath}")
        prune(d)
    }

    private fun versionName(context: Context): String = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        "${pi.versionName ?: "?"} (${pi.longVersionCode})"
    }.getOrDefault("unknown")

    /** 只保留最新 [MAX_FILES] 个崩溃文件，超出的删最旧。 */
    private fun prune(d: File) {
        runCatching {
            val files = d.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
                ?: return
            if (files.size <= MAX_FILES) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_FILES)
                .forEach { runCatching { it.delete() } }
        }
    }
}
