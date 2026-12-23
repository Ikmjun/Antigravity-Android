package com.agyapp.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlAdaptTest {
    @Test
    fun ensureViewport_addsMetaWhenMissing() {
        val out = ensureViewport("<html><head><title>x</title></head><body></body></html>")
        assertTrue(out.contains("name=\"viewport\""))
    }

    @Test
    fun ensureViewport_keepsExistingMeta() {
        val html = "<html><head><meta name=\"viewport\" content=\"width=device-width\"></head><body></body></html>"
        assertTrue(ensureViewport(html).contains("name=\"viewport\""))
    }

    @Test
    fun adaptHtmlForTheme_darkReplacesWhiteBackground() {
        val out = adaptHtmlForTheme("<html><head></head><body style=\"background:#fff\">x</body></html>", true)
        assertFalse(out.contains("background:#fff"))
        assertTrue(out.contains("transparent"))
    }

    @Test
    fun rewriteCdnToLocal_rewritesEchartsUrl() {
        val html = "<script src=\"https://cdn.jsdelivr.net/npm/echarts@5/dist/echarts.min.js\"></script>"
        val out = rewriteCdnToLocal(html)
        assertTrue(out.contains("agyapp.local/echarts.min.js"))
        assertFalse(out.contains("jsdelivr"))
    }

    @Test
    fun rewriteCdnToLocal_rewritesChartJsUrl() {
        val html = "<script src=\"https://cdn.jsdelivr.net/npm/chart.js@4/dist/chart.umd.min.js\"></script>"
        assertTrue(rewriteCdnToLocal(html).contains("agyapp.local/chart.umd.min.js"))
    }

    @Test
    fun rewriteCdnToLocal_echartsNotTurnedIntoChartJs() {
        val html = "<script src=\"https://cdn.jsdelivr.net/npm/echarts@5/dist/echarts.min.js\"></script>"
        val out = rewriteCdnToLocal(html)
        assertTrue(out.contains("agyapp.local/echarts.min.js"))
        assertFalse(out.contains("chart.umd.min.js"))
    }

    @Test
    fun rewriteCdnToLocal_bothScripts() {
        val html = "<script src=\"https://cdn.jsdelivr.net/npm/echarts@5/dist/echarts.min.js\"></script>" +
            "<script src=\"https://cdn.jsdelivr.net/npm/chart.js@4/dist/chart.umd.min.js\"></script>"
        val out = rewriteCdnToLocal(html)
        assertTrue(out.contains("agyapp.local/echarts.min.js"))
        assertTrue(out.contains("agyapp.local/chart.umd.min.js"))
    }
}
