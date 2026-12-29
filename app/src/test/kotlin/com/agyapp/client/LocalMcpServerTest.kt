package com.agyapp.client

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class LocalMcpServerTest {
    private var port = 0

    @Before fun setUp() { port = LocalMcpServer.ensureStarted() }
    @After fun tearDown() { LocalMcpServer.onCardsAccepted = null }

    private fun postWithToken(body: String, token: String?, path: String = "mcp"): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port/$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        if (token != null) c.setRequestProperty(LocalMcpServer.TOKEN_HEADER, token)
        c.connectTimeout = 3000
        c.readTimeout = 3000
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        return code to text
    }

    private fun post(body: String): Pair<Int, String> = postWithToken(body, LocalMcpServer.token)

    @Test fun planEndpointIsIsolated() {
        val cfg = LocalMcpServer.planServerConfig(port)
        val key = cfg.getJSONArray("headers").getJSONObject(0).getString("value")
        val list = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
        assertEquals(403, postWithToken(list, key).first)
        val tools = JSONObject(postWithToken(list, key, "plan").second).getJSONObject("result").getJSONArray("tools")
        assertEquals(1, tools.length())
        assertEquals("update_plan", tools.getJSONObject(0).getString("name"))
        fun call(name: String): Boolean {
            val body = """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"$name","arguments":{"plan":[{"step":"test","status":"pending"}]}}}"""
            return JSONObject(postWithToken(body, key, "plan").second).getJSONObject("result").getBoolean("isError")
        }
        assertTrue(call("read_file"))
        assertFalse(call("update_plan"))
    }

    @Test fun requestWithoutToken_returns403() {
        val (code, body) = postWithToken(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""",
            null,
        )
        assertEquals(403, code)
        assertTrue(body.contains("forbidden"))
    }

    @Test fun requestWithWrongToken_returns403() {
        val (code, _) = postWithToken(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""",
            "wrong-token",
        )
        assertEquals(403, code)
    }

    @Test fun mcpTokenOk_matchesOnlyExactNonEmpty() {
        assertTrue(mcpTokenOk("abc123", "abc123"))
        assertFalse(mcpTokenOk("abc124", "abc123"))
        assertFalse(mcpTokenOk("", "abc123"))
        assertFalse(mcpTokenOk(null, "abc123"))
        assertFalse(mcpTokenOk("abc123", ""))
    }

    @Test fun selfServerConfig_carriesTokenHeader() {
        val cfg = LocalMcpServer.selfServerConfig(12345)
        val headers = cfg.getJSONArray("headers")
        assertEquals(1, headers.length())
        assertEquals(LocalMcpServer.TOKEN_HEADER, headers.getJSONObject(0).getString("name"))
        assertEquals(LocalMcpServer.token, headers.getJSONObject(0).getString("value"))
        assertTrue(LocalMcpServer.token.length >= 16)
    }

    @Test fun mainLoopDangerousTools_needApprovalUnlessFullPermission() {
        for (n in listOf("run_command", "write_file", "edit_file", "terminal_job")) {
            assertTrue(LocalMcpServer.toolNeedsApproval(n))
            assertTrue(LocalMcpServer.shouldApproveTool("request-review", n))
            assertTrue(LocalMcpServer.shouldApproveTool("strict", n))
            assertFalse(LocalMcpServer.shouldApproveTool("always-proceed", n))
        }
        for (n in listOf("read_file", "fetch_url", "read_image", "web_search", "grep_files", "glob_files", "list_directory")) {
            assertFalse(LocalMcpServer.toolNeedsApproval(n))
            assertFalse(LocalMcpServer.shouldApproveTool("request-review", n))
        }
    }

    @Test fun initialize_returnsServerInfo() {
        val (code, body) = post("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        assertEquals(200, code)
        val j = JSONObject(body)
        assertEquals("agyapp-cards", j.getJSONObject("result").getJSONObject("serverInfo").getString("name"))
    }

    @Test fun toolsList_containsRenderCardsAndAppTools() {
        val (_, body) = post("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val tools = JSONObject(body).getJSONObject("result").getJSONArray("tools")
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }
        assertEquals(6 + LocalMcpServer.PHONE_TOOL_NAMES.size, tools.length())
        assertTrue(names.contains("render_cards"))
        for (n in listOf("run_command", "read_file", "write_file", "fetch_url", "read_image")) {
            assertTrue("缺少工具 $n", names.contains(n))
        }
        for (n in LocalMcpServer.PHONE_TOOL_NAMES) {
            assertTrue("缺少手机工具 $n", names.contains(n))
        }
        val tap = (0 until tools.length()).map { tools.getJSONObject(it) }
            .first { it.getString("name") == "phone_tap" }
        assertEquals("object", tap.getJSONObject("inputSchema").getString("type"))
        val fetch = (0 until tools.length()).map { tools.getJSONObject(it) }
            .first { it.getString("name") == "fetch_url" }
        assertEquals("object", fetch.getJSONObject("inputSchema").getString("type"))
    }

    @Test fun toolApprovalPolicy_onlyWriteToolsRequireApproval() {
        assertTrue(LocalMcpServer.requiresApproval("run_command"))
        assertTrue(LocalMcpServer.requiresApproval("write_file"))
        assertFalse(LocalMcpServer.requiresApproval("read_file"))
        assertFalse(LocalMcpServer.requiresApproval("fetch_url"))
        assertFalse(LocalMcpServer.requiresApproval("read_image"))
        assertTrue(LocalMcpServer.requiresApproval("phone_tap"))
        assertTrue(LocalMcpServer.requiresApproval("phone_swipe"))
        assertTrue(LocalMcpServer.requiresApproval("phone_input_text"))
        assertTrue(LocalMcpServer.requiresApproval("phone_clipboard_set"))
        assertFalse(LocalMcpServer.requiresApproval("phone_ui_tree"))
        assertFalse(LocalMcpServer.requiresApproval("phone_screenshot"))
        assertFalse(LocalMcpServer.requiresApproval("phone_clipboard_get"))
    }

    @Test fun toolsCall_writeToolDeniedByApproval_returnsError() {
        LocalMcpServer.approvalHook = { _, _ -> false }
        try {
            val args = JSONObject().put("cmd", "echo hi")
            val req = JSONObject().put("jsonrpc", "2.0").put("id", 5).put("method", "tools/call")
                .put("params", JSONObject().put("name", "run_command").put("arguments", args))
            val (_, body) = post(req.toString())
            val result = JSONObject(body).getJSONObject("result")
            assertTrue(result.getBoolean("isError"))
            assertTrue(result.getJSONArray("content").getJSONObject(0).getString("text").contains("拒绝"))
        } finally {
            LocalMcpServer.approvalHook = null
        }
    }

    @Test fun toolsCall_readImage_returnsImageContent() {
        val f = java.io.File.createTempFile("agy-mcp-test", ".png")
        f.writeBytes(byteArrayOf(1, 2, 3, 4))
        try {
            val args = JSONObject().put("path", f.absolutePath)
            val req = JSONObject().put("jsonrpc", "2.0").put("id", 6).put("method", "tools/call")
                .put("params", JSONObject().put("name", "read_image").put("arguments", args))
            val (_, body) = post(req.toString())
            val result = JSONObject(body).getJSONObject("result")
            assertFalse(result.getBoolean("isError"))
            val content = result.getJSONArray("content")
            assertEquals("image", content.getJSONObject(1).getString("type"))
            assertEquals("image/png", content.getJSONObject(1).getString("mimeType"))
            assertTrue(content.getJSONObject(1).getString("data").isNotEmpty())
        } finally {
            f.delete()
        }
    }

    @Test fun selfServerConfig_isHttpLoopbackEntry() {
        val cfg = LocalMcpServer.selfServerConfig(12345)
        assertEquals("agyapp-cards", cfg.getString("name"))
        assertEquals("http", cfg.getString("type"))
        assertEquals("http://127.0.0.1:12345/mcp", cfg.getString("url"))
    }

    @Test fun toolsCall_validJson_callsBackAndSucceeds() {
        var got: String? = null
        LocalMcpServer.onCardsAccepted = { got = it }
        val args = JSONObject().put("json", """{"type":"statistic","title":"T","data":{"items":[]}}""")
        val req = JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call")
            .put("params", JSONObject().put("name", "render_cards").put("arguments", args))
        val (_, body) = post(req.toString())
        val result = JSONObject(body).getJSONObject("result")
        assertFalse(result.getBoolean("isError"))
        assertTrue(result.getJSONArray("content").getJSONObject(0).getString("text").contains("已渲染"))
        assertTrue(got != null && got!!.contains("statistic"))
    }

    @Test fun toolsCall_badJson_returnsErrorText() {
        val args = JSONObject().put("json", "{not json")
        val req = JSONObject().put("jsonrpc", "2.0").put("id", 4).put("method", "tools/call")
            .put("params", JSONObject().put("name", "render_cards").put("arguments", args))
        val (_, body) = post(req.toString())
        val result = JSONObject(body).getJSONObject("result")
        assertTrue(result.getBoolean("isError"))
        assertTrue(result.getJSONArray("content").getJSONObject(0).getString("text").contains("校验失败"))
    }

    @Test fun notificationWithoutId_returns202() {
        val (code, body) = post("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, code)
        assertTrue(body.isEmpty())
    }

    @Test fun unknownMethod_returnsJsonRpcError() {
        val (_, body) = post("""{"jsonrpc":"2.0","id":9,"method":"nope"}""")
        assertEquals(-32601, JSONObject(body).getJSONObject("error").getInt("code"))
    }

    private fun rawRequest(method: String, path: String, body: String, token: String? = LocalMcpServer.token): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        if (method == "POST") {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
        }
        if (token != null) c.setRequestProperty(LocalMcpServer.TOKEN_HEADER, token)
        c.connectTimeout = 3000
        c.readTimeout = 3000
        if (method == "POST") c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        return code to text
    }

    @Test fun queryTokenWithoutHeader_isRejected() {
        val (code, _) = rawRequest(
            "POST",
            "/mcp?token=${LocalMcpServer.token}",
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""",
            token = null,
        )
        assertEquals(403, code)
    }

    @Test fun nonPostMethod_returns405() {
        val (code, _) = rawRequest("GET", "/mcp", "")
        assertEquals(405, code)
    }

    @Test fun unknownPath_returns404() {
        val (code, _) = rawRequest("POST", "/other", "{}")
        assertEquals(404, code)
    }

    @Test fun invalidJsonBody_returnsParseError() {
        val (code, body) = rawRequest("POST", "/mcp", "{not-json")
        assertEquals(200, code)
        assertEquals(-32700, JSONObject(body).getJSONObject("error").getInt("code"))
    }
}
