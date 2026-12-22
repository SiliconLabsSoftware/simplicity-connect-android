package com.siliconlabs.bledemo.features.configure.gatt_configurator.models

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class UuidTest {
    @Test
    fun sixteenBitUuid_formatsAndExpandsToTheBluetoothBase() {
        val uuid = Uuid("180d")
        assertEquals("0x180D", uuid.getAsFormattedText())
        assertEquals("180D", uuid.getAsFormattedText(withHexPrefix = false))
        assertEquals(
            UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"),
            uuid.getAs128BitUuid(),
        )
    }

    @Test
    fun oneHundredTwentyEightBitUuid_isLowercasedAndParsedAsIs() {
        val text = "12345678-1234-1234-1234-1234567890AB"
        val uuid = Uuid(text)
        assertEquals(text.lowercase(), uuid.getAsFormattedText())
        assertEquals(UUID.fromString(text), uuid.getAs128BitUuid())
    }
}
