package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工具层新增纯函数单测（网页搜索解析、分页、精确替换、错误分类、输出整理）。 */
class ToolExtrasTest {

    @Test
    fun parseDuckDuckGoHtml_extractsTitleUrlSnippet() {
        val html = """
            <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa&amp;rut=x">示例 标题</a>
            <a class="result__snippet" href="#">这是摘要一</a>
            <a rel="nofollow" class="result__a" href="https://direct.example.org/b">第二个结果</a>
            <a class="result__snippet" href="#">这是摘要二</a>
        """.trimIndent()
        val hits = parseDuckDuckGoHtml(html, 5)
        assertEquals(2, hits.size)
        assertEquals("示例 标题", hits[0].title)
        assertEquals("https://example.com/a", hits[0].url)
        assertEquals("这是摘要一", hits[0].snippet)
        assertEquals("https://direct.example.org/b", hits[1].url)
    }

    @Test
    fun parseDuckDuckGoHtml_respectsMaxAndEmpty() {
        val html = (1..8).joinToString("\n") {
            """<a class="result__a" href="https://e.com/$it">t$it</a>"""
        }
        assertEquals(3, parseDuckDuckGoHtml(html, 3).size)
        assertTrue(parseDuckDuckGoHtml("").isEmpty())
        assertTrue(parseDuckDuckGoHtml("<div>没有结果</div>").isEmpty())
    }

    @Test
    fun decodeDdgLink_unwrapsRedirect() {
        assertEquals(
            "https://a.com/x?y=1",
            decodeDdgLink("//duckduckgo.com/l/?uddg=https%3A%2F%2Fa.com%2Fx%3Fy%3D1&rut=zz"),
        )
        assertEquals("https://plain.com/p", decodeDdgLink("https://plain.com/p"))
        assertEquals("https://proto.com", decodeDdgLink("//proto.com"))
    }

    @Test
    fun formatSearchHits_numbersResults() {
        val text = formatSearchHits(
            listOf(
                WebHit("标题一", "https://a.com", "摘要一"),
                WebHit("标题二", "https://b.com", ""),
            ),
        )
        assertTrue(text.startsWith("1. 标题一"))
        assertTrue(text.contains("https://b.com"))
        assertEquals("搜索无结果", formatSearchHits(emptyList()))
    }

    @Test
    fun pageSlice_reportsRemainingAndEnd() {
        val body = "abcdefghij"
        assertEquals("abcdefghij", pageSlice(body, 0, 20))
        val page = pageSlice(body, 0, 4)
        assertTrue(page.startsWith("abcd"))
        assertTrue(page.contains("还有 6 字"))
        assertTrue(page.contains("offset=4"))
        assertTrue(pageSlice(body, 10, 4).contains("已到末尾"))
        assertEquals("(空响应)", pageSlice("", 0, 10))
    }

    @Test
    fun truncateWithNotice_appendsLength() {
        assertEquals("abc", truncateWithNotice("abc", 10))
        val out = truncateWithNotice("abcdef", 3)
        assertTrue(out.startsWith("abc"))
        assertTrue(out.contains("已截断，共 6 字"))
    }

    @Test
    fun applyEdit_uniqueReplacement() {
        val (text, err) = applyEdit("hello world", "world", "kotlin", false)
        assertNull(err)
        assertEquals("hello kotlin", text)
    }

    @Test
    fun applyEdit_rejectsMissingAndAmbiguous() {
        val (t1, e1) = applyEdit("abc", "zzz", "y", false)
        assertEquals("abc", t1)
        assertNotNull(e1)
        assertTrue(e1!!.contains("未找到"))

        val (t2, e2) = applyEdit("a a", "a", "b", false)
        assertEquals("a a", t2)
        assertTrue(e2!!.contains("匹配 2 处"))

        val (t3, e3) = applyEdit("a a", "a", "b", true)
        assertNull(e3)
        assertEquals("b b", t3)
    }

    @Test
    fun applyEdit_emptyOldIsError() {
        val (text, err) = applyEdit("abc", "", "x", false)
        assertEquals("abc", text)
        assertTrue(err!!.contains("不能为空"))
    }

    @Test
    fun countOccurrences_countsNonOverlapping() {
        assertEquals(0, countOccurrences("abc", "z"))
        assertEquals(2, countOccurrences("abab", "ab"))
        assertEquals(3, countOccurrences("aaa", "a"))
        assertEquals(0, countOccurrences("abc", ""))
    }

    @Test
    fun classifyToolError_mapsCategories() {
        assertEquals("[PERM] ", classifyToolError("Permission denied"))
        assertEquals("[NOTFOUND] ", classifyToolError("No such file or directory"))
        assertEquals("[NOTFOUND] ", classifyToolError("文件不存在或为空：/x"))
        assertEquals("[RETRY] ", classifyToolError("connect timed out"))
        assertEquals("[RETRY] ", classifyToolError("抓取超时"))
        assertEquals("[ARG] ", classifyToolError("缺少 path 参数"))
        assertEquals("[ERR] ", classifyToolError("未知错误"))
    }

    @Test
    fun formatDirectoryListing_parsesLsLa() {
        val raw = """
            total 8
            drwxr-xr-x 2 root root 4096 2024-01-01 12:00 sub
            -rw-r--r-- 1 root root  123 2024-01-01 12:00 a.txt
        """.trimIndent()
        val out = formatDirectoryListing(raw)
        assertTrue(out.contains("sub\t目录\t4096"))
        assertTrue(out.contains("a.txt\t文件\t123"))
        assertTrue(!out.contains("total"))
        assertEquals("(空目录)", formatDirectoryListing(""))
    }

    @Test
    fun formatGrepOutput_truncatesLongLinesAndLimits() {
        val long = "x".repeat(400)
        val raw = "f.kt:1: $long\nf.kt:2: short"
        val out = formatGrepOutput(raw, maxLines = 5, lineLimit = 50)
        assertTrue(out.contains("…"))
        assertTrue(out.contains("f.kt:2: short"))
        assertEquals("(无匹配)", formatGrepOutput(""))
    }

    @Test
    fun formatGlobOutput_limitsCount() {
        val raw = (1..5).joinToString("\n") { "/p/f$it.kt" }
        val out = formatGlobOutput(raw, max = 2)
        assertTrue(out.contains("/p/f1.kt"))
        assertTrue(!out.contains("/p/f5.kt"))
        assertTrue(out.contains("共 5 个"))
        assertEquals("(无匹配文件)", formatGlobOutput(""))
    }

    @Test
    fun exportSessionJson_containsTurns() {
        val session = Session(
            id = "s1",
            title = "测试会话",
            createdAt = 1L,
            updatedAt = 2L,
            turns = listOf(Turn(role = Role.User, meta = "", text = "你好")),
        )
        val json = exportSessionJson(session)
        assertTrue(json.contains("\"title\""))
        assertTrue(json.contains("测试会话"))
        assertTrue(json.contains("你好"))
    }

    @Test
    fun exportSessionHtml_escapesMarkup() {
        val session = Session(
            id = "s2",
            title = "标题<&>",
            createdAt = 1L,
            updatedAt = 2L,
            turns = listOf(Turn(role = Role.User, meta = "", text = "a<b>&c")),
        )
        val html = exportSessionHtml(session)
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("&lt;&amp;&gt;"))
        assertTrue(html.contains("a&lt;b&gt;&amp;c"))
        assertTrue(!html.contains("a<b>&c"))
    }

    @Test
    fun activities_roundTrip() {
        val list = listOf(
            SubagentActivity(
                parentSessionId = "p1",
                id = "agent-1",
                description = "检索",
                readonly = true,
                fork = false,
                status = "done",
                startedAt = 10L,
                finishedAt = 20L,
                rounds = 2,
                resultChars = 5,
                resultPreview = "结果",
                error = "",
            ),
        )
        val decoded = decodeActivities(encodeActivities(list))
        assertEquals(1, decoded.size)
        assertEquals("p1", decoded[0].parentSessionId)
        assertEquals("done", decoded[0].status)
        assertEquals(2, decoded[0].rounds)
        assertEquals("结果", decoded[0].resultPreview)
        assertTrue(decodeActivities("not json").isEmpty())
    }
}
