package com.agyapp.client

import com.agyapp.client.scheduler.ScheduledTask
import com.agyapp.client.scheduler.ScheduledTaskRunStatus
import com.agyapp.client.scheduler.ScheduledTaskSchedule
import com.agyapp.client.scheduler.ScheduledTaskStore
import com.agyapp.client.scheduler.ScheduledTaskTriggerKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PersistenceBatch1Test {

    private fun tmpDir(): File = Files.createTempDirectory("agy-persist-test").toFile()

    @Test
    fun sessionIndexCorruptRebuildsFromFiles() {
        val dir = tmpDir()
        try {
            val sessDir = File(dir, "sessions").apply { mkdirs() }
            File(sessDir, "index.json").writeText("{broken json")
            File(sessDir, "a.json").writeText("""{"id":"a","title":"会话A","createdAt":1,"updatedAt":2,"turns":[]}""")
            File(sessDir, "b.json").writeText("""{"id":"b","title":"会话B","createdAt":1,"updatedAt":3,"turns":[]}""")
            File(sessDir, "orphan.json").writeText("""{"id":"orphan","title":"孤儿","createdAt":1,"updatedAt":4,"turns":[]}""")
            val store = SessionStore(File(dir, "sessions.json"))
            val (loaded, current) = store.load()
            assertEquals(3, loaded.size)
            assertEquals("orphan", current)
            val (again, _) = SessionStore(File(dir, "sessions.json")).load()
            assertEquals(3, again.size)
            store.save(loaded.filter { it.id != "b" }, "a")
            assertTrue(File(sessDir, "b.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionCorruptQuarantinedAndNullFieldsSafe() {
        val dir = tmpDir()
        try {
            val sessDir = File(dir, "sessions").apply { mkdirs() }
            File(sessDir, "index.json").writeText("""{"ids":["good","bad"],"current":null}""")
            File(sessDir, "bad.json").writeText("{not json")
            File(sessDir, "good.json").writeText(
                """{"id":"good","title":null,"customTitle":null,"agyId":null,"model":null,"permission":null,"backend":null,"cwdHost":null,"turns":[]}"""
            )
            val (loaded, current) = SessionStore(File(dir, "sessions.json")).load()
            assertNull(current)
            val good = loaded.single()
            assertEquals("good", good.id)
            assertEquals("新对话", good.title)
            assertNull(good.customTitle)
            assertNull(good.model)
            assertNull(good.permission)
            assertNull(good.agyId)
            assertEquals("agy", good.backend)
            assertEquals("", good.cwdHost)
            assertTrue(File(sessDir, "bad.json.corrupt").exists())
            assertFalse(File(sessDir, "bad.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionCleansTmpAndSkipsBrokenToolEntry() {
        val dir = tmpDir()
        try {
            val sessDir = File(dir, "sessions").apply { mkdirs() }
            File(sessDir, "index.json").writeText("""{"ids":["t"],"current":"t"}""")
            File(sessDir, "t.json").writeText(
                """{"id":"t","title":"T","turns":[{"role":"Agent","text":"ok","tools":[null,"oops",{"name":"read","output":null}]}]}"""
            )
            File(sessDir, "t.json.tmp.deadbeef").writeText("partial")
            val (loaded, _) = SessionStore(File(dir, "sessions.json")).load()
            assertEquals(1, loaded.size)
            val tools = loaded.single().turns.single().tools
            assertEquals(1, tools.size)
            assertEquals("read", tools[0].name)
            assertEquals("", tools[0].output)
            assertFalse(File(sessDir, "t.json.tmp.deadbeef").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun memoryCoreBoundariesAndAppend() {
        val full = "# 核心记忆\n\n- a\n## 小节\n- b\n## 自动记录\n- auto1\n# 别的\nx\n"
        assertEquals("\n- a\n## 小节\n- b", MemoryStore.extractCore(full).trimEnd())
        assertFalse(MemoryStore.extractCore(full).contains("auto1"))

        val appended = MemoryStore.appendCoreText(full, "新条目")
        assertTrue(appended.startsWith("# 核心记忆\n\n- a\n## 小节\n- b\n- 新条目\n## 自动记录"))
        assertTrue(appended.contains("## 自动记录\n- auto1"))
        assertTrue(appended.endsWith("# 别的\nx\n"))
    }

    @Test
    fun memoryDedupePreservesCrlfAndTrailingNewline() {
        val full = "# 核心记忆\r\n\r\n- same\r\n- same\r\n- other\r\n\r\n## 自动记录\r\n- same\r\n"
        val (out, removed) = MemoryStore.dedupeText(full)
        assertEquals(1, removed)
        assertTrue(out.contains("\r\n"))
        assertTrue(out.endsWith("\r\n"))
        assertEquals(2, Regex("- same").findAll(out).count())
    }

    @Test
    fun favoritesShaKeyMultiCardAndOrder() {
        val k1 = CardFavorites.mdKey("hello")
        val k2 = CardFavorites.mdKey("hello")
        assertEquals(k1, k2)
        assertTrue(k1.startsWith("md:"))
        assertEquals("md:".length + 32, k1.length)
        assertTrue(k1 != CardFavorites.mdKey("hello2"))

        val multiRaw = """[{"type":"statistic","title":"A","data":{}},{"type":"statistic","title":"B","data":{}}]"""
        val arr = JSONArray()
            .put(JSONObject().put("key", "card:k1").put("raw", multiRaw).put("title", "多卡").put("savedAt", 100L))
            .put(JSONObject().put("key", "md:old").put("md", "hello").put("title", "后收藏").put("savedAt", 200L))
        val entries = CardFavorites.parseEntries(arr)
        assertEquals(3, entries.size)
        assertEquals("md:old", entries[0].key)
        val cards = entries.filter { it.card != null }
        assertEquals(setOf("card:k1#0", "card:k1#1"), cards.map { it.key }.toSet())
    }

    @Test
    fun backupValidationFormatAndDigest() {
        val a = JSONObject().put("z", 1).put("a", JSONObject().put("x", "1").put("y", "2"))
        val b = JSONObject().put("a", JSONObject().put("y", "2").put("x", "1")).put("z", 1)
        assertEquals(BackupManager.canonicalDigest(a), BackupManager.canonicalDigest(b))
        val root = JSONObject()
            .put("app", "agyapp")
            .put("format", 1)
            .put("sessions", a)
            .put("sessionsSha256", BackupManager.canonicalDigest(a))
        BackupManager.validateBackupRoot(root)

        val badFmt = JSONObject().put("app", "agyapp").put("format", 99)
        assertNotNull(runCatching { BackupManager.validateBackupRoot(badFmt) }.exceptionOrNull())

        val tampered = JSONObject(root.toString()).put("sessions", JSONObject().put("z", 2))
        assertNotNull(runCatching { BackupManager.validateBackupRoot(tampered) }.exceptionOrNull())
    }

    @Test
    fun usageStatsSkipsOnlyCorruptEntries() {
        val raw = """[{"ts":10,"backendId":"a","backendLabel":"A","model":"m","elapsedMs":1,"promptChars":1,"replyChars":2},"not-object",42,{"ts":20,"backendId":"b","backendLabel":"B","model":"n","elapsedMs":2,"promptChars":3,"replyChars":4}]"""
        val list = UsageStats.decode(raw)
        assertEquals(2, list.size)
        assertEquals(10L, list[0].ts)
        assertEquals(20L, list[1].ts)
        assertTrue(UsageStats.decode("not-json").isEmpty())
    }

    @Test
    fun scheduledReconcileMarksChangedWhenDisabling() {
        val task = ScheduledTask(
            id = "t1",
            name = "一次性",
            prompt = "hi",
            enabled = true,
            schedule = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.ONCE, triggerAtEpochMs = 1_000L),
            nextRunAt = 500L,
        )
        val (updated, changed) = ScheduledTaskStore.reconcileTasks(listOf(task), now = 10_000L)
        assertTrue(changed)
        assertFalse(updated.single().enabled)
        assertNull(updated.single().nextRunAt)
        assertEquals(ScheduledTaskRunStatus.SKIPPED, updated.single().lastStatus)
    }

    @Test
    fun runtimeManifestAndTarValidation() {
        assertTrue(isValidSha512Hex("a".repeat(128)))
        assertTrue(isValidSha512Hex("0123456789abcdef".repeat(8)))
        assertFalse(isValidSha512Hex(null))
        assertFalse(isValidSha512Hex("abc"))
        assertFalse(isValidSha512Hex("g".repeat(128)))

        assertNull(validateTarEntryName("antigravity"))
        assertNull(validateTarEntryName("./antigravity"))
        assertNotNull(validateTarEntryName("../evil"))
        assertNotNull(validateTarEntryName("/etc/passwd"))
        assertNotNull(validateTarEntryName("other/file"))
        assertNull(validateTarEntries(listOf("antigravity")))
        assertNotNull(validateTarEntries(listOf("antigravity", "../x")))
        assertNotNull(validateTarEntries(emptyList()))
    }

    @Test
    fun runtimeManifestShaCompatibility() {
        val good = "a".repeat(128)
        assertTrue(manifestShaValid(good, null))
        assertTrue(manifestShaValid(good, ""))
        assertTrue(manifestShaValid(good, good))
        assertFalse(manifestShaValid(good, "bad"))
        assertFalse(manifestShaValid(null, good))
        assertFalse(manifestShaValid("short", null))
    }

    @Test
    fun shellSplitForRecordedFlow() {
        assertEquals(
            listOf("flow", "open:微信 -> click:确定"),
            shellSplit("flow \"open:微信 -> click:确定\""),
        )
        assertEquals(listOf("a", "b c", "d'e"), shellSplit("a 'b c' 'd'\\''e'"))
    }
}
