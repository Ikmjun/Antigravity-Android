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

    private fun post(body: String): Pair<Int, String> {
        val c = URL("http://127.0.0.1:$port/mcp").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.connectTimeout = 3000
        c.readTimeout = 3000
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        return code to text
    }

    @Test fun initialize_returnsServerInfo() {
        val (code, body) = post("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        assertEquals(200, code)
        val j = JSONObject(body)
        assertEquals("agyapp-cards", j.getJSONObject("result").getJSONObject("serverInfo").getString("name"))
    }

    @Test fun toolsList_containsRenderCards() {
        val (_, body) = post("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val tools = JSONObject(body).getJSONObject("result").getJSONArray("tools")
        assertEquals(1, tools.length())
        assertEquals("render_cards", tools.getJSONObject(0).getString("name"))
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
}
