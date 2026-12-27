package com.agyapp.client

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** 本地 fake HTTP server 集成测试：验证 fetch_url 的重试链路（503 与对端 EOF）。 */
class HttpRetryFakeServerTest {
    @Test(timeout = 15_000)
    fun fetchUrl_retriesAfter503() {
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/flaky") { ex ->
            val n = hits.incrementAndGet()
            if (n == 1) {
                val body = "busy".toByteArray()
                ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                ex.sendResponseHeaders(503, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                val body = "ok-from-retry".toByteArray()
                ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/flaky"
            val text = fetchUrlText(url, timeoutMs = 10_000)
            assertEquals("ok-from-retry", text)
            assertEquals(2, hits.get())
        } finally {
            server.stop(0)
        }
    }

    @Test(timeout = 15_000)
    fun fetchUrl_retriesAfterConnectionEof() {
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/eof") { ex ->
            val n = hits.incrementAndGet()
            if (n == 1) {
                // 不发送任何响应直接关闭连接，模拟对端 EOF
                ex.close()
            } else {
                val body = "ok-after-eof".toByteArray()
                ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/eof"
            val text = fetchUrlText(url, timeoutMs = 10_000)
            assertEquals("ok-after-eof", text)
            assertEquals(2, hits.get())
        } finally {
            server.stop(0)
        }
    }
}
