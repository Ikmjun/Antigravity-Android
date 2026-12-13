package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaParserTest {

    @Test
    fun parseIsoUtcMillisHandlesValidAndInvalid() {
        val ms = parseIsoUtcMillis("2026-12-13T13:57:40Z")
        assertNotNull(ms)
        assertTrue(ms!! > 0L)
        assertNull(parseIsoUtcMillis(""))
        assertNull(parseIsoUtcMillis("not-a-timestamp"))
    }

    @Test
    fun formatResetAbsoluteReturnsReadableString() {
        val out = formatResetAbsolute("2026-12-13T13:57:40Z")
        assertTrue("Expected '重置' suffix, got: $out", out.endsWith("重置"))
        assertEquals("", formatResetAbsolute(""))
    }

    @Test
    fun formatResetRelativeHandlesPastTimestamp() {
        assertEquals("即将重置", formatResetRelative("2020-01-01T00:00:00Z"))
        assertEquals("", formatResetRelative(""))
    }
}
