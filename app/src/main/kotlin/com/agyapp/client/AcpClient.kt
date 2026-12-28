package com.agyapp.client

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicInteger

/**
 * ACP（Agent Client Protocol）客户端：一行一个 JSON-RPC 对象，走 agy acp 的 stdio。
 *
 * - 我方发出的请求带自增 id，响应按 id 回调；
 * - 服务端发来的通知（session/update）和请求（session/request_permission）都走 onServer。
 */
class AcpClient(
    private val onServer: (JSONObject) -> Unit,
    private val onExit: (String) -> Unit,
) {
    private var proc: Process? = null
    private var out: BufferedWriter? = null
    @Volatile
    private var pidFilePath: String? = null
    private val nextId = AtomicInteger(1)
    private val pending = HashMap<Int, (JSONObject?) -> Unit>()
    private val lock = Any()

    companion object {
        /** 请求超时调度器（daemon，进程内共享）；到期只移除对应 pending 并回调 null。 */
        private val TIMEOUTS: java.util.concurrent.ScheduledExecutorService =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "acp-timeout").apply { isDaemon = true }
            }
    }
    /** 解析与派发从读线程挪到单线程队列：读循环只负责收行，图片解码/JSON 解析都不再阻塞后续 chunk。 */
    @Volatile
    private var worker: java.util.concurrent.ExecutorService? = null

    fun start(command: String): Boolean {
        stop()
        return runCatching {
            worker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r, "acp-dispatch").apply { isDaemon = true }
            }
            val pf = "${RuntimeEnv.agyRoot()}/acp_client_${System.nanoTime()}.pid"
            pidFilePath = pf
            // 仅记录本次 client 启动的精确 PID，后续 stop() 只杀该 PID 及其后代，绝不宽匹配误杀其他进程
            val wrapped = "echo \$\$ > '${pf.replace("'", "'\\''")}'; $command"
            // 走统一运行时：root 用 su，免 root 用 Shizuku（shell/root 身份），并合并 stderr。
            val p = RuntimeEnv.exec(wrapped, merge = true)
            proc = p
            out = BufferedWriter(OutputStreamWriter(p.outputStream, Charsets.UTF_8))
            Thread { readLoop(p) }.start()
            true
        }.getOrDefault(false)
    }

    /**
     * 进程是否仍在运行。
     *
     * 坑：ShizukuRemoteProcess.isAlive() 是拿 exitValue() != null 实现的，而远程进程**还没退出**时
     * exitValue() 会抛 IllegalArgumentException("process hasn't exited")。所以：
     *  - 抛这个异常   → 说明进程还在跑 → true
     *  - 正常返回布尔 → 以返回值（false 表示已退出）
     *  - 其他异常     → 无法判断，保守返回 false（避免卡在假活状态不回收）
     *
     * 之前这里用 runCatching 一律回落 false，语义正好反了：进程活着时被判为已死，
     * 导致 ACP 每次检查都触发重连，且空闲回收逻辑永远拿不到「活着」而直接 return。
     */
    fun alive(): Boolean {
        val p = proc ?: return false
        return try {
            p.isAlive
        } catch (e: IllegalArgumentException) {
            // "process hasn't exited" —— 进程还在
            true
        } catch (e: Exception) {
            false
        }
    }

    fun request(method: String, params: JSONObject, cb: (JSONObject?) -> Unit): Int {
        return request(method, params, 0L, cb)
    }

    /** 带超时的请求：timeoutMs > 0 时到期仍未收到响应，会移除 pending 并回调 null（#100/#110）。 */
    fun request(method: String, params: JSONObject, timeoutMs: Long, cb: (JSONObject?) -> Unit): Int {
        val id = nextId.getAndIncrement()
        synchronized(lock) { pending[id] = cb }
        if (timeoutMs > 0L) {
            runCatching {
                TIMEOUTS.schedule({
                    val timedOut = synchronized(lock) { pending.remove(id) }
                    if (timedOut != null) runCatching { timedOut(null) }
                }, timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        write(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
        return id
    }

    /**
     * 取消一个尚未返回的请求（如首响应超时提前收尾）：移除 pending 并返回 true；
     * 若响应已经到了/已被其他路径收尾则返回 false，由调用方避免重复收尾。
     */
    fun cancelPending(id: Int): Boolean = synchronized(lock) { pending.remove(id) != null }

    fun notify(method: String, params: JSONObject) {
        write(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    fun respond(id: Int, result: JSONObject) {
        write(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result))
    }

    fun stop() {
        val pf = pidFilePath
        pidFilePath = null
        val targetPid = if (!pf.isNullOrEmpty()) {
            runCatching {
                val p = RuntimeEnv.exec("cat '${pf.replace("'", "'\\''")}' 2>/dev/null; rm -f '${pf.replace("'", "'\\''")}'", merge = false)
                val txt = p.inputStream.bufferedReader().readText().trim()
                p.waitFor()
                txt.lineSequence().firstOrNull()?.trim()?.toIntOrNull() ?: -1
            }.getOrDefault(-1)
        } else {
            -1
        }
        runCatching { proc?.destroy() }
        if (targetPid > 1) {
            runCatching {
                // 精确沿 ppid 链收集 targetPid 及其后代，先 TERM，500ms 后再 KILL 补刀
                val killScript = """
                    collect_tree() {
                      local root=${'$'}1
                      local kids=${'$'}(ps -A -o pid,ppid 2>/dev/null | awk -v p="${'$'}root" '${'$'}2==p{print ${'$'}1}')
                      for k in ${'$'}kids; do
                        collect_tree "${'$'}k"
                      done
                      echo "${'$'}root"
                    }
                    TREE=${'$'}(collect_tree $targetPid)
                    for pid in ${'$'}TREE; do kill -TERM "${'$'}pid" 2>/dev/null || true; done
                    sleep 0.5
                    for pid in ${'$'}TREE; do [ -d "/proc/${'$'}pid" ] && kill -9 "${'$'}pid" 2>/dev/null || true; done
                """.trimIndent()
                RuntimeEnv.exec(killScript, merge = true).waitFor()
            }
        }
        proc = null
        out = null
        worker?.let { runCatching { it.shutdownNow() } }
        worker = null
        // #110 连接关闭时把在途请求全部以 null 收尾，避免调用方（session/prompt 等）永远挂起
        val leftovers = synchronized(lock) {
            val list = pending.values.toList()
            pending.clear()
            list
        }
        leftovers.forEach { cb -> runCatching { cb(null) } }
    }

    private fun write(obj: JSONObject) {
        val w = out ?: return
        runCatching {
            synchronized(lock) {
                w.write(obj.toString())
                w.write("\n")
                w.flush()
            }
        }
    }

    private fun readLoop(p: Process) {
        val w = worker
        runCatching {
            BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).use { br ->
                val batch = ArrayList<String>(32)
                var raw: String? = br.readLine()
                while (raw != null) {
                    val s = raw.trim()
                    if (s.startsWith("{")) batch.add(s)
                    // #18 攒批派发：读缓冲里已有的行一次性收进来（不阻塞），最多 64 行一批，
                    //     原来每个 chunk 一个 worker 任务 + 一次 JSONObject 解析的调度开销。
                    while (batch.size < 64 && br.ready()) {
                        val next = br.readLine() ?: break
                        raw = next
                        val t = next.trim()
                        if (t.startsWith("{")) batch.add(t)
                    }
                    if (batch.isNotEmpty()) {
                        val chunk = ArrayList(batch)
                        batch.clear()
                        if (w == null) {
                            chunk.forEach { dispatchLine(it) }
                        } else {
                            runCatching { w.execute { chunk.forEach { dispatchLine(it) } } }
                        }
                    }
                    raw = br.readLine()
                }
            }
        }
        if (w == null) onExit("agy acp 已退出") else runCatching { w.execute { onExit("agy acp 已退出") } }
    }

    private fun dispatchLine(s: String) {
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return
        val id = o.optInt("id", -1)
        if (id >= 0 && (o.has("result") || o.has("error"))) {
            val cb = synchronized(lock) { pending.remove(id) }
            cb?.invoke(o)
        } else {
            onServer(o)
        }
    }
}
