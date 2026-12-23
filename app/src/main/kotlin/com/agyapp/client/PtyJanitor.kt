package com.agyapp.client

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File

internal data class PtyProcessInfo(
    val pid: Int,
    val ppid: Int,
    val uid: Int,
    val ageSec: Long,
    val cmdline: String,
    val stale: Boolean,
    val staleReason: String,
)

internal data class PtyCleanResult(
    val killed: List<Pair<Int, String>>,
)

/**
 * 失效 PTY / 孤儿进程清理与体检器。
 *
 * 真实机制说明（无 PR_SET_PDEATHSIG）：
 * - `libagypty.so` 仓库内无源码且 chroot 无 gcc/clang，二进制本身未修改，不具备内核级随父退出能力；
 * - 实际通过 `{agyRoot}/pty_registry` 在登录启动时主动登记 PTY PID，并在登录结束与 App 启动时扫描补杀；
 * - 已知边界：只有登录流程的 PTY 会写入注册表，若发生异常断电/强杀，注册表可能残留无效 PID，需等下次启动或设置页「进程体检」清理。
 * - 严格遵循白名单规则，只清理已失效的 libagypty / 非 ACP 孤儿进程，绝不误杀正常 ACP。
 */
internal object PtyJanitor {

    private const val TAG = "agy"
    private const val PREF_FILE = "agy_settings"
    const val KEY_ENABLED = "pty_janitor_enabled"
    private const val MIN_AGE_SEC = 60L
    private const val CLK_TCK = 100L

    fun registryPath(): String = "${RuntimeEnv.agyRoot()}/pty_registry"

    fun cleanRegistry(ctx: Context): Int {
        val reg = registryPath()
        val raw = runCatching {
            val p = RuntimeEnv.exec("cat ${shq(reg)} 2>/dev/null || true", merge = false)
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrNull().orEmpty()
        val pids = raw.lineSequence().mapNotNull { it.trim().toIntOrNull() }.distinct().toList()
        if (pids.isEmpty()) return 0

        val keep = ArrayList<Int>()
        val killed = ArrayList<Int>()
        for (pid in pids) {
            val check = runCatching {
                val p = RuntimeEnv.exec(
                    "if [ -d /proc/$pid ]; then " +
                        "ppid=\$(awk '/^PPid:/{print \$2}' /proc/$pid/status 2>/dev/null); " +
                        "cmd=\$(timeout 2 tr '\\0' ' ' < /proc/$pid/cmdline 2>/dev/null); " +
                        "printf '%s\t%s' \"\$ppid\" \"\$cmd\"; " +
                        "fi",
                    merge = false,
                )
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }.getOrNull().orEmpty()
            if (check.isBlank()) continue // 进程已退出，自动从注册表剔除
            val ppid = check.substringBefore('\t').toIntOrNull() ?: -1
            val cmd = check.substringAfter('\t', "")
            val firstBin = cmd.substringBefore(' ').trim()
            val binMissing = firstBin.startsWith("/") && !File(firstBin).exists()
            if (ppid == 1 || binMissing) {
                killProcessTree(pid)
                killed.add(pid)
            } else {
                keep.add(pid)
            }
        }
        runCatching {
            val content = keep.joinToString("\n")
            if (content.isEmpty()) {
                RuntimeEnv.exec("rm -f ${shq(reg)}", merge = true).waitFor()
            } else {
                RuntimeEnv.exec("printf '%s\\n' ${shq(content)} > ${shq(reg)}", merge = true).waitFor()
            }
        }
        if (killed.isNotEmpty()) {
            val msg = "注册表清理 ${killed.size} 个孤儿 PTY 进程树：${killed.joinToString(",")}"
            Log.i(TAG, msg)
            ErrorLogStore.record("PtyJanitor", msg)
        }
        return killed.size
    }

    fun killProcessTree(pid: Int) {
        if (pid <= 1) return
        runCatching {
            RuntimeEnv.exec(
                "for c in \$(ps -A -o pid,ppid 2>/dev/null | awk -v p=$pid '\$2==p{print \$1}'); do kill -9 \$c 2>/dev/null; done; kill -9 $pid 2>/dev/null || true",
                merge = true,
            ).waitFor()
        }
    }

    fun isEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun runOnStartup(ctx: Context) {
        runCatching {
            if (!isEnabled(ctx)) return
            cleanRegistry(ctx)
            cleanStale(ctx)
        }
    }

    fun inspect(ctx: Context): List<PtyProcessInfo> {
        val agyRoot = RuntimeEnv.agyRoot()
        val nativeBin = "$agyRoot/bin/antigravity"
        val myUid = Process.myUid()
        val raw = runCatching {
            val script = """
                UP=${'$'}(awk '{print int(${'$'}1)}' /proc/uptime 2>/dev/null || echo 0)
                MYPID=${'$'}${'$'}
                PARENT=${'$'}(awk '/^PPid:/{print ${'$'}2}' /proc/${'$'}${'$'}/status 2>/dev/null)
                PIDS=${'$'}(ps -A -o pid,args 2>/dev/null | grep -E 'libagypty\.so|antigravity' | grep -v grep | awk '{print ${'$'}1}')
                for p in ${'$'}PIDS; do
                  [ "${'$'}p" = "${'$'}MYPID" ] && continue
                  [ "${'$'}p" = "${'$'}PARENT" ] && continue
                  d="/proc/${'$'}p"
                  [ -r "${'$'}d/cmdline" ] || continue
                  cmd=${'$'}(timeout 2 tr '\0' ' ' < "${'$'}d/cmdline" 2>/dev/null)
                  case "${'$'}cmd" in
                    *libagypty.so*|*"$nativeBin"*) ;;
                    *) continue ;;
                  esac
                  case "${'$'}cmd" in
                    *"ps -A -o pid,args"*|*"grep -E"*) continue ;;
                  esac
                  uid=${'$'}(awk '/^Uid:/{print ${'$'}2}' "${'$'}d/status" 2>/dev/null)
                  st=${'$'}(cat "${'$'}d/stat" 2>/dev/null)
                  rest=${'$'}{st##*) }
                  ppid=${'$'}(echo "${'$'}rest" | awk '{print ${'$'}2}')
                  start=${'$'}(echo "${'$'}rest" | awk '{print ${'$'}20}')
                  printf '%s\t%s\t%s\t%s\t%s\t%s\n' "${'$'}p" "${'$'}ppid" "${'$'}uid" "${'$'}start" "${'$'}UP" "${'$'}cmd"
                done
            """.trimIndent()
            val proc = RuntimeEnv.exec(script, merge = false)
            val text = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            text
        }.getOrNull().orEmpty()

        val result = ArrayList<PtyProcessInfo>()
        for (line in raw.lineSequence()) {
            val parts = line.split('\t')
            if (parts.size < 6) continue
            val pid = parts[0].toIntOrNull() ?: continue
            val ppid = parts[1].toIntOrNull() ?: -1
            val uid = parts[2].toIntOrNull() ?: -1
            val startTicks = parts[3].toLongOrNull() ?: 0L
            val uptimeSec = parts[4].toLongOrNull() ?: 0L
            val cmdline = parts[5].trim()
            if (uid != 0 && uid != myUid) continue
            if (cmdline.contains(" antigravity acp") || cmdline.endsWith("/antigravity acp")) continue

            val ageSec = (uptimeSec - startTicks / CLK_TCK).coerceAtLeast(0L)
            val (stale, reason) = evaluateStale(cmdline, ppid, ageSec)
            result.add(PtyProcessInfo(pid, ppid, uid, ageSec, cmdline, stale, reason))
        }
        return result.sortedByDescending { it.ageSec }
    }

    fun cleanStale(ctx: Context): PtyCleanResult {
        val list = inspect(ctx)
        val targets = list.filter { it.stale }
        if (targets.isEmpty()) return PtyCleanResult(emptyList())

        val killed = ArrayList<Pair<Int, String>>()
        val targetPids = targets.map { it.pid }.toSet()
        val extraChildren = list.filter { it.ppid in targetPids && it.pid !in targetPids }
        val allToKill = targets + extraChildren

        val pidArg = allToKill.joinToString(" ") { it.pid.toString() }
        runCatching {
            RuntimeEnv.exec("kill -9 $pidArg 2>/dev/null || true", merge = true).waitFor()
        }
        allToKill.forEach { info ->
            val reason = if (info.stale) info.staleReason else "失效PTY子进程(ppid=${info.ppid})"
            killed.add(info.pid to reason)
        }
        if (killed.isNotEmpty()) {
            val summary = "清掉 ${killed.size} 个失效 PTY 进程：" +
                killed.joinToString("; ") { (pid, reason) -> "pid=$pid($reason)" }
            Log.i(TAG, summary)
            ErrorLogStore.record("PtyJanitor", summary)
        }
        return PtyCleanResult(killed)
    }

    private fun evaluateStale(cmdline: String, ppid: Int, ageSec: Long): Pair<Boolean, String> {
        if (ageSec <= MIN_AGE_SEC) return false to ""
        val firstToken = cmdline.substringBefore(' ').trim()
        val appPathMatch = Regex("""(/data/app/~~[^\s]+)""").find(cmdline)
        if (appPathMatch != null) {
            val path = appPathMatch.groupValues[1]
            val parent = File(path).parentFile
            if (parent == null || !parent.exists()) {
                return true to "旧APK目录已删除"
            }
        }
        if (firstToken.startsWith("/") && !File(firstToken).exists()) {
            return true to "可执行文件已不存在"
        }
        if (ppid == 1 && !cmdline.contains(" acp")) {
            return true to "ppid=1 孤儿进程"
        }
        return false to ""
    }
}
