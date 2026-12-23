package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxEnvProbeTest {
    @Test
    fun acceptsGigabyteSize() {
        assertEquals("4.2G", sanitizeDuSize("4.2G"))
    }

    @Test
    fun acceptsMegabyteSize() {
        assertEquals("812M", sanitizeDuSize("812M"))
    }

    @Test
    fun rejectsAwkErrorText() {
        assertEquals("--", sanitizeDuSize("awk: syntax error at source line 1"))
    }

    @Test
    fun rejectsEmpty() {
        assertEquals("--", sanitizeDuSize(""))
    }

    @Test
    fun trimsWhitespace() {
        assertEquals("1.5T", sanitizeDuSize(" 1.5T\n"))
    }
}
