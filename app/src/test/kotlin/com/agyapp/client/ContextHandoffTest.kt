package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ContextHandoffTest {

    private fun user(
        id: String,
        text: String,
        backendId: String = "codex",
        files: List<TurnFileAttachment> = emptyList(),
        imagePaths: List<String> = emptyList(),
    ) = Turn(
        role = Role.User,
        text = text,
        meta = "",
        id = id,
        backendId = backendId,
        files = files,
        imagePaths = imagePaths,
    )

    private fun agent(
        id: String,
        text: String,
        backendId: String = "codex",
        status: RunStatus = RunStatus.FINISHED,
        meta: String = "",
        changedFiles: List<String> = emptyList(),
        tools: List<ToolCall> = emptyList(),
    ) = Turn(
        role = Role.Agent,
        text = text,
        meta = meta,
        id = id,
        backendId = backendId,
        status = status,
        changedFiles = changedFiles,
        tools = tools,
    )

    @Test
    fun firstSwitchPerformsFullHandoffWithMetaAndPlan() {
        val hist = listOf(
            user(
                "u1",
                "同步两个版本并加权限检查",
                backendId = "codex",
                files = listOf(TurnFileAttachment("spec.pdf", 1234L, "application/pdf", "/cache/spec.pdf")),
                imagePaths = listOf("/cache/shot.jpg"),
            ),
            agent(
                "a1",
                "我先检查安装日志",
                backendId = "codex",
                status = RunStatus.FAILED,
                meta = "失败 · You've hit your usage limit",
                changedFiles = listOf("BackgroundPower.kt", "Settings.kt"),
                tools = listOf(
                    ToolCall(
                        name = "update_plan",
                        detail = "update_plan",
                        output = "",
                        planItems = listOf(
                            TaskItem("核对引导与设置", "completed"),
                            TaskItem("测试并构建两个版本", "in_progress"),
                        ),
                    ),
                ),
            ),
        )
        val res = buildCrossBackendHandoff(history = hist, cursorTurnId = null, rebuiltSession = false)
        assertEquals("full", res.mode)
        assertEquals(2, res.syncedTurns)
        assertEquals("a1", res.targetCursorId)
        assertTrue(res.text.contains("历史补齐"))
        assertTrue(res.text.contains("来源: codex"))
        assertTrue(res.text.contains("spec.pdf (/cache/spec.pdf)"))
        assertTrue(res.text.contains("/cache/shot.jpg"))
        assertTrue(res.text.contains("状态:失败"))
        assertTrue(res.text.contains("You've hit your usage limit"))
        assertTrue(res.text.contains("BackgroundPower.kt"))
        assertTrue(res.text.contains("- [x] 核对引导与设置"))
        assertTrue(res.text.contains("- [~] 测试并构建两个版本"))
    }

    @Test
    fun pingPongSwitchOnlyInjectsDelta() {
        val hist = listOf(
            user("u1", "第一轮", backendId = "codex"),
            agent("a1", "codex 答复", backendId = "codex"),
            user("u2", "切到 agy 后问的问题", backendId = "agy"),
            agent("a2", "agy 给出的方案", backendId = "agy"),
        )
        val res = buildCrossBackendHandoff(history = hist, cursorTurnId = "a1", rebuiltSession = false)
        assertEquals("delta", res.mode)
        assertEquals(2, res.syncedTurns)
        assertEquals("a2", res.targetCursorId)
        assertTrue(res.text.contains("新增差集"))
        assertTrue(res.text.contains("切到 agy 后问的问题"))
        assertTrue(res.text.contains("agy 给出的方案"))
        assertFalse(res.text.contains("第一轮"))
        assertFalse(res.text.contains("codex 答复"))
    }

    @Test
    fun upToDateCursorReturnsNone() {
        val hist = listOf(
            user("u1", "hi", backendId = "agy"),
            agent("a1", "hello", backendId = "agy"),
        )
        val res = buildCrossBackendHandoff(history = hist, cursorTurnId = "a1", rebuiltSession = false)
        assertEquals("none", res.mode)
        assertEquals(0, res.syncedTurns)
        assertEquals("", res.text)
    }

    @Test
    fun missingOrRebuiltCursorFallsBackToFull() {
        val hist = listOf(
            user("u1", "保留的消息", backendId = "codex"),
            agent("a1", "保留的回复", backendId = "codex"),
        )
        assertTrue(isCursorMissing(hist, "deleted-id"))
        assertFalse(isCursorMissing(hist, "a1"))
        val deleted = buildCrossBackendHandoff(history = hist, cursorTurnId = "deleted-id")
        assertEquals("full", deleted.mode)
        assertEquals(2, deleted.syncedTurns)

        val rebuilt = buildCrossBackendHandoff(history = hist, cursorTurnId = "a1", rebuiltSession = true)
        assertEquals("full", rebuilt.mode)
        assertEquals(2, rebuilt.syncedTurns)
    }

    @Test
    fun budgetTruncationKeepsNewestTurnsAndLatestPlanAndPath() {
        val hist = listOf(
            agent(
                "a0",
                "早期工作完成",
                backendId = "codex",
                tools = listOf(
                    ToolCall(
                        name = "update_plan",
                        detail = "plan",
                        output = "",
                        planItems = listOf(TaskItem("待办验收", "in_progress")),
                    ),
                ),
            ),
            user("u1", "x".repeat(900), backendId = "codex"),
            agent("a1", "y".repeat(900), backendId = "codex"),
            user("u2", "最新问题", backendId = "agy"),
            agent("a2", "最新结论", backendId = "agy"),
        )
        val res = buildCrossBackendHandoff(
            history = hist,
            cursorTurnId = null,
            sessionJsonPath = "/data/files/sessions/s1.json",
            maxChars = 1_100,
        )
        assertEquals("full", res.mode)
        assertTrue(res.text.contains("最新问题"))
        assertTrue(res.text.contains("最新结论"))
        assertTrue(res.text.contains("省略了更早的"))
        assertTrue(res.text.contains("/data/files/sessions/s1.json"))
        assertTrue(res.text.contains("- [~] 待办验收"))
    }

    @Test
    fun priorHistoryTurnsExcludesActivePromptPair() {
        val all = listOf(
            user("u1", "old"),
            agent("a1", "old reply"),
            user("u2", "current question"),
            agent("a2", "", status = RunStatus.RUNNING),
        )
        val prior = priorHistoryTurns(all, "a2")
        assertEquals(listOf("u1", "a1"), prior.map { it.id })
    }

    @Test
    fun shouldAttachCrossBackendMetaDetectsOtherBackendOrFailure() {
        assertFalse(shouldAttachCrossBackendMeta(listOf(agent("a1", "ok", backendId = "openai")), "openai"))
        assertTrue(shouldAttachCrossBackendMeta(listOf(agent("a1", "ok", backendId = "codex")), "openai"))
        assertTrue(shouldAttachCrossBackendMeta(listOf(agent("a1", "err", backendId = "openai", status = RunStatus.FAILED)), "openai"))
    }

    @Test
    fun sessionStoreRoundTripsBackendCursorAndTurnBackendId() {
        val dir = Files.createTempDirectory("cursor-store-test").toFile()
        try {
            val legacy = File(dir, "sessions.json")
            val store = SessionStore(legacy)
            val s = Session(
                id = "s1",
                title = "跨后端测试",
                createdAt = 1L,
                updatedAt = 2L,
                backend = "agy",
                backendSessions = mapOf("codex" to "cx-1", "agy" to "ag-1"),
                backendCursor = mapOf("codex" to "a1", "agy" to "a2"),
                turns = listOf(
                    user("u1", "hello", backendId = "codex"),
                    agent("a1", "world", backendId = "codex"),
                    user("u2", "continue", backendId = "agy"),
                    agent("a2", "done", backendId = "agy"),
                ),
            )
            store.save(listOf(s), "s1")
            val (loaded, current) = SessionStore(legacy).load()
            assertEquals("s1", current)
            assertEquals(1, loaded.size)
            assertEquals(mapOf("codex" to "a1", "agy" to "a2"), loaded[0].backendCursor)
            assertEquals(listOf("codex", "codex", "agy", "agy"), loaded[0].turns.map { it.backendId })
        } finally {
            dir.deleteRecursively()
        }
    }
}
