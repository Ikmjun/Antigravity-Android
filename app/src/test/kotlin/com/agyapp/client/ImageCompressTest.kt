package com.agyapp.client

import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCompressTest {

    @Test
    fun sampleSizeBoundsLongEdgeAtMost2048() {
        val origW = 4000
        val origH = 3000
        val sample = computeImageSampleSize(origW, origH, 2048)
        val outLongEdge = maxOf(origW / sample, origH / sample)
        assertTrue("Expected outLongEdge <= 2048, got $outLongEdge (sample=$sample)", outLongEdge <= 2048)
        assertTrue("Expected sample >= 2, got $sample", sample >= 2)
    }
}
