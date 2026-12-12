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
    private val nextId = AtomicInteger(1)
    private val pending = HashMap<Int, (JSONObject?) -> Unit>()
    private val lock = Any()

    fun start(command: String): Boolean {
        stop()
        return runCatching {
            // 走统一运行时：root 用 su，免 root 用 Shizuku（shell/root 身份），并合并 stderr。
            val p = RuntimeEnv.exec(command, merge = true)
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

    fun request(method: String, params: JSONObject, cb: (JSONObject?) -> Unit) {
        val id = nextId.getAndIncrement()
        synchronized(lock) { pending[id] = cb }
        write(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
    }

    fun notify(method: String, params: JSONObject) {
        write(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    fun respond(id: Int, result: JSONObject) {
        write(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result))
    }

    fun stop() {
        runCatching { proc?.destroy() }
        runCatching { RuntimeEnv.exec("pkill -f 'agy acp'", merge = true).waitFor() }
        proc = null
        out = null
        synchronized(lock) { pending.clear() }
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
        runCatching {
            BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    val s = line.trim()
                    if (!s.startsWith("{")) continue
                    val o = runCatching { JSONObject(s) }.getOrNull() ?: continue
                    val id = o.optInt("id", -1)
                    if (id >= 0 && (o.has("result") || o.has("error"))) {
                        val cb = synchronized(lock) { pending.remove(id) }
                        cb?.invoke(o)
                    } else {
                        onServer(o)
                    }
                }
            }
        }
        onExit("agy acp 已退出")
    }
}
