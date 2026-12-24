package com.agyapp.client

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 本机回环 MCP 服务（POST /mcp，JSON-RPC 2.0）：
 *  - render_cards：传卡片 JSON，校验通过后追加到当前回复末尾；
 *  - run_command / read_file / write_file / fetch_url / read_image：把 agyapp 自带工具暴露给 CLI。
 *    其中写类工具（run_command / write_file）执行前会走应用内 PermissionBottomSheet 审批。
 */
internal object LocalMcpServer {
    private const val TAG = "agy-mcp"
    private const val SERVER_NAME = "agyapp-cards"
    private const val TOOL_NAME = "render_cards"

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile var port: Int = 0
        private set

    /** 由 PromptDispatcher 设置：参数是校验通过的卡片 JSON 原文。 */
    @Volatile var onCardsAccepted: ((String) -> Unit)? = null

    /** 暴露给 CLI 的 app 工具（与 OPENAI_TOOLS_JSON 定义一致）。 */
    val APP_TOOL_NAMES: List<String> = listOf("run_command", "read_file", "write_file", "fetch_url", "read_image")

    /** 需要用户确认的写类工具。 */
    fun requiresApproval(toolName: String): Boolean = toolName == "run_command" || toolName == "write_file"

    /** 测试用审批钩子；非空时绕过 Compose/Handler，直接返回是否允许。 */
    @Volatile var approvalHook: ((String, String) -> Boolean)? = null

    private val approvalLock = Any()
    private val approvalSeq = AtomicInteger(1000)

    /** ACP session/new 里注册本机 MCP 服务器的参数结构。 */
    fun selfServerConfig(port: Int): JSONObject = JSONObject()
        .put("name", "agyapp-cards")
        .put("url", "http://127.0.0.1:$port/mcp")
        .put("type", "http")

    private fun approvalDetail(toolName: String, args: JSONObject): String = when (toolName) {
        "run_command" -> args.optString("cmd").ifBlank { "(空命令)" }
        "write_file" -> {
            val path = args.optString("path").ifBlank { "(未指定路径)" }
            val content = args.optString("content")
            "$path（${content.length} 字）\n" + content.take(300)
        }
        else -> args.toString().take(300)
    }

    /** 弹应用内审批（与 ACP 的 session/request_permission 共用 PermissionBottomSheet 与 ToolPolicyStore）。 */
    private fun requestToolApproval(toolName: String, args: JSONObject): Boolean = synchronized(approvalLock) {
        val detail = approvalDetail(toolName, args)
        approvalHook?.let { return it(toolName, detail) }
        val app = AppCtx.get() as? AgyApp ?: return false
        val session = app.session
        val policy = runCatching { ToolPolicyStore.get(app) }.getOrNull() ?: return false
        if (policy.isDisabled(toolName)) return false
        val effPerm = runCatching { session.effectivePermission() }.getOrDefault("request-review")
        if (effPerm == "strict") return false
        if (effPerm == "always-proceed" || policy.isAutoAllowed(toolName)) return true
        val latch = CountDownLatch(1)
        val verdict = AtomicBoolean(false)
        val req = PermRequest(
            requestId = -approvalSeq.incrementAndGet(),
            tool = toolName,
            title = detail,
            options = listOf("allow" to "允许", "deny" to "拒绝"),
            onDecision = { allowed ->
                verdict.set(allowed)
                latch.countDown()
            },
        )
        val main = Handler(Looper.getMainLooper())
        main.post { session.updatePendingPerm(req) }
        val decided = latch.await(120, TimeUnit.SECONDS)
        if (!decided) {
            main.post { if (session.pendingPerm?.requestId == req.requestId) session.updatePendingPerm(null) }
            return false
        }
        return verdict.get()
    }

    private fun mcpToolDef(openAiName: String): JSONObject? {
        for (i in 0 until OPENAI_TOOLS_JSON.length()) {
            val fn = OPENAI_TOOLS_JSON.optJSONObject(i)?.optJSONObject("function") ?: continue
            if (fn.optString("name") != openAiName) continue
            return JSONObject()
                .put("name", openAiName)
                .put("description", fn.optString("description"))
                .put("inputSchema", fn.optJSONObject("parameters") ?: JSONObject().put("type", "object"))
        }
        return null
    }

    private fun appToolsArray(): JSONArray {
        val arr = JSONArray()
        for (n in APP_TOOL_NAMES) mcpToolDef(n)?.let { arr.put(it) }
        return arr
    }

    @Synchronized
    fun ensureStarted(): Int {
        if (port > 0) return port
        runCatching {
            val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            port = ss.localPort
            Thread({
                while (!ss.isClosed) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    Thread({
                        runCatching { sock.use { handle(it) } }
                    }, "agy-mcp-conn").apply { isDaemon = true }.start()
                }
            }, "agy-mcp").apply { isDaemon = true }.start()
        }
        return port
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 15000
        val ins = sock.getInputStream()
        val out = sock.getOutputStream()
        val headerText = readHeaders(ins) ?: return
        var contentLen = 0
        for (line in headerText.split("\r\n").drop(1)) {
            val c = line.indexOf(':')
            if (c > 0 && line.substring(0, c).trim().equals("content-length", true)) {
                contentLen = line.substring(c + 1).trim().toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            }
        }
        val body = if (contentLen > 0) String(readExact(ins, contentLen), Charsets.UTF_8) else ""
        val resp = runCatching { handleRpc(body) }.getOrNull()
        if (resp == null) {
            respond(out, 202, "")
        } else {
            respond(out, 200, resp)
        }
    }

    private fun handleRpc(body: String): String? {
        val req = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val id = req.opt("id")
        val method = req.optString("method")
        // 通知（无 id）：不回 body
        if (id == null || id == JSONObject.NULL) return null
        val params = req.optJSONObject("params") ?: JSONObject()
        return when (method) {
            "initialize" -> result(id, JSONObject()
                .put("protocolVersion", params.optString("protocolVersion").ifBlank { "2025-06-18" })
                .put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", SERVER_NAME).put("version", "1.0")))
            "ping" -> result(id, JSONObject())
            "tools/list" -> {
                val cardTool = JSONObject()
                    .put("name", TOOL_NAME)
                    .put(
                        "description",
                        "把结构化卡片 JSON 渲染成对话里的原生卡片。" +
                            "参数 json 与 ```ui 围栏里的 JSON 完全相同（单个对象或对象数组，JSON 字符串）。" +
                            "卡片字段：type / id / title / description / data / metadata / sources / status / actions。" +
                            "可用 type：hero, statistic, comparison, timeline, prediction, chart, research, progress, warning, expandable, sources, recommendation, action, profile, ranking, feature, code, file, media, summary, bento, dashboard, evidence, proscons, decision, workflow, calendar, table, map, form。" +
                            "调用成功后卡片会直接出现在回复里：不要在正文再重复输出这段 JSON 或 HTML；json 校验失败时要按返回的错误修正后再次调用。",
                    )
                    .put(
                        "inputSchema",
                        JSONObject()
                            .put("type", "object")
                            .put(
                                "properties",
                                JSONObject().put(
                                    "json",
                                    JSONObject()
                                        .put("type", "string")
                                        .put(
                                            "description",
                                            "卡片 JSON 字符串：对象或对象数组，例如 {\"type\":\"statistic\",\"title\":\"指标\",\"data\":{\"items\":[{\"label\":\"CPU\",\"value\":\"42\",\"unit\":\"%\"}]}}",
                                        ),
                                ),
                            )
                            .put("required", JSONArray().put("json")),
                    )
                val tools = JSONArray().put(cardTool)
                val appTools = appToolsArray()
                for (i in 0 until appTools.length()) tools.put(appTools.opt(i))
                result(id, JSONObject().put("tools", tools))
            }
            "tools/call" -> {
                val name = params.optString("name")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                if (name != TOOL_NAME && name in APP_TOOL_NAMES) {
                    if (requiresApproval(name) && !requestToolApproval(name, args)) {
                        result(id, toolResult("用户拒绝了该操作，或等待确认超时。", true))
                    } else if (name == "read_image") {
                        val path = args.optString("path").trim()
                        val img = if (path.isEmpty()) null else readImageFile(path)
                        if (img == null) {
                            result(id, toolResult(executeToolDirect(name, args.toString()), true))
                        } else {
                            val content = JSONArray()
                            content.put(JSONObject().put("type", "text").put("text", "$IMAGE_TOOL_PREFIX$path"))
                            content.put(
                                JSONObject().put("type", "image")
                                    .put("data", encodeBase64NoWrap(img.first))
                                    .put("mimeType", img.second),
                            )
                            result(id, JSONObject().put("content", content).put("isError", false))
                        }
                    } else {
                        val out = executeToolDirect(name, args.toString())
                        result(id, toolResult(out, out.startsWith("未知工具") || out.startsWith("缺少 ")))
                    }
                } else if (name != TOOL_NAME) {
                    result(id, toolResult("未知工具：$name", true))
                } else {
                    val raw = args.optString("json")
                    when (val r = parseAiCards(raw)) {
                        is AiCardParseResult.Ok -> {
                            val types = r.cards.joinToString("、") { it.type }
                            val cb = onCardsAccepted
                            if (cb != null) cb(r.raw) else Log.w(TAG, "onCardsAccepted not set")
                            result(id, toolResult("已渲染 ${r.cards.size} 张卡片（$types），卡片已出现在回复里。不要在正文重复输出 JSON 或 HTML。", false))
                        }
                        is AiCardParseResult.Error -> result(id, toolResult("卡片 JSON 校验失败：${r.message}。请修正 json 参数后重新调用 render_cards。", true))
                    }
                }
            }
            else -> JSONObject().put("jsonrpc", "2.0").put("id", id)
                .put("error", JSONObject().put("code", -32601).put("message", "method not found: $method")).toString()
        }
    }

    private fun result(id: Any?, result: JSONObject): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString()

    private fun toolResult(text: String, isError: Boolean): JSONObject =
        JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("isError", isError)

    private fun respond(out: java.io.OutputStream, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code ${if (code == 200) "OK" else "Accepted"}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(bytes)
            out.flush()
        }
    }

    private fun readHeaders(ins: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = ins.read()
            if (b < 0) return null
            buf.write(b)
            val a = buf.toByteArray()
            val n = a.size
            if (n >= 4 && a[n - 4] == 13.toByte() && a[n - 3] == 10.toByte() && a[n - 2] == 13.toByte() && a[n - 1] == 10.toByte()) {
                return String(a, 0, n - 4, Charsets.UTF_8)
            }
            if (n > 32768) return null
        }
    }

    private fun readExact(ins: InputStream, n: Int): ByteArray {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = ins.read(out, off, n - off)
            if (r < 0) break
            off += r
        }
        return out
    }
}
