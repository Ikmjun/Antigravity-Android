package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    @Test
    fun apkUrlAcceptsTagWithOrWithoutV() {
        assertEquals(
            "https://github.com/Ikmjun/Antigravity-Android/releases/download/v0.4.0/app-fast.apk",
            appApkUrl("v0.4.0"),
        )
        assertEquals(appApkUrl("v0.4.0"), appApkUrl("0.4.0"))
        assertEquals(
            "https://github.com/Ikmjun/Antigravity-Android/releases/download/v0.4.0/SHA256SUMS.txt",
            appShaUrl("v0.4.0"),
        )
    }

    @Test
    fun releaseNotesStripsHtmlAndDecodesEntities() {
        val notes = parseReleaseNotes("<h2>新增</h2><ul><li>卡片 &amp; 图表</li></ul>")
        assertTrue(notes.contains("新增"))
        assertTrue(notes.contains("卡片 & 图表"))
        assertFalse(notes.contains("<"))
        assertFalse(notes.contains("&amp;"))
    }

    @Test
    fun releaseNotesTruncatedTo1500Chars() {
        val long = "<p>" + "a".repeat(3000) + "</p>"
        assertEquals(1500, parseReleaseNotes(long).length)
    }
}
