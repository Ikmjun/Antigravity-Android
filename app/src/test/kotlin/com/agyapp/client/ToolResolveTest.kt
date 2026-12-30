package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolResolveTest {

    @Test
    fun keepsExplicitToolNames() {
        assertEquals("read_file", resolveToolKey("read_file", "anything", "execute"))
        assertEquals("write_file", resolveToolKey("write_file", "foo.kt"))
        assertEquals("exec_command", resolveToolKey("exec_command", "ls -la"))
        assertEquals("call_mcp_tool", resolveToolKey("call_mcp_tool", "sinch: discover"))
    }

    @Test
    fun extractsCodexTitlesAndKinds() {
        assertEquals("guardian_review", resolveToolKey("tool", "Guardian Review"))
        assertEquals("compact_conversation", resolveToolKey("tool", "Compact conversation"))
        assertEquals("image_generation", resolveToolKey("tool", "Image generation"))
        assertEquals("plan_review", resolveToolKey("tool", "Implement this plan?"))
        assertEquals("web_search", resolveToolKey("tool", "Web search: pexels 1595104"))
        assertEquals("open_page", resolveToolKey("tool", "Open page: https://example.com"))
        assertEquals("find_in_page", resolveToolKey("tool", "Find in page for 'foo' in https://example.com"))
        assertEquals("view_image", resolveToolKey("tool", "View Image /tmp/a.png"))
        assertEquals("read_file", resolveToolKey("tool", "Read file '/workspace/a.kt'"))
        assertEquals("read_file", resolveToolKey("tool", "read"))
        assertEquals("list_dir", resolveToolKey("tool", "List files in '/workspace'"))
        assertEquals("file_search", resolveToolKey("tool", "Search for 'ToolStats'"))
        assertEquals("edit_file", resolveToolKey("tool", "Editing files"))
        assertEquals("subagent", resolveToolKey("tool", "Start subagent motion"))
        assertEquals("subagent", resolveToolKey("tool", "Interact with subagent tomato"))
        assertEquals("subagent", resolveToolKey("tool", "Complete subagent copy"))
        assertEquals("network_access", resolveToolKey("tool", "https network access to example.com"))
        assertEquals("update_plan", resolveToolKey("tool", "agy_plan: update_plan"))
        assertEquals("update_plan", resolveToolKey("tool", "", rawInputTool = "update_plan"))
        assertEquals("read_file", resolveToolKey("", "custom title", kind = "read"))
        assertEquals("web_fetch", resolveToolKey("other", "custom title", kind = "fetch"))
        assertEquals("delete_file", resolveToolKey("unknown", "", kind = "delete"))
    }

    @Test
    fun extractsShellCommandsFromHistoricalGenericTool() {
        assertEquals("exec_command", resolveToolKey("tool", """nsenter -t 1 -m -r -w /system/bin/sh -c 'ls'"""))
        assertEquals("exec_command", resolveToolKey("tool", """"nsenter -t 1 -m -r -w /data/local/tmp/agyapp-build.sh /bin/bash""""))
        assertEquals("exec_command", resolveToolKey("tool", "python3 - <<'PY'"))
        assertEquals("exec_command", resolveToolKey("tool", "phone-ctl screen|head -15"))
        assertEquals("exec_command", resolveToolKey("tool", "pwd; id; ls -la /workspace"))
        assertEquals("tool", resolveToolKey("tool", ""))
    }

    @Test
    fun splitsHistoricalGenericToolsInStatsAndMapsChineseNames() {
        val session = Session(
            id = "s1",
            title = "测试会话",
            createdAt = 1000L,
            updatedAt = 1000L,
            turns = listOf(
                Turn(
                    role = Role.Agent,
                    text = "ok",
                    meta = "12:00",
                    tools = listOf(
                        ToolCall("tool", "Guardian Review"),
                        ToolCall("tool", "Guardian Review"),
                        ToolCall("tool", "Web search: kotlin compose"),
                        ToolCall("tool", "Open page: https://example.com"),
                        ToolCall("tool", "Read file 'Main.kt'"),
                        ToolCall("tool", "nsenter -t 1 -m -r -w /bin/sh -c 'ls'"),
                        ToolCall("tool", "agy_plan: update_plan"),
                    ),
                ),
            ),
        )
        val counts = ToolUsageStats.compute(listOf(session)).associate { it.name to it.calls }
        assertEquals(2, counts["guardian_review"])
        assertEquals(1, counts["web_search"])
        assertEquals(1, counts["open_page"])
        assertEquals(1, counts["read_file"])
        assertEquals(1, counts["exec_command"])
        assertEquals(1, counts["update_plan"])

        assertEquals("安全审查", toolDisplayName("guardian_review"))
        assertEquals("联网搜索", toolDisplayName("web_search"))
        assertEquals("打开网页", toolDisplayName("open_page"))
        assertEquals("页内查找", toolDisplayName("find_in_page"))
        assertEquals("查看图片", toolDisplayName("view_image"))
        assertEquals("生成图片", toolDisplayName("image_generation"))
        assertEquals("读取文件", toolDisplayName("read_file"))
        assertEquals("执行命令", toolDisplayName("exec_command"))
        assertEquals("更新进度", toolDisplayName("update_plan"))
        assertEquals("压缩上下文", toolDisplayName("compact_conversation"))
        assertEquals("方案确认", toolDisplayName("plan_review"))
        assertEquals("调用 MCP 工具", toolDisplayName("call_mcp_tool"))
        assertEquals("管理后台任务", toolDisplayName("manage_task"))
        assertEquals("通用工具", toolDisplayName("tool"))
    }

    @Test
    fun parsesAndRoundTripsPluginEnabledState() {
        val parsed = parsePluginLines(
            listOf(
                "Installed plugins:",
                "- gmail (enabled, 0.0.9)",
                "    Source:     antigravity",
                "    Components: 1 skill",
                "- sinch (disabled, 0.5.14)",
                "    Source:     antigravity",
                "    Components: 66 skills, 2 MCP servers",
            ),
        )
        assertEquals(2, parsed.size)
        assertEquals(true, parsed[0].enabled)
        assertEquals("0.0.9", parsed[0].version)
        assertEquals("1 skill", parsed[0].description)
        assertEquals(false, parsed[1].enabled)
        assertEquals("66 skills, 2 MCP servers", parsed[1].description)

        val decoded = decodePlugins(encodePlugins(parsed))
        assertEquals(parsed, decoded)
    }
}
