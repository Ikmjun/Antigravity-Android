package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class RunServiceKeepAliveTest {
    @Test fun idleNeverRenews() {
        assertEquals(KeepAliveAction.STOP, keepAliveAction(false, false, -1))
        assertEquals(KeepAliveAction.STOP, keepAliveAction(false, true, 300_000))
    }

    @Test fun lostLockIsReacquired() {
        assertEquals(KeepAliveAction.RENEW, keepAliveAction(true, false, 200_000))
    }

    @Test fun silentRunSpansMultipleTimeouts() {
        var expiry = 300_000L
        var renewals = 0
        for (now in 20_000L..900_000L step 20_000L) {
            check(now < expiry)
            if (keepAliveAction(true, true, expiry - now) == KeepAliveAction.RENEW) {
                expiry = now + 300_000L
                renewals++
            }
        }
        assertEquals(3, renewals)
    }
}
