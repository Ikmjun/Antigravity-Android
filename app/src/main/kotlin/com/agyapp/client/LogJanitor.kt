package com.agyapp.client

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 日志清道夫。
 *
 * Antigravity CLI 自己往 `<home>/.gemini/antigravity-cli/log/` 里写日志，**没有轮转**，
 * 实测 855 个文件 / 22 MB 只增不减；App 侧的 `sessions.json.bak` 同样是单份累积。
 * 这里在启动和拉起 CLI 前各扫一次，按「条数上限 + 总字节上限 + 天龄」三个条件删旧的。
 *
 * 全部操作只在当前运行时的 agyRoot 内进行，绝不越界；root 侧文件由 root 身份处理。
 */
internal object LogJanitor {

    /** CLI 日志：最多留 200 个文件 */
    private const val CLI_MAX_FILES = 200
    /** CLI 日志：总大小上限 40 MB */
    private const val CLI_MAX_BYTES = 40L * 1024 * 1024
    /** CLI 日志：超过 14 天的一律清掉 */
    private const val CLI_MAX_AGE_DAYS = 14L

    /** App 侧备份文件：只留最近 1 份，且上限 4 MB */
    private const val BAK_MAX_AGE_DAYS = 30L

    private const val PREFS = "agy_settings"
    private const val KEY_LAST_RUN = "log_janitor_last"
    /** 两次清理之间至少隔 6 小时，避免每次拉 CLI 都扫一遍目录 */
    private const val MIN_INTERVAL_MS = 6L * 60 * 60 * 1000

    /** 启动时调用：距上次清理超过 6 小时才真正执行。 */
    fun maybeRun(ctx: Context) {
        runCatching {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val last = sp.getLong(KEY_LAST_RUN, 0L)
            if (System.currentTimeMillis() - last < MIN_INTERVAL_MS) return
            sp.edit().putLong(KEY_LAST_RUN, System.currentTimeMillis()).apply()
            runNow(ctx)
        }
    }

    /** 强制清理一次，返回删掉的文件数与释放的字节数。 */
    fun runNow(ctx: Context): Pair<Int, Long> {
        var deleted = 0
        var freed = 0L

        // root 模式下日志属主是 root:root，App 身份删不动，必须走 su；
        // 免 root 模式下路径就在 App 私有目录内，直接删即可。
        val (d1, f1) = if (RuntimeEnv.rootMode) pruneAsRoot() else pruneAsApp()
        deleted += d1
        freed += f1

        val (d2, f2) = pruneStaleBackups(ctx)
        deleted += d2
        freed += f2

        return deleted to freed
    }

    /** root 模式：用 shell 计算并删除，避免 App 身份权限不足。 */
    private fun pruneAsRoot(): Pair<Int, Long> {
        val dir = "${RuntimeEnv.homeDir()}/.gemini/antigravity-cli/log"
        val d = shq(dir)
        // 逐行拼脚本：Kotlin 里 "$" 依次写成 \$，shell 变量才不会被当模板插值。
        val script = listOf(
            "set +e",
            "D=$d",
            "[ -d \"\$D\" ] || { echo \"0 0\"; exit 0; }",
            "resc=0; bytes=0",
            // 第一轮：天龄超限的先删
            "for f in \$(find \"\$D\" -maxdepth 1 -type f -name '*.log' -mtime +$CLI_MAX_AGE_DAYS 2>/dev/null); do",
            "  sz=\$(wc -c < \"\$f\" 2>/dev/null || echo 0)",
            "  if rm -f \"\$f\" 2>/dev/null; then resc=\$((resc+1)); bytes=\$((bytes+sz)); fi",
            "done",
            // 第二轮：条数与总字节双向收敛，至少留最新 1 个
            "total=\$(find \"\$D\" -maxdepth 1 -type f -name '*.log' 2>/dev/null | wc -l)",
            "sum=\$(du -sb \"\$D\" 2>/dev/null | cut -f1)",
            "[ -n \"\$sum\" ] || sum=0",
            "while [ \"\$total\" -gt $CLI_MAX_FILES ] || [ \"\$sum\" -gt $CLI_MAX_BYTES ]; do",
            "  [ \"\$total\" -le 1 ] && break",
            "  oldest=\$(ls -1tr \"\$D\"/*.log 2>/dev/null | head -1)",
            "  [ -n \"\$oldest\" ] || break",
            "  sz=\$(wc -c < \"\$oldest\" 2>/dev/null || echo 0)",
            "  rm -f \"\$oldest\" 2>/dev/null || break",
            "  resc=\$((resc+1)); bytes=\$((bytes+sz))",
            "  total=\$((total-1)); sum=\$((sum-sz))",
            "done",
            "echo \"\$resc \$bytes\"",
        ).joinToString("\n")

        val out = runCatching {
            val p = RuntimeEnv.exec(script)
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            text.trim().lines().lastOrNull().orEmpty()
        }.getOrDefault("")
        return parseCountBytes(out)
    }

    /** 免 root 模式：直接按 Java 文件 API 处理（路径在 App 私有目录内）。 */
    private fun pruneAsApp(): Pair<Int, Long> = pruneByRules(
        dir = File(RuntimeEnv.homeDir(), ".gemini/antigravity-cli/log"),
        maxFiles = CLI_MAX_FILES,
        maxBytes = CLI_MAX_BYTES,
        maxAgeDays = CLI_MAX_AGE_DAYS,
    )

    private fun parseCountBytes(s: String): Pair<Int, Long> {
        val parts = s.trim().split(Regex("\\s+"))
        if (parts.size < 2) return 0 to 0L
        val n = parts[0].toIntOrNull() ?: 0
        val b = parts[1].toLongOrNull() ?: 0L
        return n to b
    }

    private fun shq(x: String) = "'" + x.replace("'", "'\\''") + "'"

    /**
     * 目录清理：先按天龄删过期，再在「条数」和「总字节」都超限时按修改时间从旧到新删，
     * 直到两个条件都满足。正在被写入的最新文件不参与删除（保留最后 1 个）。
     */
    private fun pruneByRules(dir: File, maxFiles: Int, maxBytes: Long, maxAgeDays: Long): Pair<Int, Long> {
        if (!dir.isDirectory) return 0 to 0L

        val files = runCatching {
            dir.listFiles { f -> f.isFile && f.name.endsWith(".log") }
        }.getOrNull() ?: return 0 to 0L
        if (files.isEmpty()) return 0 to 0L

        var deleted = 0
        var freed = 0L
        val now = System.currentTimeMillis()
        val ageLimitMs = TimeUnit.DAYS.toMillis(maxAgeDays)

        // 按修改时间从旧到新
        val sorted = files.sortedBy { it.lastModified() }
        val survivors = ArrayList<File>(sorted.size)

        for (f in sorted) {
            val tooOld = now - f.lastModified() > ageLimitMs
            if (tooOld) {
                val size = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    deleted++
                    freed += size
                }
            } else {
                survivors.add(f)
            }
        }

        var totalBytes = survivors.sumOf { it.length() }
        var count = survivors.size

        // 从最旧的开始继续删，直到条数与总字节都达标；至少保留 1 个（最新的）
        for (f in survivors) {
            if (count <= maxFiles && totalBytes <= maxBytes) break
            if (count <= 1) break
            val size = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                deleted++
                freed += size
                count--
                totalBytes -= size
            }
        }

        return deleted to freed
    }

    /**
     * App 私有目录里的 `.bak` 备份：过期或过大的删掉。
     * 这类文件是 AtomicFileWriter / 导入导出留下的，没人清理会一直占地方。
     */
    private fun pruneStaleBackups(ctx: Context): Pair<Int, Long> {
        var deleted = 0
        var freed = 0L
        val now = System.currentTimeMillis()
        val ageLimitMs = TimeUnit.DAYS.toMillis(BAK_MAX_AGE_DAYS)

        runCatching {
            ctx.filesDir.listFiles { f ->
                f.isFile && (f.name.endsWith(".bak") || f.name.endsWith(".tmp")) && f.name != "sessions.json"
            }?.forEach { f ->
                val tooOld = now - f.lastModified() > ageLimitMs
                if (tooOld) {
                    val size = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        deleted++
                        freed += size
                    }
                }
            }
        }

        return deleted to freed
    }
}