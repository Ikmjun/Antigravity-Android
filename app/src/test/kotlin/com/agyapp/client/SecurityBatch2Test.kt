package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityBatch2Test {
    @Test
    fun manifestShaValid_requiresSha512_allowsMissingBinary() {
        val good = "a".repeat(128)
        val bad = "xyz"
        assertTrue(manifestShaValid(good, null))
        assertTrue(manifestShaValid(good, ""))
        assertTrue(manifestShaValid(good, good))
        assertFalse(manifestShaValid(null, good))
        assertFalse(manifestShaValid("short", null))
        assertFalse(manifestShaValid(good, bad))
    }

    @Test
    fun shellSplit_handlesQuotesAndEscapes() {
        assertEquals(listOf("flow", "open:微信 -> click:确定"), shellSplit("flow \"open:微信 -> click:确定\""))
        assertEquals(listOf("a", "b c", "d'e"), shellSplit("a 'b c' 'd'\\''e'"))
        assertEquals(emptyList<String>(), shellSplit("   "))
    }

    @Test
    fun optionWhitelists_matchExactly() {
        assertTrue(isAllowOption("allow"))
        assertTrue(isAllowOption("allow_once"))
        assertTrue(isAllowOption("allow_always"))
        assertFalse(isAllowOption("disallow"))
        assertFalse(isAllowOption("allow-ish"))
        assertTrue(isDenyOption("deny"))
        assertTrue(isDenyOption("reject"))
        assertTrue(isDenyOption("reject_once"))
        assertTrue(isDenyOption("cancel"))
        assertFalse(isDenyOption("unknown"))
    }

    @Test
    fun providerImportValidation() {
        assertTrue(ProviderStore.isValidProviderId("my-provider_1"))
        assertFalse(ProviderStore.isValidProviderId("bad id"))
        assertFalse(ProviderStore.isValidProviderId("a/b"))
        assertFalse(ProviderStore.isValidProviderId(""))
        assertTrue(ProviderStore.isAllowedProviderBaseUrl("https://api.example.com/v1"))
        assertTrue(ProviderStore.isAllowedProviderBaseUrl("http://127.0.0.1:8080/v1"))
        assertTrue(ProviderStore.isAllowedProviderBaseUrl("http://localhost:11434"))
        assertFalse(ProviderStore.isAllowedProviderBaseUrl("http://evil.example.com/v1"))
        assertFalse(ProviderStore.isAllowedProviderBaseUrl("file:///etc/passwd"))
        assertFalse(ProviderStore.isAllowedProviderBaseUrl("ftp://example.com"))
    }

    @Test
    fun backendSpecValidation() {
        assertTrue(Backends.isValidBackendId("custom-abc_1.0"))
        assertFalse(Backends.isValidBackendId("../escape"))
        assertFalse(Backends.isValidBackendId("a/b"))
        assertTrue(Backends.isValidBackendCommand("/data/local/tmp/agy/bin/antigravity"))
        assertTrue(Backends.isValidBackendCommand("codex-acp"))
        assertFalse(Backends.isValidBackendCommand("codex; rm -rf /"))
        assertFalse(Backends.isValidBackendCommand("codex acp"))
        assertFalse(Backends.isValidBackendCommand("$(id)"))
    }

    @Test
    fun loginSecretsAreMasked() {
        assertEquals("key=***", Backends.maskLoginSecrets("key=sk-abcdef123456"))
        assertEquals("ant=***", Backends.maskLoginSecrets("ant=sk-ant-oat123456"))
    }

    @Test
    fun markdownUrlSchemeWhitelist() {
        assertEquals("https://example.com/a", safeMarkdownUrl("https://example.com/a"))
        assertEquals("http://example.com", safeMarkdownUrl(" http://example.com "))
        assertEquals("mailto:a@b.com", safeMarkdownUrl("mailto:a@b.com"))
        assertNull(safeMarkdownUrl("javascript:alert(1)"))
        assertNull(safeMarkdownUrl("file:///etc/passwd"))
        assertNull(safeMarkdownUrl("data:text/html,hi"))
    }
}
