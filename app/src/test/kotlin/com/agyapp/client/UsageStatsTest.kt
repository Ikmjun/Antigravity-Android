package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageStatsTest {

    private fun rec(
        ts: Long,
        backend: String = "openai-compat",
        label: String = "OpenAI 兼容",
        model: String = "gpt-5",
        elapsed: Long = 1000L,
        prompt: Int = 10,
        reply: Int = 20,
    ) = UsageRecord(ts, backend, label, model, elapsed, prompt, reply)

    @Test
    fun encodeDecodeRoundTrip() {
        val list = listOf(
            rec(1000L, elapsed = 1200L, prompt = 5, reply = 42),
            rec(2000L, backend = "agy", label = "Antigravity CLI", model = "", elapsed = 300L),
        )
        val decoded = UsageStats.decode(UsageStats.encode(list))
        assertEquals(list, decoded)
    }

    @Test
    fun decodeInvalidReturnsEmpty() {
        assertTrue(UsageStats.decode("").isEmpty())
        assertTrue(UsageStats.decode("not json").isEmpty())
        assertTrue(UsageStats.decode("{}").isEmpty())
    }

    @Test
    fun appendCappedKeepsNewest200() {
        var list = emptyList<UsageRecord>()
        for (i in 1..205) list = UsageStats.appendCapped(list, rec(i.toLong()))
        assertEquals(UsageStats.MAX_RECORDS, list.size)
        assertEquals(6L, list.first().ts)
        assertEquals(205L, list.last().ts)
    }

    @Test
    fun encodeDecodeRoundTripWithTokenFields() {
        val list = listOf(
            UsageRecord(
                ts = 1000L, backendId = "openai-compat", backendLabel = "OpenAI 兼容", model = "gpt-5",
                elapsedMs = 1000L, promptChars = 10, replyChars = 20,
                promptTokens = 100, completionTokens = 50, totalTokens = 150,
            ),
        )
        val decoded = UsageStats.decode(UsageStats.encode(list))
        assertEquals(list, decoded)
        assertEquals(150, decoded.first().totalTokens)
    }

    @Test
    fun summarizeAggregatesByBackendAndModelWithinWindow() {
        val records = listOf(
            rec(1000L, elapsed = 1000L, reply = 10),
            rec(2000L, elapsed = 3000L, reply = 30),
            rec(3000L, model = "deepseek-chat", elapsed = 500L, reply = 5),
            rec(4000L, backend = "agy", label = "Antigravity CLI", model = "", elapsed = 800L, reply = 7),
            rec(100L, elapsed = 9999L, reply = 999), // 窗口外
        )
        val out = UsageStats.summarize(records, sinceMs = 500L)
        assertEquals(3, out.size)

        val gpt = out.first { it.backendId == "openai-compat" && it.model == "gpt-5" }
        assertEquals(2, gpt.count)
        assertEquals(4000L, gpt.totalElapsedMs)
        assertEquals(2000L, gpt.avgElapsedMs)
        assertEquals(40, gpt.totalReplyChars)
        assertEquals(2000L, gpt.lastTs)
        assertEquals("OpenAI 兼容", gpt.backendLabel)

        val ds = out.first { it.model == "deepseek-chat" }
        assertEquals(1, ds.count)
        assertEquals(500L, ds.totalElapsedMs)
        assertTrue(out.first().lastTs >= out.last().lastTs)
    }
}
