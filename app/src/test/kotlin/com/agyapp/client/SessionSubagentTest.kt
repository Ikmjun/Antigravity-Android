package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SessionSubagentTest {

    private fun tmpStore(): Pair<SessionStore, File> {
        val dir = Files.createTempDirectory("agy-sess-test").toFile()
        return SessionStore(File(dir, "sessions.json")) to dir
    }

    @Test
    fun customTitleAndPinnedRoundTrip() {
        val (store, dir) = tmpStore()
        try {
            val now = 1_700_000_000_000L
            val s1 = Session("s1", "今天 10:00 的对话", now, now, pinned = true, customTitle = "周报整理")
            val s2 = Session("s2", "自动标题", now, now)
            store.save(listOf(s1, s2), "s1")

            val (loaded, current) = SessionStore(File(dir, "sessions.json")).load()
            assertEquals("s1", current)
            assertEquals(2, loaded.size)
            val l1 = loaded.first { it.id == "s1" }
            assertEquals("周报整理", l1.customTitle)
            assertEquals("周报整理", l1.displayTitle())
            assertTrue(l1.pinned)
            val l2 = loaded.first { it.id == "s2" }
            assertNull(l2.customTitle)
            assertEquals("自动标题", l2.displayTitle())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacySessionWithoutNewFieldsStillLoads() {
        val dir = Files.createTempDirectory("agy-sess-legacy").toFile()
        try {
            val sessDir = File(dir, "sessions").apply { mkdirs() }
            File(sessDir, "index.json").writeText("""{"ids":["old"],"current":"old"}""")
            File(sessDir, "old.json").writeText(
                """{"id":"old","title":"旧会话","createdAt":1,"updatedAt":2,"turns":[]}""",
            )
            val (loaded, _) = SessionStore(File(dir, "sessions.json")).load()
            val old = loaded.single()
            assertNull(old.customTitle)
            assertEquals("旧会话", old.displayTitle())
            assertEquals(false, old.pinned)
        } finally {
            dir.deleteRecursively()
        }
    }
}
