package com.siliconlabs.bledemo.bluetooth.parsing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanRecordParserTest {
    @Test
    fun getAdvertisements_parsesFlagsLocalNameTxPowerAndServices() {
        val record =
            byteArrayOf(
                0x02,
                0x01,
                0x06,
                0x03,
                0x09,
                'S'.code.toByte(),
                'i'.code.toByte(),
                0x02,
                0x0A,
                (-4).toByte(),
                0x03,
                0x03,
                0x0F,
                0x18,
            )

        val ads = ScanRecordParser.getAdvertisements(record)

        assertEquals(4, ads.size)
        assertEquals(
            "Flags&&0x06: LE General Discoverable Mode, BR/EDR Not Supported",
            ads[0],
        )
        assertEquals("Complete Local Name&&Si", ads[1])
        assertEquals("TX Power Level&&-4 dBm", ads[2])
        assertEquals(
            "Complete List of 16-bit Service Class UUIDs&&0x180F - Battery Service",
            ads[3],
        )
    }

    @Test
    fun getAdvertisements_reportsManufacturerDataInLittleEndianCompanyCode() {
        val record = byteArrayOf(0x04, 0xFF.toByte(), 0x4C, 0x00, 0x01)
        val ads = ScanRecordParser.getAdvertisements(record)
        assertEquals(
            "Manufacturer Specific Data&&Company Code: 0x004C<br/>Data: 0x01",
            ads.single(),
        )
    }

    @Test
    fun getAdvertisements_reportsOddLengthServiceListAsAParsingError() {
        val record = byteArrayOf(0x02, 0x03, 0x0F)
        val ads = ScanRecordParser.getAdvertisements(record)
        assertEquals(
            "Complete List of 16-bit Service Class UUIDs&&PARSING ERROR: 0x0F",
            ads.single(),
        )
    }

    @Test
    fun getAdvertisements_returnsEmptyForNullOrEmptyRecord() {
        assertTrue(ScanRecordParser.getAdvertisements(null).isEmpty())
        assertTrue(ScanRecordParser.getAdvertisements(byteArrayOf()).isEmpty())
    }

    @Test
    fun getRawAdvertisingDate_keepsTheOriginalBytesAsHex() {
        val record = byteArrayOf(0x02, 0x01, 0x06)
        assertEquals("020106", ScanRecordParser.getRawAdvertisingDate(record))
    }
}
