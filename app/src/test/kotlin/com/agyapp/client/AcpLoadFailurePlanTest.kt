package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class AcpLoadFailurePlanTest {
    @Test fun timeoutMessageKeepsSessionPointer() {
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("request timed out"))
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("Timeout waiting for session/load"))
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("读取会话超时"))
    }

    @Test fun busySessionRetriesAfterCleanup() {
        assertEquals(LoadFailurePlan.RETRY_AFTER_CLEANUP, loadFailurePlan("thread 123 already has an active writer"))
        assertEquals(LoadFailurePlan.RETRY_AFTER_CLEANUP, loadFailurePlan("Session is in use by another client"))
    }

    @Test fun notFoundRebuilds() {
        assertEquals(LoadFailurePlan.REBUILD, loadFailurePlan("no rollout found for thread id abc"))
        assertEquals(LoadFailurePlan.REBUILD, loadFailurePlan("Session not found"))
        assertEquals(LoadFailurePlan.REBUILD, loadFailurePlan("thread does not exist"))
    }

    @Test fun internalErrorRetriesThenRebuilds() {
        // codex-acp 对无法 resume 的 thread 返回 Internal error：先重试一次，仍失败就回退新建会话
        assertEquals(LoadFailurePlan.RETRY_THEN_REBUILD, loadFailurePlan("Internal error"))
        assertEquals(LoadFailurePlan.RETRY_THEN_REBUILD, loadFailurePlan("internal error: thread resume failed"))
        assertEquals(LoadFailurePlan.RETRY_THEN_REBUILD, loadFailurePlan("JSON-RPC -32603"))
        assertEquals(LoadFailurePlan.RETRY_THEN_REBUILD, loadFailurePlan("unexpected error"))
    }

    @Test fun authAndUnknownErrorsKeepPointer() {
        // #116 认证类与未知错误都保留原会话指针，只有明确的「查无此会话」或内部错误才重建
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("Authentication required"))
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("unauthorized: 401"))
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan(""))
        assertEquals(LoadFailurePlan.KEEP, loadFailurePlan("something weird happened"))
    }
}
