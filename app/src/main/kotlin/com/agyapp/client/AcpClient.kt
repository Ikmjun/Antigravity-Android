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

    /** ShizukuRemoteProcess.isAlive() 在进程未退出时会抛 IllegalArgumentException（其 exitValue 实现所致），这里兜住。 */
    fun alive(): Boolean = runCatching { proc?.isAlive == true }.getOrDefault(false)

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
