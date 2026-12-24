package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class FetchUrlTest {
    @Test
    fun retryable_unexpectedEndOfStream() {
        assertTrue(fetchRetryable(IOException("unexpected end of stream on com.android.okhttp.Address@1234")))
    }

    @Test
    fun retryable_socketTimeout() {
        assertTrue(fetchRetryable(SocketTimeoutException("Read timed out")))
    }

    @Test
    fun retryable_connectionResetAndBrokenPipe() {
        assertTrue(fetchRetryable(IOException("Connection reset by peer")))
        assertTrue(fetchRetryable(IOException("Broken pipe")))
        assertTrue(fetchRetryable(IOException("EOF")))
    }

    @Test
    fun notRetryable_unknownHostAndTls() {
        assertFalse(fetchRetryable(UnknownHostException("nonexistent.invalid")))
        assertFalse(fetchRetryable(SSLHandshakeException("certificate verify failed")))
        assertFalse(fetchRetryable(IOException("closed")))
        assertFalse(fetchRetryable(IllegalArgumentException("bad")))
    }

    @Test
    fun backoff_growsAndCaps() {
        assertEquals(400L, fetchBackoffMs(1))
        assertEquals(800L, fetchBackoffMs(2))
        assertEquals(1000L, fetchBackoffMs(5))
        assertEquals(1000L, fetchBackoffMs(100))
    }

    @Test
    fun retryableHttpStatus() {
        assertTrue(isRetryableHttpStatus(408))
        assertTrue(isRetryableHttpStatus(425))
        assertTrue(isRetryableHttpStatus(429))
        assertTrue(isRetryableHttpStatus(500))
        assertTrue(isRetryableHttpStatus(502))
        assertTrue(isRetryableHttpStatus(503))
        assertTrue(isRetryableHttpStatus(504))
        assertFalse(isRetryableHttpStatus(200))
        assertFalse(isRetryableHttpStatus(401))
        assertFalse(isRetryableHttpStatus(403))
        assertFalse(isRetryableHttpStatus(404))
    }

    @Test
    fun fetchUrl_invalidProtocolRejected() {
        assertTrue(fetchUrlText("ftp://example.com/x").startsWith("只支持"))
        assertTrue(fetchUrlText("not a url").startsWith("无效 URL"))
    }
}
