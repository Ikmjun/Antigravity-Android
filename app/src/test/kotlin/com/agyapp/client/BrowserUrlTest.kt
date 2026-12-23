package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserUrlTest {
    @Test fun fullUrlUnchanged() {
        assertEquals("https://example.com/a?b=1", normalizeBrowserInput("https://example.com/a?b=1"))
        assertEquals("http://a.b", normalizeBrowserInput("http://a.b"))
    }
    @Test fun domainGetsHttps() {
        assertEquals("https://bing.com", normalizeBrowserInput("bing.com"))
    }
    @Test fun plainTextBecomesSearch() {
        val out = normalizeBrowserInput("今天天气 怎么样")
        assertTrue(out.startsWith("https://cn.bing.com/search?q="))
    }
    @Test fun emptyInputReturnsEmpty() {
        assertEquals("", normalizeBrowserInput("   "))
    }
    @Test fun desktopUaStripsMobileMarker() {
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36"
        assertEquals("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36", desktopUserAgent(ua))
    }
}
