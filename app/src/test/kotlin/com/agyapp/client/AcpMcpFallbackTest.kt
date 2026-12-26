package com.agyapp.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpMcpFallbackTest {
    @Test fun onlyAgyaGetsMcpServers() {
        assertTrue(backendSupportsMcpServers("agy"))
        assertFalse(backendSupportsMcpServers("codex"))
        assertFalse(backendSupportsMcpServers("claude"))
        assertFalse(backendSupportsMcpServers("gemini"))
        assertFalse(backendSupportsMcpServers(""))
    }

    @Test fun codexInvalidParamsOnMcpServersDetected() {
        // 实测 codex-acp 2.16.1 拒绝缺 headers 的 http MCP 条目：-32602 + data 里 mcpServers
        assertTrue(
            isMcpUnsupportedError(
                -32602, "Invalid params",
                """{"_errors":[],"mcpServers":{"0":{"type":{"_errors":["bad"]}}}}""",
            ),
        )
    }

    @Test fun otherInvalidParamsWithNonMcpDataNotDetected() {
        assertFalse(isMcpUnsupportedError(-32602, "Invalid params", """{"cwd":["bad"]}"""))
    }

    @Test fun invalidParamsWithoutDataFallsBackToTrue() {
        assertTrue(isMcpUnsupportedError(-32602, "Invalid params"))
        assertTrue(isMcpUnsupportedError(0, "Invalid Params: unknown field"))
    }

    @Test fun unrelatedErrorsIgnored() {
        assertFalse(isMcpUnsupportedError(-32603, "Internal error"))
        assertFalse(isMcpUnsupportedError(-32000, "Authentication required"))
    }
}
