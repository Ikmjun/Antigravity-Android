package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundPolicyTest {
    @Test fun recognizesDeviceValues() {
        assertEquals(BackgroundPolicy.ALLOWED, parseBackgroundPolicy("noRestrict\n"))
        assertEquals(BackgroundPolicy.LIMITED, parseBackgroundPolicy("miuiAuto"))
    }
    @Test fun unavailableIsNotGranted() {
        for (raw in listOf("", "permission denied", "unknown")) {
            assertEquals(BackgroundPolicy.UNKNOWN, parseBackgroundPolicy(raw))
        }
    }
}
