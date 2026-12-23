package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    @Test
    fun newerPatchIsGreater() {
        assertTrue(compareVersion("1.6.4", "1.6.3") > 0)
    }

    @Test
    fun sameVersionIsZero() {
        assertEquals(0, compareVersion("1.6.3", "1.6.3"))
    }

    @Test
    fun multiDigitSegmentsComparedNumerically() {
        assertTrue(compareVersion("1.10.0", "1.9.9") > 0)
    }

    @Test
    fun suffixIgnored() {
        assertEquals(0, compareVersion("0.3.0", "0.3.0-fast"))
    }
}
