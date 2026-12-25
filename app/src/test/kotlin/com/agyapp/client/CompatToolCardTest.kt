package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatToolCardTest {

    @Test
    fun detail_runCommand_containsCmd() {
        val d = compatToolDetail("run_command", """{"cmd":"ls -la /sdcard"}""")
        assertTrue(d.contains("ls -la /sdcard"))
    }

    @Test
    fun detail_readFile_containsPath() {
        val d = compatToolDetail("read_file", """{"path":"/sdcard/Documents/a.txt"}""")
        assertTrue(d.contains("/sdcard/Documents/a.txt"))
    }

    @Test
    fun detail_fetchUrl_containsUrl() {
        val d = compatToolDetail("fetch_url", """{"url":"https://example.com/page"}""")
        assertTrue(d.contains("https://example.com/page"))
    }

    @Test
    fun detail_webSearch_containsQuery() {
        val d = compatToolDetail("web_search", """{"query":"OpenAI 兼容 工具调用"}""")
        assertTrue(d.contains("OpenAI 兼容 工具调用"))
    }

    @Test
    fun detail_writeFile_containsPathAndContentPreview() {
        val d = compatToolDetail(
            "write_file",
            """{"path":"/tmp/x.txt","content":"第一行内容\n第二行内容"}""",
        )
        assertTrue(d.contains("/tmp/x.txt"))
        assertTrue(d.contains("第一行内容"))
    }

    @Test
    fun detail_grepFiles_containsPatternAndPath() {
        val d = compatToolDetail("grep_files", """{"pattern":"fun main","path":"/workspace"}""")
        assertTrue(d.contains("fun main"))
        assertTrue(d.contains("/workspace"))
    }

    @Test
    fun detail_longArgs_truncatedTo200() {
        val d = compatToolDetail("subagent", """{"description":"长任务","prompt":"${"x".repeat(500)}"}""")
        assertTrue(d.length <= 200)
        assertTrue(compatToolDetail("unknown_tool", "{\"a\":\"${"y".repeat(800)}\"}").length <= 200)
    }

    @Test
    fun detail_invalidJson_doesNotCrash() {
        val d = compatToolDetail("run_command", "{not json")
        assertTrue(d.contains("{not json"))
        assertEquals("", compatToolDetail("run_command", ""))
    }

    @Test
    fun failed_errorPrefixes_true() {
        assertTrue(compatToolFailed("[ERR] 命令执行失败"))
        assertTrue(compatToolFailed("[RETRY] timeout"))
        assertTrue(compatToolFailed("[ARG] 缺少 cmd 参数"))
        assertTrue(compatToolFailed("[NOTFOUND] no such file"))
        assertTrue(compatToolFailed("[PERM] permission denied"))
    }

    @Test
    fun failed_subagentAndUnknownTool_true() {
        assertTrue(compatToolFailed("子代理失败：boom"))
        assertTrue(compatToolFailed("未知工具：foo"))
        assertTrue(compatToolFailed("缺少 prompt"))
    }

    @Test
    fun failed_imageAndNormalOutput_false() {
        assertFalse(compatToolFailed("[image] /tmp/a.png"))
        assertFalse(compatToolFailed("已读取图片：/tmp/a.png"))
        assertFalse(compatToolFailed("(无输出)"))
        assertFalse(compatToolFailed("total 0\ndrwxr-xr-x 2 root root"))
        assertFalse(compatToolFailed(""))
    }
}
