package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatTest {
    @Test
    fun endpoint_appendsChatCompletions() {
        assertEquals("https://api.openai.com/v1/chat/completions", openAiEndpoint("https://api.openai.com/v1"))
    }

    @Test
    fun endpoint_handlesTrailingSlash() {
        assertEquals("https://api.openai.com/v1/chat/completions", openAiEndpoint("https://api.openai.com/v1/"))
    }

    @Test
    fun endpoint_keepsExistingPath() {
        assertEquals("https://x.y/v1/chat/completions", openAiEndpoint("https://x.y/v1/chat/completions"))
    }

    @Test
    fun sse_contentDelta() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"content":"你好"}}]}""")
        assertEquals("你好", d?.content)
        assertFalse(d?.done == true)
    }

    @Test
    fun sse_reasoningContentAndReasoning() {
        val a = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":"思考"}}]}""")
        assertEquals("思考", a?.reasoning)
        val b = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning":"推理"}}]}""")
        assertEquals("推理", b?.reasoning)
    }

    @Test
    fun sse_doneAndNonDataLines() {
        assertTrue(parseOpenAiSseLine("data: [DONE]")?.done == true)
        assertNull(parseOpenAiSseLine(": keep-alive"))
        assertNull(parseOpenAiSseLine(""))
    }

    @Test
    fun sse_usageOnlyChunk() {
        val d = parseOpenAiSseLine(
            """data: {"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":34,"total_tokens":46}}""",
        )
        assertEquals(12, d?.promptTokens)
        assertEquals(34, d?.completionTokens)
        assertEquals(46, d?.totalTokens)
        assertFalse(d?.done == true)
    }

    @Test
    fun reasoningReplay_policy() {
        assertTrue(shouldReplayReasoning("deepseek-reasoner", ""))
        assertTrue(shouldReplayReasoning("deepseek-chat", "想了想"))
        assertFalse(shouldReplayReasoning("deepseek-chat", ""))
        assertFalse(shouldReplayReasoning("gpt-5", "想了想"))
        assertTrue(shouldReplayReasoning("my-Reasoner-v1", ""))
    }

    @Test
    fun responsesInclude_reasoningModels() {
        assertTrue(responsesIncludeReasoning("o1"))
        assertTrue(responsesIncludeReasoning("o3-mini"))
        assertTrue(responsesIncludeReasoning("o4-mini"))
        assertTrue(responsesIncludeReasoning("gpt-5.1"))
        assertFalse(responsesIncludeReasoning("gpt-4o"))
        assertFalse(responsesIncludeReasoning("deepseek-chat"))
    }

    @Test
    fun retryPolicies_andBackoff() {
        assertTrue(protoRetryableError(java.io.IOException("boom")))
        assertTrue(protoRetryableError(java.net.SocketTimeoutException("timeout")))
        assertFalse(protoRetryableError(IllegalStateException("nope")))
        assertFalse(protoRetryableError(java.net.MalformedURLException("bad")))
        assertTrue(protoRetryableHttp(429))
        assertTrue(protoRetryableHttp(500))
        assertTrue(protoRetryableHttp(502))
        assertTrue(protoRetryableHttp(503))
        assertTrue(protoRetryableHttp(504))
        assertFalse(protoRetryableHttp(400))
        assertFalse(protoRetryableHttp(401))
        assertFalse(protoRetryableHttp(404))
        assertEquals(1000L, protoBackoffMs(1))
        assertEquals(2000L, protoBackoffMs(2))
    }

    @Test
    fun sse_malformedDataDoesNotThrow() {
        val d = parseOpenAiSseLine("data: {not json")
        assertNull(d)
    }

    @Test
    fun sse_reasoningChunkWithNullContent_noNullLeak() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":"思考","content":null}}]}""")
        assertEquals("", d?.content)
        assertEquals("思考", d?.reasoning)
    }

    @Test
    fun sse_contentChunkWithNullReasoning_noNullLeak() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":"回答"}}]}""")
        assertEquals("回答", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_missingReasoningField() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"content":"回答"}}]}""")
        assertEquals("回答", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_bothNullDelta() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":null}}]}""")
        assertEquals("", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun sse_nullReasoningContentFallsBackToReasoning() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"delta":{"reasoning_content":null,"reasoning":"推理"}}]}""")
        assertEquals("推理", d?.reasoning)
        assertEquals("", d?.content)
    }

    @Test
    fun sse_noNullLiteralInConcatenatedStream() {
        val lines = listOf(
            """data: {"choices":[{"delta":{"reasoning_content":"想","content":null}}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":null,"content":"答"}}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":null,"content":null}}]}""",
            "data: [DONE]",
        )
        val content = StringBuilder()
        val reasoning = StringBuilder()
        for (l in lines) {
            val d = parseOpenAiSseLine(l) ?: continue
            if (d.done) break
            content.append(d.content)
            reasoning.append(d.reasoning)
        }
        assertEquals("答", content.toString())
        assertEquals("想", reasoning.toString())
    }

    @Test
    fun sse_messageFallbackWhenDeltaMissing() {
        val d = parseOpenAiSseLine("""data: {"choices":[{"message":{"content":"整段回答","reasoning_content":null}}]}""")
        assertEquals("整段回答", d?.content)
        assertEquals("", d?.reasoning)
    }

    @Test
    fun openaiTools_containsFetchUrlReadImageAndSubagent() {
        val names = (0 until OPENAI_TOOLS_JSON.length()).map {
            OPENAI_TOOLS_JSON.getJSONObject(it).getJSONObject("function").getString("name")
        }
        for (n in listOf("run_command", "read_file", "write_file", "fetch_url", "read_image", "subagent")) {
            assertTrue("缺少工具 $n", names.contains(n))
        }
    }

    @Test
    fun htmlToPlainText_stripsScriptsTagsAndDecodesEntities() {
        val html = "<html><head><style>body{color:red}</style><script>alert(1)</script></head>" +
            "<body><h1>标题</h1><p>你好 &amp; 世界&nbsp;!</p><!-- hidden --><div>第二行</div></body></html>"
        val text = htmlToPlainText(html)
        assertFalse(text.contains("alert"))
        assertFalse(text.contains("color:red"))
        assertFalse(text.contains("<"))
        assertFalse(text.contains("hidden"))
        assertTrue(text.contains("标题"))
        assertTrue(text.contains("你好 & 世界"))
        assertTrue(text.contains("第二行"))
    }

    @Test
    fun fetchUrlText_readsLocalHttpAndTruncates() {
        val ss = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val body = "<html><body><p>" + "A".repeat(120) + "</p></body></html>"
        val t = Thread {
            runCatching {
                ss.accept().use { sock ->
                    sock.soTimeout = 3000
                    val ins = sock.getInputStream()
                    val buf = StringBuilder()
                    while (!buf.contains("\r\n\r\n")) {
                        val b = ins.read()
                        if (b < 0) break
                        buf.append(b.toChar())
                    }
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().write(resp.toByteArray())
                    sock.getOutputStream().write(bytes)
                    sock.getOutputStream().flush()
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val text = fetchUrlText("http://127.0.0.1:${ss.localPort}/page", maxChars = 30)
            assertFalse(text.contains("<p>"))
            assertTrue(text.startsWith("A".repeat(30)))
            assertTrue(text.contains("offset=30"))
            t.join(2000)
        } finally {
            runCatching { ss.close() }
        }
    }

    @Test
    fun fetchUrlText_rejectsNonHttpUrl() {
        assertTrue(fetchUrlText("file:///etc/passwd").contains("只支持"))
        assertTrue(fetchUrlText("not a url").contains("无效 URL"))
    }

    @Test
    fun readImageFile_and_toolImagePath_roundTrip() {
        val f = java.io.File.createTempFile("agy-img-test", ".jpg")
        f.writeBytes(byteArrayOf(9, 8, 7))
        try {
            val img = readImageFile(f.absolutePath)
            assertTrue(img != null)
            assertEquals("image/jpeg", img!!.second)
            assertEquals(3, img.first.size)
            assertEquals(f.absolutePath, toolImagePath(IMAGE_TOOL_PREFIX + f.absolutePath))
            assertEquals(null, toolImagePath("普通文本"))
            assertEquals("image/png", mimeTypeForImagePath("/x/y.PNG"))
        } finally {
            f.delete()
        }
        assertEquals(null, readImageFile("/no/such/file.jpg"))
    }

    @Test
    fun subagentReadonlyTools_allowOnlyReadOnlySet() {
        val expected = setOf(
            "read_file", "fetch_url", "read_image",
            "web_search", "grep_files", "glob_files", "list_directory",
        )
        assertEquals(expected, SubagentRunner.READONLY_TOOLS)
        val filtered = SubagentRunner.filterTools(true)
        val names = (0 until filtered.length()).map {
            filtered.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
        assertEquals(expected, names)
    }
}
