package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch3ConcurrencyTest {
    @Test fun readonlyToolsIncludeWebAndSearchTools() {
        // #58 只读沙箱补齐只读工具集合
        val ro = SubagentRunner.READONLY_TOOLS
        assertTrue(ro.containsAll(listOf(
            "read_file", "fetch_url", "read_image",
            "web_search", "grep_files", "glob_files", "list_directory",
        )))
    }

    @Test fun imageSampleSizeDefaultIs1280() {
        // #109 默认 maxSide=1280：2000px 需降采样一次
        assertEquals(2, computeImageSampleSize(2000, 1000))
        assertEquals(1, computeImageSampleSize(1280, 720))
        assertEquals(1, computeImageSampleSize(2000, 1000, maxSide = 2048))
    }

    @Test fun subagentGateReturnsBooleanAndRespectsPermits() {
        // #52 acquire 返回是否拿到许可；拿满 3 个后带超时尝试应返回 false
        val got = (1..3).map { SubagentGate.acquire(200L) }
        assertTrue(got.all { it })
        assertFalse(SubagentGate.acquire(50L))
        repeat(3) { SubagentGate.release() }
        assertTrue(SubagentGate.acquire(200L))
        SubagentGate.release()
    }

    @Test fun allowDenyOptionHelpers() {
        assertTrue(isAllowOption("allow"))
        assertTrue(isAllowOption("allow_once"))
        assertTrue(isAllowOption("allow_always"))
        assertTrue(isDenyOption("reject"))
        assertTrue(isDenyOption("deny"))
        assertTrue(isDenyOption("cancel"))
        assertFalse(isAllowOption("reject_once"))
    }

    @Test fun activitiesRoundTripIncludesFields() {
        val src = listOf(
            SubagentActivity("p1", "a1", "desc", readonly = true, fork = false,
                status = "done", startedAt = 1L, finishedAt = 2L, rounds = 3,
                resultChars = 10, resultPreview = "r", error = ""),
        )
        val decoded = decodeActivities(encodeActivities(src))
        assertEquals(1, decoded.size)
        assertEquals("a1", decoded[0].id)
        assertEquals("done", decoded[0].status)
        assertEquals(3, decoded[0].rounds)
        assertTrue(decoded[0].readonly)
    }

    @Test fun transcriptsRoundTripAndDefaultRole() {
        val data = SubagentStoreData(
            next = 5,
            agents = mapOf("a1" to listOf(SubagentTurn("user", "hi"), SubagentTurn("assistant", "yo"))),
        )
        val decoded = SubagentRunner.decodeTranscripts(SubagentRunner.encodeTranscripts(data))
        assertEquals(5, decoded.next)
        assertEquals(2, decoded.agents["a1"]?.size)
        assertEquals("hi", decoded.agents["a1"]?.get(0)?.text)
    }
}
