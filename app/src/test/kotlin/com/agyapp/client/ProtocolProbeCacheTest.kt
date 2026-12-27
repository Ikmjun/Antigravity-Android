package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolProbeCacheTest {
    @Test
    fun roundTrip() {
        val raw = formatProbeCache(ProviderProtocol.AnthropicMessages, 1_700_000_000_000L)
        val parsed = parseProbeCache(raw)
        assertEquals(ProviderProtocol.AnthropicMessages, parsed?.protocol)
        assertEquals(1_700_000_000_000L, parsed?.savedAtMs)
    }

    @Test
    fun parseInvalid_returnsNull() {
        assertNull(parseProbeCache(null))
        assertNull(parseProbeCache(""))
        assertNull(parseProbeCache("garbage"))
        assertNull(parseProbeCache("NotAProtocol|123"))
        assertNull(parseProbeCache("Gemini|not-a-number"))
    }

    @Test
    fun freshnessWindow() {
        val now = 10_000_000_000L
        assertTrue(isProbeCacheFresh(now - 1000L, now))
        assertTrue(isProbeCacheFresh(now - PROBE_CACHE_TTL_MS, now))
        assertFalse(isProbeCacheFresh(now - PROBE_CACHE_TTL_MS - 1L, now))
        assertFalse(isProbeCacheFresh(0L, now))
        assertFalse(isProbeCacheFresh(now + 1000L, now))
    }

    @Test
    fun cacheKeyDependsOnBaseUrlAndModel() {
        val a = protoProbeCacheKey("https://api.example.com/v1", "gpt-5")
        val b = protoProbeCacheKey(" https://api.example.com/v1/ ", " gpt-5 ")
        assertEquals(a, b)
        assertNotEquals(a, protoProbeCacheKey("https://api.example.com/v1", "gpt-6"))
        assertNotEquals(a, protoProbeCacheKey("https://other.example.com/v1", "gpt-5"))
        assertTrue(a.startsWith("proto_probe_"))
    }
}
