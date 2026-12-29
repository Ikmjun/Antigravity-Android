package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatErrorPresenterTest {

    @Test
    fun classifiesDeepSeekHttp402InsufficientBalance() {
        val msg = "OpenAI 接口失败：HTTP 402 Insufficient Balance (request_id: c14269fe-4832-4022-94e7-324c7cd36b02)"
        assertTrue(ChatErrorPresenter.looksLikeError(msg))
        val info = ChatErrorPresenter.present(msg)
        assertEquals(ChatErrorKind.InsufficientBalance, info.kind)
        assertEquals("账户余额不足", info.title)
        assertTrue(info.canSwitchModel)
        assertTrue(info.canRetry)
        assertTrue(info.raw.contains("c14269fe-4832-4022-94e7-324c7cd36b02"))
    }

    @Test
    fun classifiesBalanceVariantsAndChineseHint() {
        val cases = listOf(
            "Your credit balance is too low to access the Anthropic API.",
            "HTTP 402 Payment Required",
            "账户余额不足，请充值后重试",
        )
        for (c in cases) {
            assertTrue(c, ChatErrorPresenter.looksLikeError(c))
            assertEquals(c, ChatErrorKind.InsufficientBalance, ChatErrorPresenter.present(c).kind)
        }
    }

    @Test
    fun classifiesUsageLimitAsQuota() {
        val msg = "You've hit your usage limit. Visit https://chatgpt.com/settings/usage"
        assertTrue(ChatErrorPresenter.looksLikeError(msg))
        assertEquals(ChatErrorKind.Quota, ChatErrorPresenter.present(msg).kind)
    }

    @Test
    fun normalTextNotMisclassified() {
        assertFalse(ChatErrorPresenter.looksLikeError("你好，我是 DeepSeek 助手，有什么可以帮你的？"))
    }
}
