package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiCopyTest {

    @Test
    fun joinsRolesInOrderWithBlankLine() {
        val text = buildMultiCopyText(
            listOf(
                "用户" to "你好",
                "助手" to " 你好，有什么可以帮你？ ",
            ),
        )
        assertEquals("用户：你好\n\n助手： 你好，有什么可以帮你？", text)
    }

    @Test
    fun skipsBlankMessages() {
        val text = buildMultiCopyText(
            listOf(
                "用户" to "第一条",
                "助手" to "   ",
                "用户" to "第二条",
            ),
        )
        assertEquals("用户：第一条\n\n用户：第二条", text)
    }

    @Test
    fun emptyListGivesEmptyString() {
        assertEquals("", buildMultiCopyText(emptyList()))
    }
}
