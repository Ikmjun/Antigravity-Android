package com.agyapp.client

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkModeTest {
    private fun names(arr: JSONArray): List<String> =
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optJSONObject("function")?.optString("name") }

    @Test
    fun chatMode_hasNoTools() {
        assertEquals(0, filterToolsForWorkMode(OPENAI_TOOLS_JSON, WorkMode.Chat).length())
    }

    @Test
    fun devMode_onlyDevTools() {
        val names = names(filterToolsForWorkMode(OPENAI_TOOLS_JSON, WorkMode.Dev))
        assertTrue(names.contains("run_command"))
        assertTrue(names.contains("write_file"))
        assertTrue(names.contains("subagent"))
        assertFalse(names.contains("web_search"))
        assertFalse(names.contains("fetch_url"))
        assertFalse(names.contains("read_image"))
        assertTrue(names.all { it in DEV_WORK_TOOLS })
    }

    @Test
    fun fullMode_returnsAll() {
        assertEquals(
            OPENAI_TOOLS_JSON.length(),
            filterToolsForWorkMode(OPENAI_TOOLS_JSON, WorkMode.Full).length(),
        )
    }

    @Test
    fun plannerTools_onlyReadonlyPlusHandoff() {
        val names = names(plannerTools(OPENAI_TOOLS_JSON))
        assertTrue(names.contains("read_file"))
        assertTrue(names.contains("fetch_url"))
        assertTrue(names.contains("web_search"))
        assertTrue(names.contains("handoff_to_executor"))
        assertFalse(names.contains("run_command"))
        assertFalse(names.contains("write_file"))
        assertFalse(names.contains("edit_file"))
        assertFalse(names.contains("subagent"))
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun fromId_knownAndUnknown() {
        assertEquals(WorkMode.Dev, WorkMode.fromId("dev"))
        assertEquals(WorkMode.Chat, WorkMode.fromId("chat"))
        assertEquals(WorkMode.Full, WorkMode.fromId("nope"))
        assertEquals(WorkMode.Full, WorkMode.fromId(null))
    }

    @Test
    fun handoffTool_structure() {
        val fn = handoffToolJson().getJSONObject("function")
        assertEquals("handoff_to_executor", fn.getString("name"))
        assertTrue(fn.getJSONObject("parameters").getJSONArray("required").toString().contains("plan"))
    }

    @Test
    fun parseHandoffPlan_jsonAndFallback() {
        assertEquals("第一步：读文件", parseHandoffPlan("""{"plan":"第一步：读文件"}"""))
        assertEquals("raw text", parseHandoffPlan("raw text"))
        assertEquals("", parseHandoffPlan("  "))
    }

    @Test
    fun protoTools_respectsSourceTools() {
        val dev = filterToolsForWorkMode(OPENAI_TOOLS_JSON, WorkMode.Dev)
        val arr = protoToolsJson(ProviderProtocol.AnthropicMessages, true, dev)
        val names = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
        assertTrue(names.contains("run_command"))
        assertFalse(names.contains("web_search"))
        val gem = protoToolsJson(ProviderProtocol.Gemini, true, plannerTools(OPENAI_TOOLS_JSON))
        val decls = gem.optJSONObject(0)?.optJSONArray("functionDeclarations")
        val dn = (0 until (decls?.length() ?: 0)).mapNotNull { decls?.optJSONObject(it)?.optString("name") }
        assertTrue(dn.contains("handoff_to_executor"))
        assertFalse(dn.contains("run_command"))
    }
}
