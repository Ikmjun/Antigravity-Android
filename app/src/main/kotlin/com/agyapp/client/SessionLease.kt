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
 * 实现：在 agyRoot/backend-session-locks/ 下按 <backend>__<sid>.lock 建**目录**作为锁
 * （mkdir 原子操作，谁先建成功谁持有），目录内 owner 文件写一行「包名 pid」。
 *  - 内容是别的包名且 pid 还活着（cmdline 仍含该包名）→ 冲突，返回 false，调用方应新建会话；
 *  - 自己包名 / 进程已死 / 内容为空 → 视为残留，删掉后重新原子抢占；
 *  - 抢到后回读校验，写失败或校验不一致返回 false。
 * 兼容旧版把 <name>.lock 当普通文件的格式（读取时回退 cat 文件本身）。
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

    private fun runExit(cmd: String): Int = runCatching {
        val p = RuntimeEnv.exec(cmd, merge = true)
        p.inputStream.bufferedReader().readText()
        p.waitFor()
    }.getOrDefault(-1)

    /** 锁属主读取片段：新格式读 <lock>/owner，旧格式文件读 <lock> 本身。 */
    private fun ownerReadExpr(f: String): String =
        "cat ${shq("$f/owner")} 2>/dev/null || cat ${shq(f)} 2>/dev/null"

    /** 该会话是否被别人（另一个还活着的 App 实例）占着。 */
    fun heldByOther(backend: String, sid: String): Boolean {
        if (sid.isEmpty()) return false
        val f = dir() + "/" + lockName(backend, sid)
        val out = run(ownerReadExpr(f)).trim()
        if (out.isEmpty()) return false
        val parts = out.split(' ')
        if (parts.size < 2) return false
        val pkg = parts[0]
        val pid = parts[1].toIntOrNull() ?: return false
        if (pid <= 1) return false
        if (pkg == selfPkg()) return false              // 自己写的（可能上次残留），不算别人占
        if (!File("/proc/$pid").exists()) return false   // 死进程 → 残留，不算占用
        // #48 再核一次 cmdline 仍含该包名，避免 pid 被系统复用后误判为被占用
        val cmdline = run("cat /proc/$pid/cmdline 2>/dev/null | tr '\\0' ' '").trim()
        return if (cmdline.isNotEmpty()) cmdline.contains(pkg) else true
    }

    /** 尝试占住；返回 true 表示现在归我们。被别的活实例占着或写入校验失败时返回 false。 */
    fun acquire(backend: String, sid: String): Boolean {
        if (sid.isEmpty()) return false
        val d = dir()
        val f = d + "/" + lockName(backend, sid)
        val mine = "${selfPkg()} ${selfPid()}"
        // #46 用 mkdir 原子建锁目录（无 -p）；#47 写完回读校验，并按 shell 退出码判断成败
        val cmd =
            "D=${shq(d)}; F=${shq(f)}; OWN=${shq(mine)}; PKG=${shq(selfPkg())}; " +
                "mkdir -p \"\$D\" 2>/dev/null || exit 2; " +
                "claim() { mkdir \"\$F\" 2>/dev/null || return 1; " +
                "printf '%s' \"\$OWN\" > \"\$F/owner\" 2>/dev/null || { rm -rf \"\$F\" 2>/dev/null; return 1; }; " +
                "v=\$(cat \"\$F/owner\" 2>/dev/null); [ \"\$v\" = \"\$OWN\" ] || { rm -rf \"\$F\" 2>/dev/null; return 1; }; return 0; }; " +
                "claim && exit 0; " +
                "own=\$(cat \"\$F/owner\" 2>/dev/null || cat \"\$F\" 2>/dev/null); " +
                "opkg=\$(printf '%s' \"\$own\" | awk '{print \$1}'); " +
                "opid=\$(printf '%s' \"\$own\" | awk '{print \$2}'); " +
                "if [ -n \"\$opkg\" ] && [ \"\$opkg\" != \"\$PKG\" ] && [ -n \"\$opid\" ] && [ \"\$opid\" -gt 1 ] 2>/dev/null && [ -d \"/proc/\$opid\" ]; then exit 1; fi; " +
                "rm -rf \"\$F\" 2>/dev/null; claim && exit 0; exit 1"
        return runExit(cmd) == 0
    }

    /** 释放我们自己的租约（不是我们的不动）。 */
    fun release(backend: String, sid: String) {
        if (sid.isEmpty()) return
        val f = dir() + "/" + lockName(backend, sid)
        val prefix = selfPkg() + " "
        run(
            "F=${shq(f)}; own=\$(cat \"\$F/owner\" 2>/dev/null || cat \"\$F\" 2>/dev/null); " +
                "case \"\$own\" in ${shq(prefix)}*) rm -rf \"\$F\" 2>/dev/null ;; esac; true",
        )
    }

    /** 释放本实例（同包名 + 同 pid）持有的全部租约（切后端 / 停 ACP / 进程内重启时调用）。 */
    fun releaseAllOwned() {
        val d = dir()
        val mine = "${selfPkg()} ${selfPid()}"
        run(
            "D=${shq(d)}; MINE=${shq(mine)}; " +
                "for f in \"\$D\"/*.lock; do [ -e \"\$f\" ] || continue; " +
                "own=\$(cat \"\$f/owner\" 2>/dev/null || cat \"\$f\" 2>/dev/null); " +
                "[ \"\$own\" = \"\$MINE\" ] && rm -rf \"\$f\" 2>/dev/null; done; true",
        )
    }

    /** 清理所有「写了但进程已死」的残留租约（启动时后台调用）。 */
    fun purgeStale() {
        val d = dir()
        run(
            "D=${shq(d)}; for f in \"\$D\"/*.lock; do [ -e \"\$f\" ] || continue; " +
                "own=\$(cat \"\$f/owner\" 2>/dev/null || cat \"\$f\" 2>/dev/null); " +
                "p=\$(printf '%s' \"\$own\" | awk '{print \$2}'); " +
                "[ -n \"\$p\" ] && [ -d \"/proc/\$p\" ] || rm -rf \"\$f\" 2>/dev/null; done; true",
        )
    }
}
