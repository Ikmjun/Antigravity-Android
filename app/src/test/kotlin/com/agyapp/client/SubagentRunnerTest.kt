package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentRunnerTest {
    @Test
    fun parseArgs_normal() {
        val spec = SubagentRunner.parseArgs(
            """{"name":"scout","description":"查配置","prompt":"读一下 a.txt","readonly":true,"fork":true,"resume":"agent-2"}""",
        )
        assertNotNull(spec)
        assertEquals("scout", spec!!.name)
        assertEquals("查配置", spec.description)
        assertEquals("读一下 a.txt", spec.prompt)
        assertTrue(spec.readonly)
        assertTrue(spec.fork)
        assertEquals("agent-2", spec.resume)
    }

    @Test
    fun parseArgs_missingPromptReturnsNull() {
        assertNull(SubagentRunner.parseArgs("""{"description":"空任务"}"""))
        assertNull(SubagentRunner.parseArgs("""{"prompt":"   "}"""))
        assertNull(SubagentRunner.parseArgs("not-json"))
    }

    @Test
    fun parseArgs_defaultDescriptionFromPrompt() {
        val long = "第一行内容\n第二行内容很长很长很长很长很长很长很长很长"
        val spec = SubagentRunner.parseArgs("""{"prompt":${org.json.JSONObject.quote(long)}}""")!!
        assertEquals(long.replace(Regex("\\s+"), " ").take(20), spec.description)
        assertFalse(spec.readonly)
        assertFalse(spec.fork)
        assertEquals("", spec.resume)
    }

    @Test
    fun effectiveName_acceptsValidName() {
        val name = SubagentRunner.effectiveName(
            SubagentSpec(name = "code-scout-1"),
            setOf("agent-1"),
        ) { 2 }
        assertEquals("code-scout-1", name)
    }

    @Test
    fun effectiveName_rejectsBadNameAndLead() {
        val bad = SubagentRunner.effectiveName(SubagentSpec(name = "Bad_Name"), emptySet()) { 1 }
        assertEquals("agent-1", bad)
        val lead = SubagentRunner.effectiveName(SubagentSpec(name = "lead"), emptySet()) { 1 }
        assertEquals("agent-1", lead)
        val empty = SubagentRunner.effectiveName(SubagentSpec(name = ""), emptySet()) { 3 }
        assertEquals("agent-3", empty)
    }

    @Test
    fun effectiveName_skipsConflicts() {
        var n = 1
        val name = SubagentRunner.effectiveName(
            SubagentSpec(name = "agent-1"),
            setOf("agent-1", "agent-2"),
        ) { n++ }
        assertEquals("agent-3", name)
        assertEquals(4, n)
    }

    @Test
    fun filterTools_readonlyOnlyReadFile() {
        val tools = SubagentRunner.filterTools(readonly = true)
        val names = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }
        assertEquals(
            listOf("read_file", "fetch_url", "read_image", "glob_files", "grep_files", "list_directory", "web_search").sorted(),
            names.sorted(),
        )
    }

    @Test
    fun filterTools_fullExcludesSubagent() {
        val tools = SubagentRunner.filterTools(readonly = false)
        val names = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }
        assertTrue(names.contains("run_command"))
        assertTrue(names.contains("read_file"))
        assertTrue(names.contains("write_file"))
        assertFalse(names.contains("subagent"))
    }

    @Test
    fun transcripts_roundTrip() {
        val data = SubagentStoreData(
            next = 4,
            agents = mapOf(
                "agent-1" to listOf(
                    SubagentTurn("user", "任务一"),
                    SubagentTurn("assistant", "结果一"),
                ),
                "scout" to listOf(SubagentTurn("user", "含\"引号\"\n换行")),
            ),
        )
        val decoded = SubagentRunner.decodeTranscripts(SubagentRunner.encodeTranscripts(data))
        assertEquals(4, decoded.next)
        assertEquals(2, decoded.agents.size)
        assertEquals(data.agents["agent-1"], decoded.agents["agent-1"])
        assertEquals(data.agents["scout"], decoded.agents["scout"])
    }

    @Test
    fun transcripts_invalidJsonFallsBackToEmpty() {
        val decoded = SubagentRunner.decodeTranscripts("{broken")
        assertEquals(0, decoded.next)
        assertTrue(decoded.agents.isEmpty())
    }

    @Test
    fun toolJson_hasSubagentSchema() {
        val fn = SubagentRunner.toolJson().getJSONObject("function")
        assertEquals("subagent", fn.getString("name"))
        val required = fn.getJSONObject("parameters").getJSONArray("required")
        val req = (0 until required.length()).map { required.getString(it) }
        assertTrue(req.contains("description"))
        assertTrue(req.contains("prompt"))
        val props = fn.getJSONObject("parameters").getJSONObject("properties")
        assertTrue(props.has("readonly"))
        assertTrue(props.has("fork"))
        assertTrue(props.has("resume"))
    }
}
