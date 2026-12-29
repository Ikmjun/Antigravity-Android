package com.agyapp.client

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 本机回环 MCP 服务（POST /mcp，JSON-RPC 2.0）：
 *  - render_cards：传卡片 JSON，校验通过后追加到当前回复末尾；
 *  - run_command / read_file / write_file / fetch_url / read_image：把 agyapp 自带工具暴露给 CLI。
 *    其中写类工具（run_command / write_file）执行前会走应用内 PermissionBottomSheet 审批。
 */
/** 纯函数：校验本机 MCP 请求携带的 token（空 expected 一律拒绝）。 */
internal fun mcpTokenOk(headerValue: String?, expected: String): Boolean =
    headerValue != null && expected.isNotEmpty() &&
        MessageDigest.isEqual(headerValue.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))

internal object LocalMcpServer {
    private const val TAG = "agy-mcp"
    private const val SERVER_NAME = "agyapp-cards"
    private const val TOOL_NAME = "render_cards"
    const val TOKEN_HEADER = "X-Agy-Token"
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile var port: Int = 0
        private set

    /** 进程级随机 token：本机回环 MCP 的所有请求都必须带 X-Agy-Token。 */
    @Volatile var token: String = ""
        private set

    private val planToken by lazy { newToken() }

    fun planServerConfig(port: Int): JSONObject = selfServerConfig(port, planToken)
        .put("name", "agy_plan")
        .put("url", "http://127.0.0.1:$port/plan")

    private fun newToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 由 PromptDispatcher 设置：参数是校验通过的卡片 JSON 原文。 */
    @Volatile var onCardsAccepted: ((String) -> Unit)? = null

    /** 暴露给 CLI 的 app 工具（与 OPENAI_TOOLS_JSON 定义一致）。 */
    val APP_TOOL_NAMES: List<String> = listOf("run_command", "read_file", "write_file", "fetch_url", "read_image")

    /** 暴露给 CLI 的手机能力工具（无障碍 UI 树 / 截图 / 点击 / 滑动 / 输入 / 剪贴板）。 */
    val PHONE_TOOL_NAMES: List<String> = listOf(
        "phone_ui_tree", "phone_screenshot", "phone_tap", "phone_swipe", "phone_input_text",
        "phone_clipboard_get", "phone_clipboard_set",
    )

    /** 需要用户确认的写类工具（单一来源）。 */
    val WRITE_TOOLS: Set<String> = setOf(
        "run_command", "write_file", "edit_file", "terminal_job",
        "phone_tap", "phone_swipe", "phone_input_text", "phone_clipboard_set",
    )

    fun requiresApproval(toolName: String): Boolean = toolName in WRITE_TOOLS

    /** 测试用审批钩子；非空时绕过 Compose/Handler，直接返回是否允许。 */
    @Volatile internal var approvalHook: ((String, String) -> Boolean)? = null

    private val approvalSeq = AtomicInteger(1000)

    /** ACP session/new 里注册本机 MCP 服务器的参数结构（带上 token 请求头）。 */
    fun selfServerConfig(port: Int, tokenValue: String = token): JSONObject = JSONObject()
        .put("name", "agyapp-cards")
        .put("url", "http://127.0.0.1:$port/mcp")
        .put("type", "http")
        .apply {
            if (tokenValue.isNotEmpty()) {
                put(
                    "headers",
                    JSONArray().put(JSONObject().put("name", TOKEN_HEADER).put("value", tokenValue)),
                )
            }
        }

    private fun approvalDetail(toolName: String, args: JSONObject): String = when (toolName) {
        "run_command" -> args.optString("cmd").ifBlank { "(空命令)" }
        "write_file" -> {
            val path = args.optString("path").ifBlank { "(未指定路径)" }
            val content = args.optString("content")
            "$path（${content.length} 字）\n$content"
        }
        "edit_file" -> {
            val path = args.optString("path").ifBlank { "(未指定路径)" }
            val old = args.optString("old_text")
            "$path（替换 ${old.length} 字）\n$old"
        }
        "terminal_job" -> {
            val action = args.optString("action").ifBlank { "(空操作)" }
            val cmd = args.optString("cmd")
            val id = args.optString("id")
            listOf(action, cmd, id).filter { it.isNotBlank() }.joinToString(" ")
        }
        "phone_tap" -> "点击 (${args.optString("x")}, ${args.optString("y")})"
        "phone_swipe" -> "滑动 (${args.optString("x1")}, ${args.optString("y1")}) → (${args.optString("x2")}, ${args.optString("y2")})"
        "phone_input_text" -> "输入文本：${args.optString("text").take(200)}"
        "phone_clipboard_set" -> "写入剪贴板：${args.optString("text").take(200)}"
        else -> args.toString().take(300)
    }

    /** 弹应用内审批（与 ACP 的 session/request_permission 共用 PermissionBottomSheet 与 ToolPolicyStore）。 */
    private fun requestToolApproval(toolName: String, args: JSONObject): Boolean =
        requestToolApproval(toolName, args, null, null)

    /** 可复用的工具审批入口：MCP 回环工具与 OpenAI 兼容主循环共用同一套权限条 / ToolPolicyStore。 */
    internal fun requestToolApproval(
        toolName: String,
        args: JSONObject,
        agy: AgySession?,
        target: Session?,
    ): Boolean {
        val detail = approvalDetail(toolName, args)
        approvalHook?.let { return it(toolName, detail) }
        val app = AppCtx.get() as? AgyApp ?: return false
        val session = agy ?: app.session
        val policy = runCatching { ToolPolicyStore.get(app) }.getOrNull() ?: return false
        if (policy.isDisabled(toolName)) return false
        val effPerm = runCatching { session.effectivePermission(target) }.getOrDefault("request-review")
        if (effPerm == "strict") return false
        if (effPerm == "always-proceed" || policy.isAutoAllowed(toolName)) return true
        val latch = CountDownLatch(1)
        val verdict = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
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
        val show = object : Runnable {
            override fun run() {
                if (finished.get()) return
                if (session.pendingPerm == null) {
                    session.updatePendingPerm(req)
                } else {
                    main.postDelayed(this, 150L)
                }
            }
        }
        main.post(show)
        val decided = runCatching { latch.await(120, TimeUnit.SECONDS) }.getOrDefault(false)
        finished.set(true)
        if (!decided) {
            main.post { if (session.pendingPerm?.requestId == req.requestId) session.updatePendingPerm(null) }
            return false
        }
        return verdict.get()
    }

    /** 纯函数：主循环里需要审批的危险工具（与 WRITE_TOOLS 同一张表）。 */
    internal fun toolNeedsApproval(name: String): Boolean = name in WRITE_TOOLS

    /** 纯函数：当前会话权限不是「完全权限」时，危险工具才需要走审批。 */
    internal fun shouldApproveTool(sessionPermission: String?, toolName: String): Boolean =
        toolNeedsApproval(toolName) && sessionPermission != "always-proceed"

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

    private fun objSchema(props: JSONObject, required: List<String> = emptyList()): JSONObject {
        val o = JSONObject().put("type", "object").put("properties", props)
        if (required.isNotEmpty()) {
            val req = JSONArray()
            required.forEach { req.put(it) }
            o.put("required", req)
        }
        return o
    }

    private fun phoneToolsArray(): JSONArray {
        val arr = JSONArray()
        arr.put(
            JSONObject().put("name", "phone_ui_tree")
                .put("description", "读取当前屏幕的无障碍 UI 树摘要（节点文本、描述与坐标）。只读，不需要审批。")
                .put("inputSchema", objSchema(JSONObject())),
        )
        arr.put(
            JSONObject().put("name", "phone_screenshot")
                .put("description", "截取当前屏幕，返回 PNG 图片内容块。只读，不需要审批。")
                .put("inputSchema", objSchema(JSONObject())),
        )
        arr.put(
            JSONObject().put("name", "phone_tap")
                .put("description", "点击屏幕坐标 (x, y)（像素）。写操作，需要用户确认。")
                .put(
                    "inputSchema",
                    objSchema(
                        JSONObject()
                            .put("x", JSONObject().put("type", "number").put("description", "屏幕 x 像素"))
                            .put("y", JSONObject().put("type", "number").put("description", "屏幕 y 像素")),
                        listOf("x", "y"),
                    ),
                ),
        )
        arr.put(
            JSONObject().put("name", "phone_swipe")
                .put("description", "从 (x1, y1) 滑动到 (x2, y2)，可指定时长毫秒。写操作，需要用户确认。")
                .put(
                    "inputSchema",
                    objSchema(
                        JSONObject()
                            .put("x1", JSONObject().put("type", "number"))
                            .put("y1", JSONObject().put("type", "number"))
                            .put("x2", JSONObject().put("type", "number"))
                            .put("y2", JSONObject().put("type", "number"))
                            .put("durationMs", JSONObject().put("type", "integer").put("description", "滑动时长毫秒，默认 300")),
                        listOf("x1", "y1", "x2", "y2"),
                    ),
                ),
        )
        arr.put(
            JSONObject().put("name", "phone_input_text")
                .put("description", "向当前焦点输入框输入文本。写操作，需要用户确认。")
                .put(
                    "inputSchema",
                    objSchema(
                        JSONObject().put("text", JSONObject().put("type", "string").put("description", "要输入的文本")),
                        listOf("text"),
                    ),
                ),
        )
        arr.put(
            JSONObject().put("name", "phone_clipboard_get")
                .put("description", "读取系统剪贴板当前文本。只读，不需要审批。")
                .put("inputSchema", objSchema(JSONObject())),
        )
        arr.put(
            JSONObject().put("name", "phone_clipboard_set")
                .put("description", "把文本写入系统剪贴板。写操作，需要用户确认。")
                .put(
                    "inputSchema",
                    objSchema(
                        JSONObject().put("text", JSONObject().put("type", "string").put("description", "写入剪贴板的文本")),
                        listOf("text"),
                    ),
                ),
        )
        return arr
    }

    /** 把 uiautomator dump 的 XML 摘要成「类名 text=… desc=… bounds」行（纯函数，可单测）。 */
    internal fun summarizeUiXml(xml: String): String {
        val tagRe = Regex("<node[^>]*>")
        fun attr(tag: String, name: String): String =
            Regex("\\b$name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty()
        val lines = ArrayList<String>()
        for (m in tagRe.findAll(xml)) {
            val tag = m.value
            val text = attr(tag, "text")
            val desc = attr(tag, "content-desc")
            if (text.isBlank() && desc.isBlank()) continue
            val cls = attr(tag, "class").substringAfterLast('.')
            val bounds = attr(tag, "bounds")
            val parts = ArrayList<String>()
            parts.add(cls.ifBlank { "node" })
            if (text.isNotBlank()) parts.add("text=\"$text\"")
            if (desc.isNotBlank()) parts.add("desc=\"$desc\"")
            if (bounds.isNotBlank()) parts.add(bounds)
            lines.add(parts.joinToString(" "))
            if (lines.size >= 120) break
        }
        return if (lines.isEmpty()) "(UI 树中没有带文本的节点)" else lines.joinToString("\n")
    }

    private fun phoneUiTree(): JSONObject {
        val a11y = runCatching { AgyAccessibilityService.instance?.captureUiText().orEmpty() }.getOrDefault("")
        if (a11y.isNotBlank()) {
            val blocked = a11y == "[SECURITY_BLOCKED]"
            return toolResult(if (blocked) a11y else a11y.take(8000), blocked)
        }
        val dir = File("/data/local/tmp/eta").apply { mkdirs() }
        val tmp = runCatching { File.createTempFile("agy_mcp_ui_", ".xml", dir) }.getOrNull()
            ?: return toolResult("无法创建临时文件", true)
        runCatching { tmp.delete() }
        val tmpPath = tmp.absolutePath
        val out = runSuDirect(
            "uiautomator dump ${shq(tmpPath)} >/dev/null 2>&1; cat ${shq(tmpPath)} 2>/dev/null; rm -f ${shq(tmpPath)}",
            20L,
        )
        runCatching { tmp.delete() }
        if (out.isBlank()) return toolResult("无法获取 UI 树：无障碍服务未开启且 uiautomator dump 失败", true)
        return toolResult(summarizeUiXml(out).take(8000), false)
    }

    private fun phoneScreenshot(): JSONObject {
        val dir = File("/data/local/tmp/eta").apply { mkdirs() }
        val tmp = runCatching { File.createTempFile("agy_mcp_shot_", ".png", dir) }.getOrNull()
            ?: return toolResult("无法创建临时文件", true)
        runCatching { tmp.delete() }
        val path = tmp.absolutePath
        val out = runSuDirect("screencap -p ${shq(path)} 2>&1", 15L)
        val f = File(path)
        val bytes = if (f.isFile) runCatching { f.readBytes() }.getOrNull() else null
        runCatching { f.delete() }
        if (bytes == null || bytes.isEmpty()) {
            return toolResult("截图失败：${out.trim().take(200).ifBlank { "未生成文件" }}", true)
        }
        val content = JSONArray()
        content.put(
            JSONObject().put("type", "image")
                .put("data", encodeBase64NoWrap(bytes))
                .put("mimeType", "image/png"),
        )
        return JSONObject().put("content", content).put("isError", false)
    }

    private fun phoneInputText(text: String): JSONObject {
        if (text.any { it.isISOControl() }) return toolResult("文本包含控制字符，拒绝输入", true)
        val svc = AgyAccessibilityService.instance
        if (svc != null) {
            val found = runCatching { svc.findNode("", "edit", false) }.getOrDefault("NOT_FOUND")
            if (found.startsWith("FOUND")) {
                val id = found.split(" ").getOrNull(1)?.toIntOrNull()
                if (id != null) {
                    val r = runCatching { svc.setNodeText(id, text) }.getOrDefault("FAIL")
                    if (r == "SET_TEXT_OK") return toolResult("已输入文本", false)
                    if (r == "[SECURITY_BLOCKED]") return toolResult(r, true)
                }
            }
        }
        val escaped = text.replace("%", "%s").replace(" ", "%s")
        val out = runSuDirect("input text ${shq(escaped)} 2>&1", 10L)
        val failed = out.contains("Exception") || out.contains("Error") || out.contains("error")
        return toolResult(if (out.isBlank()) "已输入文本" else out.trim().take(200), failed)
    }

    private fun clipboardGet(): JSONObject {
        val ctx = AppCtx.get() ?: return toolResult("应用上下文不可用", true)
        val latch = CountDownLatch(1)
        var text = ""
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
            }
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        return toolResult(text, false)
    }

    private fun clipboardSet(text: String): JSONObject {
        val ctx = AppCtx.get() ?: return toolResult("应用上下文不可用", true)
        val latch = CountDownLatch(1)
        var ok = false
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("agy-mcp", text))
                ok = true
            }
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        return toolResult(if (ok) "已写入剪贴板" else "写入剪贴板失败", !ok)
    }

    private fun runPhoneTool(name: String, args: JSONObject): JSONObject = when (name) {
        "phone_ui_tree" -> phoneUiTree()
        "phone_screenshot" -> phoneScreenshot()
        "phone_tap" -> {
            val x = args.opt("x")?.toString()?.toFloatOrNull()
            val y = args.opt("y")?.toString()?.toFloatOrNull()
            if (x == null || y == null || !x.isFinite() || !y.isFinite() || x !in 0f..4096f || y !in 0f..4096f) {
                toolResult("坐标参数缺失或超出范围（0..4096）", true)
            } else {
                val xi = x.toInt()
                val yi = y.toInt()
                val out = runSuDirect("input tap $xi $yi 2>&1", 10L)
                val failed = out.contains("Error") || out.contains("Exception") || out.contains("error")
                toolResult(if (out.isBlank()) "已点击 ($xi, $yi)" else out.trim().take(200), failed)
            }
        }
        "phone_swipe" -> {
            val x1 = args.opt("x1")?.toString()?.toFloatOrNull()
            val y1 = args.opt("y1")?.toString()?.toFloatOrNull()
            val x2 = args.opt("x2")?.toString()?.toFloatOrNull()
            val y2 = args.opt("y2")?.toString()?.toFloatOrNull()
            val arr = listOf(x1, y1, x2, y2)
            if (arr.any { it == null || !it.isFinite() || it !in 0f..4096f }) {
                toolResult("坐标参数缺失或超出范围（0..4096）", true)
            } else {
                val dur = args.optInt("durationMs", 300).coerceIn(50, 3000)
                val out = runSuDirect("input swipe ${x1!!.toInt()} ${y1!!.toInt()} ${x2!!.toInt()} ${y2!!.toInt()} $dur 2>&1", 10L)
                val failed = out.contains("Error") || out.contains("Exception") || out.contains("error")
                toolResult(if (out.isBlank()) "已滑动" else out.trim().take(200), failed)
            }
        }
        "phone_input_text" -> {
            val text = args.optString("text")
            if (text.isEmpty()) toolResult("缺少 text 参数", true) else phoneInputText(text)
        }
        "phone_clipboard_get" -> clipboardGet()
        "phone_clipboard_set" -> clipboardSet(args.optString("text"))
        else -> toolResult("未知手机工具：$name", true)
    }

    @Volatile private var connPool: ExecutorService? = null

    @Synchronized
    fun ensureStarted(): Int {
        if (port > 0) return port
        runCatching {
            val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            token = newToken()
            port = ss.localPort
            val pool = Executors.newFixedThreadPool(4) { r ->
                Thread(r, "agy-mcp-conn").apply { isDaemon = true }
            }
            connPool = pool
            Thread({
                while (!ss.isClosed) {
                    val sock = runCatching { ss.accept() }.getOrNull() ?: break
                    runCatching { pool.execute { runCatching { sock.use { handle(it) } } } }
                        .onFailure { runCatching { sock.close() } }
                }
            }, "agy-mcp").apply { isDaemon = true }.start()
        }.onFailure {
            port = 0
            token = ""
            runCatching { connPool?.shutdownNow() }
            connPool = null
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
        return port
    }

    private class HeaderTooLarge : Exception()

    private fun handle(sock: Socket) {
        sock.soTimeout = 15000
        val ins = sock.getInputStream()
        val out = sock.getOutputStream()
        val headerText = try {
            readHeaders(ins)
        } catch (e: HeaderTooLarge) {
            respond(out, 431, "{\"error\":\"header too large\"}")
            return
        } ?: return
        val headerLines = headerText.split("\r\n")
        val reqLine = headerLines.firstOrNull().orEmpty()
        val reqParts = reqLine.split(" ")
        if (reqParts.size < 2) {
            respond(out, 400, "{\"error\":\"bad request\"}")
            return
        }
        val method = reqParts[0].uppercase()
        val target = reqParts[1]
        val path = target.substringBefore('?')
        val planOnly = path == "/plan"
        if (!planOnly && path != "/mcp") {
            respond(out, 404, "{\"error\":\"not found\"}")
            return
        }
        if (method != "POST") {
            respond(out, 405, "{\"error\":\"method not allowed\"}")
            return
        }
        var contentLen = 0
        var tokenHeader: String? = null
        var duplicateToken = false
        for (line in headerLines.drop(1)) {
            val c = line.indexOf(':')
            if (c > 0) {
                val key = line.substring(0, c).trim()
                val value = line.substring(c + 1).trim()
                if (key.equals("content-length", true)) {
                    val cl = value.toIntOrNull()
                    if (cl == null || cl < 0) {
                        respond(out, 400, "{\"error\":\"bad content-length\"}")
                        return
                    }
                    if (cl > MAX_BODY_BYTES) {
                        respond(out, 413, "{\"error\":\"payload too large\"}")
                        return
                    }
                    contentLen = cl
                } else if (key.equals(TOKEN_HEADER, true)) {
                    if (tokenHeader != null) duplicateToken = true else tokenHeader = value
                }
            }
        }
        if (duplicateToken || !mcpTokenOk(tokenHeader, if (planOnly) planToken else token)) {
            respond(out, 403, "{\"error\":\"forbidden\"}")
            return
        }
        val body = if (contentLen > 0) String(readExact(ins, contentLen), Charsets.UTF_8) else ""
        val resp = runCatching { handleRpc(body, planOnly) }.getOrNull()
        if (resp == null) {
            respond(out, 202, "")
        } else {
            respond(out, 200, resp)
        }
    }

    private fun handleRpc(body: String, planOnly: Boolean): String? {
        val req = runCatching { JSONObject(body) }.getOrNull()
            ?: return JSONObject().put("jsonrpc", "2.0").put("id", JSONObject.NULL)
                .put("error", JSONObject().put("code", -32700).put("message", "parse error")).toString()
        val id = req.opt("id")
        val method = req.optString("method")
        // 通知（无 id）：不回 body
        if (id == null || id == JSONObject.NULL) return null
        val params = req.optJSONObject("params") ?: JSONObject()
        if (planOnly && method == "tools/list") {
            val tool = JSONObject("""{
                "name":"update_plan","description":"Update the live task checklist. Send the full plan on each change.",
                "annotations":{"readOnlyHint":true,"openWorldHint":false},
                "inputSchema":{"type":"object","required":["plan"],"properties":{
                    "explanation":{"type":"string"},
                    "plan":{"type":"array","minItems":1,"items":{"type":"object","required":["step","status"],
                        "properties":{"step":{"type":"string"},"status":{"type":"string","enum":["pending","in_progress","completed"]}}}}
                }}
            }""")
            return result(id, JSONObject().put("tools", JSONArray().put(tool)))
        }
        if (planOnly && method == "tools/call") {
            // The ACP tool_call carries the arguments and identifies the owning session.
            val valid = params.optString("name") == "update_plan" &&
                parseTaskPlan("update_plan", params.optJSONObject("arguments")) != null
            return result(id, toolResult(if (valid) "任务清单已更新" else "需要有效的 update_plan 参数", !valid))
        }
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
                val phoneTools = phoneToolsArray()
                for (i in 0 until phoneTools.length()) tools.put(phoneTools.opt(i))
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
                } else if (name in PHONE_TOOL_NAMES) {
                    if (requiresApproval(name) && !requestToolApproval(name, args)) {
                        result(id, toolResult("用户拒绝了该操作，或等待确认超时。", true))
                    } else {
                        result(id, runPhoneTool(name, args))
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
        val reason = when (code) {
            200 -> "OK"
            202 -> "Accepted"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            413 -> "Payload Too Large"
            431 -> "Request Header Fields Too Large"
            500 -> "Internal Server Error"
            else -> "Error"
        }
        val head = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(bytes)
            out.flush()
        }
    }

    private fun readHeaders(ins: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var state = 0
        while (buf.size() <= 32768) {
            val b = ins.read()
            if (b < 0) return null
            buf.write(b)
            state = when (state) {
                0 -> if (b == 13) 1 else 0
                1 -> if (b == 10) 2 else if (b == 13) 1 else 0
                2 -> if (b == 13) 3 else 0
                3 -> if (b == 10) 4 else if (b == 13) 1 else 0
                else -> 0
            }
            if (state == 4) {
                val a = buf.toByteArray()
                return String(a, 0, a.size - 4, Charsets.UTF_8)
            }
        }
        throw HeaderTooLarge()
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
