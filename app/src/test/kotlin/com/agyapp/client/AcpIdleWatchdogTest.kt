package com.agyapp.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpIdleWatchdogTest {
    @Test fun noEventYetCountsAsIdle() {
        // lastEventAt = 0：本轮从未收到过事件，等同一直空闲（兼容原首响应超时语义）
        assertTrue(shouldIdleFinalize(0L, 1_000L))
        assertTrue(shouldIdleFinalize(0L, 999_999_999L))
    }

    @Test fun freshEventDoesNotFinalize() {
        val now = 1_000_000L
        // 图片工具刚完成、模型还在收尾时不应提前收尾
        assertFalse(shouldIdleFinalize(now - 59_000L, now))
        assertFalse(shouldIdleFinalize(now - 119_999L, now))
    }

    @Test fun idleAtOrBeyondThresholdFinalizes() {
        val now = 1_000_000L
        assertTrue(shouldIdleFinalize(now - 120_000L, now))
        assertTrue(shouldIdleFinalize(now - 600_000L, now))
    }

    @Test fun customThresholdRespected() {
        assertTrue(shouldIdleFinalize(1_000L, 61_000L, threshold = 60_000L))
        assertFalse(shouldIdleFinalize(1_000L, 60_999L, threshold = 60_000L))
    }
}
