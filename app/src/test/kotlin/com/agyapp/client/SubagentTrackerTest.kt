package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SubagentTrackerTest {

    @Before
    fun reset() {
        SubagentTracker.clear("s1")
        SubagentTracker.clear("s2")
    }

    @Test
    fun start_registersRunningActivity() {
        val act = SubagentTracker.start("s1", "agent-1", "查资料", readonly = true, fork = false)
        assertEquals("running", act.status)
        assertEquals("s1", act.parentSessionId)
        val snap = SubagentTracker.snapshot()
        assertEquals(1, snap.size)
        assertEquals("agent-1", snap.first().id)
        assertTrue(snap.first().readonly)
        assertFalse(snap.first().fork)
        assertEquals(0, snap.first().rounds)
        assertTrue(snap.first().startedAt > 0L)
    }

    @Test
    fun progress_updatesRounds() {
        SubagentTracker.start("s1", "agent-1", "任务", false, false)
        SubagentTracker.progress("s1", "agent-1", 3)
        val act = SubagentTracker.snapshotFor("s1").first()
        assertEquals(3, act.rounds)
        assertEquals("running", act.status)
    }

    @Test
    fun finish_setsStatusResultAndTruncatedPreview() {
        SubagentTracker.start("s1", "agent-1", "任务", false, true)
        val full = "字".repeat(2500)
        SubagentTracker.finish("s1", "agent-1", "done", result = full)
        val act = SubagentTracker.snapshotFor("s1").first()
        assertEquals("done", act.status)
        assertEquals(2500, act.resultChars)
        assertEquals(2000, act.resultPreview.length)
        assertFalse(act.fork.not())
        assertTrue(act.finishedAt > 0L)

        SubagentTracker.start("s1", "agent-2", "失败任务", false, false)
        SubagentTracker.finish("s1", "agent-2", "failed", error = "boom")
        val failed = SubagentTracker.snapshotFor("s1").first { it.id == "agent-2" }
        assertEquals("failed", failed.status)
        assertEquals("boom", failed.error)
    }

    @Test
    fun requestCancel_setsFlagAndSurvivesUntilFinish() {
        SubagentTracker.start("s1", "agent-1", "任务", false, false)
        assertFalse(SubagentTracker.isCancelRequested("s1", "agent-1"))
        SubagentTracker.requestCancel("s1", "agent-1")
        assertTrue(SubagentTracker.isCancelRequested("s1", "agent-1"))
        assertFalse(SubagentTracker.isCancelRequested("s1", "agent-other"))
        assertFalse(SubagentTracker.isCancelRequested("s2", "agent-1"))
        SubagentTracker.finish("s1", "agent-1", "cancelled")
        val act = SubagentTracker.snapshotFor("s1").first()
        assertEquals("cancelled", act.status)
        assertFalse(SubagentTracker.isCancelRequested("s1", "agent-1"))
    }

    @Test
    fun clearFinished_keepsRunningAndOtherSessions() {
        SubagentTracker.start("s1", "agent-1", "跑着的", false, false)
        SubagentTracker.start("s1", "agent-2", "完成的", false, false)
        SubagentTracker.finish("s1", "agent-2", "done", result = "ok")
        SubagentTracker.start("s2", "agent-1", "别的会话", false, false)

        SubagentTracker.clearFinished("s1")
        val s1 = SubagentTracker.snapshotFor("s1")
        assertEquals(listOf("agent-1"), s1.map { it.id })
        assertEquals("running", s1.first().status)
        assertEquals(1, SubagentTracker.snapshotFor("s2").size)
    }

    @Test
    fun clearAllFinished_keepsRunningAcrossSessions() {
        SubagentTracker.start("s1", "agent-1", "跑着的", false, false)
        SubagentTracker.start("s1", "agent-2", "完成的", false, false)
        SubagentTracker.finish("s1", "agent-2", "done", result = "ok")
        SubagentTracker.start("s2", "agent-1", "别的会话完成的", false, false)
        SubagentTracker.finish("s2", "agent-1", "cancelled")
        SubagentTracker.start("s2", "agent-2", "别的会话跑着的", false, false)

        SubagentTracker.clearAllFinished()
        val s1 = SubagentTracker.snapshotFor("s1")
        val s2 = SubagentTracker.snapshotFor("s2")
        assertEquals(listOf("agent-1"), s1.map { it.id })
        assertEquals("running", s1.first().status)
        assertEquals(listOf("agent-2"), s2.map { it.id })
        assertEquals("running", s2.first().status)
    }

    @Test
    fun clear_removesSessionAndCancelFlags() {
        SubagentTracker.start("s1", "agent-1", "任务", false, false)
        SubagentTracker.requestCancel("s1", "agent-1")
        SubagentTracker.start("s2", "agent-9", "保留", false, false)
        SubagentTracker.clear("s1")
        assertTrue(SubagentTracker.snapshotFor("s1").isEmpty())
        assertFalse(SubagentTracker.isCancelRequested("s1", "agent-1"))
        assertEquals(1, SubagentTracker.snapshotFor("s2").size)
    }
}
