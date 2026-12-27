package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 「自改版」（包名 com.agyapp.client.selfdev）首次启动时的一次性数据种子。
 *
 * 主版（com.agyapp.client）里跑着的 Codex 要能改源码、构建并安装自改版而不杀掉自己——
 * 自改版必须是独立包名。但独立包名意味着自己的私有目录、SharedPreferences 都是空的：
 * 会话、设置、账号列表、记忆、已登录的后端选择全丢了，开机就得重新走引导。
 * 这里在「还没从主版拷过数据」时用 su 把主版的私有文件与 prefs 拷一份过来。
 *
 * 共享的部分：/data/local/tmp/agy（agy 运行时、账号仓库、Linux 环境与各后端登录态）本来就是按路径共用的。
 * 不拷的：bin/（phone-ctl，自改版会按自己的包名重新生成）、backends/（runner 脚本里写死了 filesDir）、
 * bridge.env / cli.pid（进程相关的临时文件）。
 *
 * 注意：自改版是全新 uid，KernelSU 默认不给它 root → 第一次启动时 su 会被拒。
 * 所以这里「只在真正拷成功后才落 marker」，并在每次 refreshRuntime 时重试（用户授完 Root 回来就能补上）；
 * 补拷发生时 App 的 SharedPreferences 已经在内存里读过了，需要提示用户重开一次。
 */
internal object DevSeed {

    const val MAIN_PKG = "com.agyapp.client"
    private const val MARKER = ".seeded_from_main"

    /** 是否需要（且成功）从主版补拷数据；返回 true 表示「这次刚拷完，界面要重开才生效」。 */
    @Synchronized
    fun maybeSeed(ctx: Context): Boolean {
        val pkg = ctx.packageName
        if (pkg == MAIN_PKG) return false
        if (!pkg.startsWith(MAIN_PKG)) return false
        val filesDir = ctx.filesDir
        if (File(filesDir, MARKER).exists()) return false
        // #33 用应用真实的 dataDir，不写死 /data/user/0/<pkg>（多用户/work profile 也可用）
        val dataDir = ctx.applicationInfo.dataDir
        val ok = runCatching { copyFromMain(pkg, dataDir) }.getOrDefault(false)
        if (ok) runCatching { File(filesDir, MARKER).createNewFile() }
        return ok
    }

    private fun copyFromMain(pkg: String, dataDir: String): Boolean {
        val dst = dataDir.trimEnd('/').ifEmpty { "/data/user/0/$pkg" }
        val src = "/data/user/0/$MAIN_PKG"
        // 绝不覆盖自己：只有主版有文件时才动
        // #30/#34 任一 cp/chown/restorecon 失败都记 FAIL=1，失败不输出 SEEDED（不落 marker，下次重试）
        val cmd = """
            SRC=$src
            DST=$dst
            FAIL=0
            [ -d "${'$'}SRC/files" ] || exit 0
            uid=${'$'}(stat -c %u "${'$'}DST" 2>/dev/null)
            [ -n "${'$'}uid" ] || exit 0
            # su 可用性探测：不可用（未授权）就什么都不做，下次启动/刷新再试
            id -u >/dev/null 2>&1 || exit 0
            [ "${'$'}(id -u)" = "0" ] || exit 0
            mkdir -p "${'$'}DST/files" "${'$'}DST/shared_prefs" 2>/dev/null || FAIL=1
            for f in "${'$'}SRC"/shared_prefs/*.xml; do
                [ -e "${'$'}f" ] || continue
                cp -f "${'$'}f" "${'$'}DST/shared_prefs/" || FAIL=1
            done
            for f in "${'$'}SRC"/files/* "${'$'}SRC"/files/.[!.]*; do
                [ -e "${'$'}f" ] || continue
                b=${'$'}(basename "${'$'}f")
                case "${'$'}b" in
                    bin|backends|bridge.env|cli.pid|$MARKER) continue ;;
                esac
                cp -a "${'$'}f" "${'$'}DST/files/" || FAIL=1
            done
            chown -R "${'$'}uid:${'$'}uid" "${'$'}DST/files" "${'$'}DST/shared_prefs" || FAIL=1
            restorecon -R "${'$'}DST/files" "${'$'}DST/shared_prefs" >/dev/null 2>&1 || FAIL=1
            [ "${'$'}FAIL" = "0" ] && [ -f "${'$'}DST/shared_prefs/agy.xml" ] && echo SEEDED || echo NOSEED
        """.trimIndent()
        // #32 su 拷贝放后台线程执行，主线程只做有上限的等待（最多 12 秒）
        var ok = false
        val worker = Thread {
            runCatching {
                val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor()
                android.util.Log.i("AgyApp", "DevSeed: ${out.trim().takeLast(120)}")
                ok = out.contains("SEEDED")
            }
        }
        worker.start()
        worker.join(12_000L)
        return ok
    }
}
