package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardFavoritesLocateTest {

    @Test
    fun findsTurnByRawTextTitleOrSnippetAndPrefersAgent() {
        val turns = listOf(
            Turn(role = Role.User, text = "帮我总结一下", meta = "12:00"),
            Turn(
                role = Role.Agent,
                text = "这是解答：\n```callout\n消除绝对贫困\n@客观认识\n说明文字\n```",
                meta = "12:01",
            ),
            Turn(
                role = Role.Agent,
                text = "另外一段：\n| 题号 | 答案 |\n| 1 | A |\n| 2 | D |\n",
                meta = "12:02",
            ),
        )

        val mdFav = FavEntry(
            key = "k1",
            card = null,
            mdText = "```callout\n消除绝对贫困\n@客观认识\n说明文字\n```",
            title = "结论",
            sessionId = "s1",
            sessionTitle = "脱贫攻坚",
            savedAt = 1L,
        )
        assertEquals(1, findFavoriteTurnIndex(turns, mdFav))

        val titleOnlyFav = FavEntry(
            key = "k2",
            card = null,
            mdText = "",
            title = "题号",
            sessionId = "s1",
            sessionTitle = "复习",
            savedAt = 2L,
        )
        assertEquals(2, findFavoriteTurnIndex(turns, titleOnlyFav))

        val missingFav = mdFav.copy(key = "k3", mdText = "不存在的内容", title = "找不到的标题")
        assertNull(findFavoriteTurnIndex(turns, missingFav))
    }
}
