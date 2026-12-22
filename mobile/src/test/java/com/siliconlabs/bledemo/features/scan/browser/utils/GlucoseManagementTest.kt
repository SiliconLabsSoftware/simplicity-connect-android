package com.siliconlabs.bledemo.features.scan.browser.utils

import android.bluetooth.BluetoothGattCharacteristic
import com.siliconlabs.bledemo.bluetooth.data_types.Characteristic
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class GlucoseManagementTest {
    @Test
    fun recordAccessAndCgmControlPointsMatchTheir16BitUuids() {
        assertTrue(
            GlucoseManagement.isRecordAccessControlPoint(characteristic("00002a52-0000-1000-8000-00805f9b34fb")),
        )
        assertTrue(
            GlucoseManagement.isCgmSpecificOpsControlPoint(characteristic("00002aac-0000-1000-8000-00805f9b34fb")),
        )
        assertFalse(
            GlucoseManagement.isRecordAccessControlPoint(characteristic("00002a19-0000-1000-8000-00805f9b34fb")),
        )
        assertFalse(GlucoseManagement.isRecordAccessControlPoint(null))
    }

    @Test
    fun numberOfRecordsResponseRequiresOpcodeFive() {
        val bluetooth = mockk<BluetoothGattCharacteristic>()
        every { bluetooth.uuid } returns UUID.fromString("00002a52-0000-1000-8000-00805f9b34fb")

        assertTrue(GlucoseManagement.isNumberOfRecordsResponse(bluetooth, byteArrayOf(0x05, 0x00)))
        assertFalse(GlucoseManagement.isNumberOfRecordsResponse(bluetooth, byteArrayOf(0x01, 0x00)))
        assertFalse(GlucoseManagement.isNumberOfRecordsResponse(null, byteArrayOf(0x05)))
    }

    @Test
    fun aZeroFilterByteDropsTheThirdOpcodeByte() {
        assertArrayEquals(byteArrayOf(0x01, 0x01), GlucoseManagement.updateValueToWrite(byteArrayOf(0x01, 0x01, 0x00)))
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x02),
            GlucoseManagement.updateValueToWrite(byteArrayOf(0x01, 0x01, 0x02, 0x03)),
        )
    }

    private fun characteristic(uuid: String): Characteristic {
        val id = UUID.fromString(uuid)
        return Characteristic(null, null, null, null, id)
    }
}
