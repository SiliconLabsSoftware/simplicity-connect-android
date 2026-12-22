package com.siliconlabs.bledemo.features.demo.esl_demo.model

import android.bluetooth.BluetoothAdapter
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EslTagParsingTest {
    @Before
    fun setUp() {
        mockkStatic(BluetoothAdapter::class)
        every { BluetoothAdapter.checkBluetoothAddress(any()) } answers {
            firstArg<String>().matches(Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}"))
        }
    }

    @After
    fun tearDown() {
        unmockkStatic(BluetoothAdapter::class)
    }

    @Test
    fun aQrCodeSplitsIntoCommandAddressTypeAndPasscode() {
        val shortCode = QrCodeData.decode("connect")
        val fullCode = QrCodeData.decode("connect aa:bb:cc:dd:ee:ff public 123456")

        assertEquals("connect", shortCode.command)
        assertEquals("unknown", shortCode.address)
        assertEquals("aa:bb:cc:dd:ee:ff", fullCode.address)
        assertEquals("public", fullCode.addressType)
        assertEquals(123456, fullCode.passcode)
        assertTrue(fullCode.isValid())
        assertFalse(QrCodeData.decode("ping AA:BB:CC:DD:EE:FF").isValid())
    }

    @Test
    fun tagInfoReadsTheIdImageCountAndAddress() {
        val raw = ByteArray(22)
        raw[0] = 4
        raw[1] = 3
        raw[2] = 1
        "AA:BB:CC:DD:EE:FF".toByteArray().copyInto(raw, destinationOffset = 3)
        raw[20] = 7
        raw[21] = 8

        val tag = TagInfo.parse(raw)

        assertEquals(4, tag.eslId)
        assertEquals(2, tag.maxImageIndex)
        assertEquals(1, tag.displayScreensNumber)
        assertEquals("AA:BB:CC:DD:EE:FF", tag.bleAddress)
        assertEquals(listOf(7 or (8 shl 8)), tag.sensorInfo)
        assertFalse(tag.isLedOn)
    }

    @Test
    fun aPingWithTheBasicStateMarkerReadsTheLedBit() {
        val ping = PingInfo.parse(byteArrayOf(7, 1, 0x10, 0x04, 2))
        val rejected = PingInfo.parse(byteArrayOf(7, 1, 0x00, 0x04, 2))

        assertEquals(7, ping.eslId)
        assertEquals(1, ping.groupId)
        assertTrue(ping.activeLed)
        assertEquals(2, ping.ledIndex)
        assertFalse(rejected.activeLed)
        assertEquals(0, rejected.ledIndex)
    }
}
