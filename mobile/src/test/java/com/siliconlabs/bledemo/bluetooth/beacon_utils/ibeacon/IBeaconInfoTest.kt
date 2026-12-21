package com.siliconlabs.bledemo.bluetooth.beacon_utils.ibeacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IBeaconInfoTest {
    @Test
    fun getIBeaconInfo_readsUuidMajorMinorAndPower() {
        val uuid =
            byteArrayOf(
                0x01,
                0x02,
                0x03,
                0x04,
                0x05,
                0x06,
                0x07,
                0x08,
                0x09,
                0x0A,
                0x0B,
                0x0C,
                0x0D,
                0x0E,
                0x0F,
                0x10,
            )
        val record = ByteArray(30)
        record[0] = 0x02
        record[1] = 0x01
        record[2] = 0x06
        record[3] = 0x1A
        record[4] = 0xFF.toByte()
        record[5] = 0x4C
        record[6] = 0x00
        record[7] = 0x02
        record[8] = 0x15
        uuid.copyInto(record, destinationOffset = 9)
        record[25] = 0x00
        record[26] = 0x0A
        record[27] = 0x00
        record[28] = 0x14
        record[29] = (-59).toByte()

        val info = IBeaconInfo.getIBeaconInfo(record)

        assertEquals("01020304-0506-0708-090A-0B0C0D0E0F10", info!!.uuid)
        assertEquals(10, info.major)
        assertEquals(20, info.minor)
        assertEquals(-59, info.power)
    }

    @Test
    fun getIBeaconInfo_returnsNullWhenTheBeaconPatternIsMissing() {
        assertNull(IBeaconInfo.getIBeaconInfo(ByteArray(16)))
    }
}
