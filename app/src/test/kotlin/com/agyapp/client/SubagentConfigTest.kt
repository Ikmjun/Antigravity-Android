package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentConfigTest {
    @Test
    fun builtinProfiles_threeWithExpectedReadonly() {
        val b = SubagentConfig.BUILTIN
        assertEquals(3, b.size)
        val byId = b.associateBy { it.id }
        assertEquals(setOf("explore", "coder", "plan"), byId.keys)
        assertTrue(byId.getValue("explore").readonly)
        assertFalse(byId.getValue("coder").readonly)
        assertTrue(byId.getValue("plan").readonly)
        assertTrue(b.all { it.builtin })
    }

    @Test
    fun encodeDecodeProfiles_roundTrip() {
        val list = listOf(
            SubagentProfile(
                id = "custom-1", name = "审稿人",
                description = "只读审阅代码与文档",
                prompt = "你是审稿人：逐条指出问题。",
                readonly = true, model = "deepseek-chat",
            ),
            SubagentProfile(
                id = "custom-2", name = "writer",
                description = "",
                prompt = "写作",
                readonly = false, model = "",
            ),
        )
        val decoded = SubagentConfig.decodeProfiles(SubagentConfig.encodeProfiles(list))
        assertEquals(2, decoded.size)
        assertEquals(list[0].id, decoded[0].id)
        assertEquals(list[0].name, decoded[0].name)
        assertEquals(list[0].description, decoded[0].description)
        assertEquals(list[0].prompt, decoded[0].prompt)
        assertEquals(list[0].readonly, decoded[0].readonly)
        assertEquals(list[0].model, decoded[0].model)
        assertFalse(decoded[0].builtin)
        assertEquals("writer", decoded[1].name)
        assertFalse(decoded[1].readonly)
    }

    @Test
    fun decodeProfiles_invalidReturnsEmpty() {
        assertTrue(SubagentConfig.decodeProfiles("").isEmpty())
        assertTrue(SubagentConfig.decodeProfiles("not json").isEmpty())
        assertTrue(SubagentConfig.decodeProfiles("[{\"name\":\"no-id\"}]").isEmpty())
    }

    @Test
    fun budgetLabel_threePresets() {
        val standard = SubagentSettings(budgetPreset = "standard", normalRounds = 99, orchestratorRounds = 99, orchestratorCycles = 9)
        assertEquals("标准 · 普通 15 轮 / 编排 30 轮×5 次", SubagentConfig.budgetLabel(standard))
        val heavy = SubagentSettings(budgetPreset = "heavy", normalRounds = 35, orchestratorRounds = 50, orchestratorCycles = 10)
        assertEquals("重度工程 · 普通 35 轮 / 编排 50 轮×10 次", SubagentConfig.budgetLabel(heavy))
        val custom = SubagentSettings(budgetPreset = "custom", normalRounds = 12, orchestratorRounds = 20, orchestratorCycles = 3)
        assertEquals("自定义 · 普通 12 轮 / 编排 20 轮×3 次", SubagentConfig.budgetLabel(custom))
    }

    @Test
    fun filterSubagentTool_togglesSubagent() {
        val hasSubagent = { arr: JSONArray ->
            (0 until arr.length()).any { i ->
                arr.optJSONObject(i)?.optJSONObject("function")?.optString("name") == SubagentRunner.TOOL_NAME
            }
        }
        assertTrue(hasSubagent(OPENAI_TOOLS_JSON))
        assertTrue(hasSubagent(filterSubagentTool(OPENAI_TOOLS_JSON, true)))
        val filtered = filterSubagentTool(OPENAI_TOOLS_JSON, false)
        assertFalse(hasSubagent(filtered))
        assertEquals(OPENAI_TOOLS_JSON.length() - 1, filtered.length())
    }

    @Test
    fun findProfileIn_matchesIdOrNameAndNullOtherwise() {
        val list = SubagentConfig.BUILTIN + listOf(
            SubagentProfile(id = "custom-1", name = "reviewer", description = "", prompt = "p"),
        )
        assertEquals("explore", SubagentConfig.findProfileIn(list, "explore")?.id)
        assertEquals("plan", SubagentConfig.findProfileIn(list, "plan")?.id)
        assertEquals("custom-1", SubagentConfig.findProfileIn(list, "reviewer")?.id)
        assertEquals("custom-1", SubagentConfig.findProfileIn(list, "custom-1")?.id)
        assertNull(SubagentConfig.findProfileIn(list, "nope"))
    }

    @Test
    fun toolJson_exposesTypeParam_andParseArgsReadsIt() {
        val params = SubagentRunner.toolJson()
            .getJSONObject("function")
            .getJSONObject("parameters")
            .getJSONObject("properties")
        assertNotNull(params.optJSONObject("type"))
        val spec = SubagentRunner.parseArgs(
            JSONObject()
                .put("description", "调研")
                .put("prompt", "查一下 A")
                .put("type", "explore")
                .toString(),
        )
        assertNotNull(spec)
        assertEquals("explore", spec!!.type)
        assertEquals("调研", spec.description)
    }
}
