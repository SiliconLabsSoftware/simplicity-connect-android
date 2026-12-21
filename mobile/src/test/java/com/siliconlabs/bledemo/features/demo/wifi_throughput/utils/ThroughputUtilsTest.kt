package com.siliconlabs.bledemo.features.demo.wifi_throughput.utils

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThroughputUtilsTest {
    @Test
    fun receiveModesAreDownloadsAndSendModesAreUploads() {
        assertTrue(ThroughputUtils.isThroughPutTypeDownload(0))
        assertTrue(ThroughputUtils.isThroughPutTypeDownload(2))
        assertTrue(ThroughputUtils.isThroughPutTypeDownload(4))
        assertFalse(ThroughputUtils.isThroughPutTypeDownload(1))
        assertFalse(ThroughputUtils.isThroughPutTypeDownload(3))
        assertFalse(ThroughputUtils.isThroughPutTypeDownload(5))
        assertFalse(ThroughputUtils.isThroughPutTypeDownload(9))
    }

    @Test
    fun titlesComeFromResourcesAndUnknownKeysStayBlank() {
        val context = mockk<Context>()
        every { context.getString(any()) } returns "TCP receive"

        assertEquals("TCP receive", ThroughputUtils.getTitle(0, context))
        assertEquals("Nothing", ThroughputUtils.getTitle(8, context))
    }
}
