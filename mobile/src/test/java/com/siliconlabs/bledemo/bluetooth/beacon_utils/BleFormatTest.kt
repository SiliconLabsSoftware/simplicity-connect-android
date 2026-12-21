package com.siliconlabs.bledemo.bluetooth.beacon_utils

import org.junit.Assert.assertEquals
import org.junit.Test

class BleFormatTest {
    @Test
    fun bytesToHex_usesUppercaseWithoutSeparators() {
        assertEquals("000AFF", BleFormat.bytesToHex(byteArrayOf(0x00, 0x0A, 0xFF.toByte())))
        assertEquals("", BleFormat.bytesToHex(byteArrayOf()))
    }
}
