package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 后端会话租约：同一个「后端 + ACP 会话 id」同一时刻只允许一个 App 实例持有。
 *
 * 为什么需要：Codex 的 app-server 对同一个 thread 只允许一个 writer，第二个客户端去
 * `session/load` 会直接报 “in use by another Codex client”（thread_active_writer）。
 * 主版（com.agyapp.client）和自改版（com.agyapp.client.selfdev）共用 /data/local/tmp/agy，
 * 一旦两边打开同一个会话就会互相踢，表现为「切回来读不了上下文」。
 *
 * 实现：在 agyRoot/backend-session-locks/ 下按 <backend>__<sid>.lock 写一行「包名 pid」。
 *  - 内容是本机自己的包名且 pid 已死 → 视为残留，直接接管；
 *  - 内容是别的包名且 pid 还活着 → 冲突，调用方应改为新建会话，不去硬抢；
 *  - 只读检查不到（没有权限等）时一律当作可用，宁可尝试也别卡住用户。
 *
 * 注意：/data/local/tmp/agy 属主是 root，App 进程直接 File 写会 EACCES，
 * 所以这里所有文件操作都经 RuntimeEnv.exec（su）执行。
 */
internal object SessionLease {

    private const val DIR_NAME = "backend-session-locks"

    private fun dir(ctx: Context? = AppCtx.get()): String = File(RuntimeEnv.agyRoot(), DIR_NAME).absolutePath

    private fun lockName(backend: String, sid: String): String =
        (backend + "__" + sid).replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".lock"

    private fun selfPkg(ctx: Context? = AppCtx.get()): String = ctx?.packageName ?: "unknown"

    private fun selfPid(): Int = android.os.Process.myPid()

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun run(cmd: String): String = runCatching {
        val p = RuntimeEnv.exec(cmd, merge = true)
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    }.getOrDefault("")

    /** 该会话是否被别人（另一个还活着的 App 实例）占着。 */
    fun heldByOther(backend: String, sid: String): Boolean {
        if (sid.isEmpty()) return false
        val f = dir() + "/" + lockName(backend, sid)
        val out = run("cat ${shq(f)} 2>/dev/null").trim()
        if (out.isEmpty()) return false
        val parts = out.split(' ')
        if (parts.size < 2) return false
        val pkg = parts[0]
        val pid = parts[1].toIntOrNull() ?: return false
        if (pid <= 1) return false
        if (pkg == selfPkg()) return false              // 自己写的（可能上次残留），不算别人占
        return File("/proc/$pid").exists()              // 死进程 → 残留，不算占用
    }

    /** 尝试占住；返回 true 表示现在归我们。被别的活实例占着时返回 false。 */
    fun acquire(backend: String, sid: String): Boolean {
        if (sid.isEmpty()) return false
        if (heldByOther(backend, sid)) return false
        val f = dir() + "/" + lockName(backend, sid)
        run("mkdir -p ${shq(dir())}; printf '%s' ${shq("${selfPkg()} ${selfPid()}")} > ${shq(f)} 2>/dev/null; true")
        return true
    }

    /** 释放我们自己的租约（不是我们的不动）。 */
    fun release(backend: String, sid: String) {
        if (sid.isEmpty()) return
        val f = dir() + "/" + lockName(backend, sid)
        run("grep -q ${shq("^" + selfPkg() + " ")} ${shq(f)} 2>/dev/null && rm -f ${shq(f)}; true")
    }

    /** 释放本实例持有的全部租约（切后端 / 停 ACP / 进程内重启时调用）。 */
    fun releaseAllOwned() {
        val d = dir()
        val pkg = selfPkg()
        run(
            "for f in ${shq(d)}/*.lock; do [ -f \"\$f\" ] || continue; " +
                "grep -q ${shq("^" + pkg + " ")} \"\$f\" 2>/dev/null && rm -f \"\$f\"; done; true",
        )
    }

    /** 清理所有「写了但进程已死」的残留租约（启动时调用）。 */
    fun purgeStale() {
        val d = dir()
        run(
            "for f in ${shq(d)}/*.lock; do [ -f \"\$f\" ] || continue; " +
                "p=\$(awk '{print \$2}' \"\$f\" 2>/dev/null); " +
                "[ -n \"\$p\" ] && [ -d \"/proc/\$p\" ] || rm -f \"\$f\"; done; true",
        )
    }
}
