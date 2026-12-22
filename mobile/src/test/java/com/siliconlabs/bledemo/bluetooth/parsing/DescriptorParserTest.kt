package com.siliconlabs.bledemo.bluetooth.parsing

import android.bluetooth.BluetoothGattDescriptor
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class DescriptorParserTest {
    @Test
    fun clientConfigurationNamesNotificationAndIndicationBits() {
        assertEquals(
            "Notifications enabled, Indications disabled",
            format("00002902-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01)),
        )
        assertEquals(
            "Notifications disabled, Indications enabled",
            format("00002902-0000-1000-8000-00805f9b34fb", byteArrayOf(0x02)),
        )
    }

    @Test
    fun extendedPropertiesUserTextAndEnvironmentalLogicAreDecoded() {
        assertEquals(
            "Reliable Write enabled, Writable Auxiliaries disabled",
            format("00002900-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01)),
        )
        assertEquals(
            "Battery",
            format("00002901-0000-1000-8000-00805f9b34fb", "Battery".toByteArray()),
        )
        assertEquals(
            "Boolean OR",
            format("0000290b-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01)),
        )
        assertEquals(
            "Broadcasts enabled",
            format("00002903-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01)),
        )
    }

    @Test
    fun rangesReportsAndUnknownPayloadsStayInHex() {
        assertEquals(
            "Lower inclusive value: 0x0102\nUpper inclusive value: 0x0304",
            format("00002906-0000-1000-8000-00805f9b34fb", byteArrayOf(0x01, 0x02, 0x03, 0x04)),
        )
        assertEquals(
            "Report ID: 0x0A\nReport Type: 0x01",
            format("00002908-0000-1000-8000-00805f9b34fb", byteArrayOf(0x0A, 0x01)),
        )
        assertEquals(
            "Unknown value: 0x09",
            format("0000290b-0000-1000-8000-00805f9b34fb", byteArrayOf(0x09)),
        )
        assertEquals("", format("00002902-0000-1000-8000-00805f9b34fb", byteArrayOf()))
        assertEquals("7", format("00002909-0000-1000-8000-00805f9b34fb", byteArrayOf(0x07)))
    }

    private fun format(
        uuid: String,
        value: ByteArray,
    ): String {
        val descriptor = mockk<BluetoothGattDescriptor>()
        every { descriptor.uuid } returns UUID.fromString(uuid)
        every { descriptor.value } returns value
        return DescriptorParser(descriptor).getFormattedValue()
    }
}
