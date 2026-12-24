package com.agyapp.client

/** 运行时命令执行小工具（原定义式子代理已删除，仅保留 Backends 仍用到的带超时执行）。 */
internal object SubagentStore {
    /** 执行一条短命令并读 stdout；带硬超时，避免 CLI 不退出把界面卡死。 */
    fun execWithTimeout(cmd: String, timeoutSec: Long = 15): Pair<Int, String> = runCatching {
        val p = RuntimeEnv.exec(cmd)
        val out = StringBuilder()
        val t = Thread {
            runCatching {
                p.inputStream.bufferedReader().use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        out.append(line).append('\n')
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val done = p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        if (!done) {
            runCatching { p.destroyForcibly() }
            t.interrupt()
            return (-9) to out.toString()
        }
        t.join(800)
        p.exitValue() to out.toString()
    }.getOrDefault(-1 to "")
}
