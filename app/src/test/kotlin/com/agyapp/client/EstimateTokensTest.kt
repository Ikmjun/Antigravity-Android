package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class EstimateTokensTest {
    @Test
    fun emptyOrWhitespace_isZero() {
        assertEquals(0, estimateTokens(""))
        assertEquals(0, estimateTokens("  \n\t "))
    }

    @Test
    fun chinese_oneTokenPerChar() {
        assertEquals(4, estimateTokens("你好世界"))
        assertEquals(5, estimateTokens("你好，世界"))
    }

    @Test
    fun english_fourCharsPerToken() {
        assertEquals(1, estimateTokens("abc"))
        assertEquals(3, estimateTokens("hello world"))
        assertEquals(2, estimateTokens("12345678"))
    }

    @Test
    fun mixed_cjkPlusOther() {
        assertEquals(3, estimateTokens("你好abcd"))
        assertEquals(12, estimateTokens("请帮我把 hello world 翻译成中文"))
    }
}
