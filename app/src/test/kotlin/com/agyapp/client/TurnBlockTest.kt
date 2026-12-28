package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TurnBlockTest {

    @Test
    fun appendTextBlockMergesConsecutiveAndSplitsAroundTool() {
        val blocks = ArrayList<TurnBlock>()
        appendTextBlock(blocks, "先说第一段")
        appendTextBlock(blocks, "，接着说")
        assertEquals(listOf<TurnBlock>(TurnBlock.Text("先说第一段，接着说")), blocks)

        addToolRef(blocks, 0)
        appendTextBlock(blocks, "工具之后再说")
        assertEquals(
            listOf<TurnBlock>(
                TurnBlock.Text("先说第一段，接着说"),
                TurnBlock.ToolRef(0),
                TurnBlock.Text("工具之后再说"),
            ),
            blocks,
        )
    }

    @Test
    fun appendTextBlockIgnoresEmptyAndAddToolRefDedupes() {
        val blocks = ArrayList<TurnBlock>()
        appendTextBlock(blocks, "")
        assertTrue(blocks.isEmpty())

        addToolRef(blocks, 0)
        addToolRef(blocks, 0)
        addToolRef(blocks, -1)
        assertEquals(listOf<TurnBlock>(TurnBlock.ToolRef(0)), blocks)

        addToolRef(blocks, 1)
        assertEquals(2, blocks.size)
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val blocks = listOf<TurnBlock>(
            TurnBlock.Text("你好，"),
            TurnBlock.Text("世界"),
            TurnBlock.ToolRef(0),
            TurnBlock.Text("中间"),
            TurnBlock.ToolRef(1),
            TurnBlock.Text("结束"),
        )
        val json = encodeTurnBlocks(blocks)
        assertEquals(6, json.length())
        assertEquals(blocks, decodeTurnBlocks(json, toolCount = 2))
    }

    @Test
    fun decodeSkipsUnknownTypesAndOutOfRangeToolIndex() {
        val arr = JSONArray()
            .put(JSONObject().put("type", "tool").put("index", 5))
            .put(JSONObject().put("type", "wat").put("text", "x"))
            .put(JSONObject().put("type", "text").put("text", ""))
            .put(JSONObject().put("type", "tool").put("index", -1))
            .put(JSONObject().put("type", "text").put("text", "保留"))
            .put(JSONObject().put("type", "tool").put("index", 0))
        val decoded = decodeTurnBlocks(arr, toolCount = 1)
        assertEquals(listOf<TurnBlock>(TurnBlock.Text("保留"), TurnBlock.ToolRef(0)), decoded)
        assertTrue(decodeTurnBlocks(null, 3).isEmpty())
    }

    @Test
    fun sessionStorePersistsBlocksAndLegacyTurnsStayEmpty() {
        val dir = Files.createTempDirectory("agy-turnblock-test").toFile()
        try {
            val blocks = listOf<TurnBlock>(
                TurnBlock.Text("先说一段"),
                TurnBlock.ToolRef(0),
                TurnBlock.Text("再说一段"),
            )
            val agentTurn = Turn(
                role = Role.Agent,
                text = "先说一段再说一段",
                meta = "agy · 完成",
                tools = listOf(ToolCall("read", "a.txt", "ok", running = false)),
                blocks = blocks,
                id = "t1",
            )
            val session = Session(
                id = "s1",
                title = "测试",
                createdAt = 1L,
                updatedAt = 2L,
                turns = listOf(agentTurn),
            )
            val store = SessionStore(File(dir, "sessions.json"))
            store.save(listOf(session), "s1")
            val (loaded, current) = SessionStore(File(dir, "sessions.json")).load()
            assertEquals("s1", current)
            val turn = loaded.single().turns.single()
            assertEquals(blocks, turn.blocks)
            assertEquals(1, turn.tools.size)

            // 旧数据：turn JSON 没有 blocks 字段 → 空列表 → 旧渲染路径
            val sessDir = File(dir, "sessions").apply { mkdirs() }
            File(sessDir, "legacy.json").writeText(
                """{"id":"legacy","title":"旧会话","turns":[{"role":"Agent","text":"旧回复","tools":[{"name":"read","detail":"d","output":"o"}]}]}""",
            )
            File(sessDir, "index.json").writeText("""{"ids":["legacy"],"current":"legacy"}""")
            val (all, legacyCurrent) = SessionStore(File(dir, "sessions.json")).load()
            assertEquals("legacy", legacyCurrent)
            val legacyTurn = all.single().turns.single()
            assertTrue(legacyTurn.blocks.isEmpty())
            assertEquals("旧回复", legacyTurn.text)
        } finally {
            dir.deleteRecursively()
        }
    }
}
