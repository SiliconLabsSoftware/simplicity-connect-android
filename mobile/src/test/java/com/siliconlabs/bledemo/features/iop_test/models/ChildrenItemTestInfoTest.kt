package com.siliconlabs.bledemo.features.iop_test.models

import android.bluetooth.BluetoothGattCharacteristic
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ChildrenItemTestInfoTest {
    @Test
    fun comparisonChecksTheLengthAndTheFirstAndLastBytes() {
        val child = child()

        assertTrue(child.compareValueCharacteristic("55 01 02", "55 FF 02"))
        assertFalse(child.compareValueCharacteristic("55 01", "55 01 02"))
        assertFalse(child.compareValueCharacteristic("55 01 03", "66 01 03"))
    }

    @Test
    fun aSuccessfulReadMarksTheChildPassed() {
        val child = child()
        child.statusRead = 0

        child.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.READ_ONLY_LENGTH_1, byteArrayOf(0x00)))

        assertTrue(child.statusChildrenTest)
        assertEquals("", child.getValueErrorLog())
        assertEquals("N/A", ChildrenItemTestInfo(2, "", "other", "Read").getValueErrorLog())
    }

    @Test
    fun aRejectedReadKeepsTheGattErrorName() {
        val child = child()
        child.statusRead = 0x000A

        child.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.READ_ONLY_LENGTH_255, byteArrayOf()))

        assertFalse(child.statusChildrenTest)
        assertEquals("GATT NOT FOUND", child.getValueErrorLog())
    }

    @Test
    fun aSuccessfulWritePassesAndANotifyMustMatch55Within300ms() {
        val write = child()
        write.statusWrite = 0
        write.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.WRITE_ONLY_LENGTH_1, byteArrayOf()))
        assertTrue(write.statusChildrenTest)

        val notify = child()
        notify.startTimeTest = 1_000
        notify.endTimeTest = 1_200
        notify.setDataAndCompareResult(
            characteristic(CommonUUID.Characteristic.NOTIFICATION_LENGTH_1, byteArrayOf(0x55)),
        )
        assertTrue(notify.statusChildrenTest)
        assertTrue(notify.getValueErrorLog().contains("200ms"))
        assertTrue(notify.getValueErrorLog().contains("300ms"))

        val late = child()
        late.startTimeTest = 0
        late.endTimeTest = 301
        late.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.INDICATE_LENGTH_1, byteArrayOf(0x55)))
        assertFalse(late.statusChildrenTest)
    }

    @Test
    fun variableLengthPassesWhenTheTwoReadsAre55AndFour66sInEitherOrder() {
        val child = child()
        child.statusRead = 0
        child.setDataAndCompareResult(
            characteristic(CommonUUID.Characteristic.IOP_TEST_LENGTH_VARIABLE_4, byteArrayOf(0x66, 0x66, 0x66, 0x66)),
        )
        assertFalse(child.statusChildrenTest)

        child.setDataAndCompareResult(
            characteristic(CommonUUID.Characteristic.IOP_TEST_LENGTH_VARIABLE_4, byteArrayOf(0x55)),
        )

        assertTrue(child.statusChildrenTest)
        assertEquals(listOf("66 66 66 66", "55"), child.getLstValueItemTest())
    }

    @Test
    fun lengthOneReadWritePassesOnlyWhenTheWrittenValueIs55() {
        val child = child()
        child.statusWrite = 0
        child.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.IOP_TEST_LENGTH_1, byteArrayOf(0x55)))
        assertTrue(child.statusChildrenTest)

        val mismatch = child()
        mismatch.statusWrite = 0
        mismatch.setDataAndCompareResult(characteristic(CommonUUID.Characteristic.IOP_TEST_LENGTH_1, byteArrayOf(0x00)))
        assertFalse(mismatch.statusChildrenTest)
        assertEquals("00", mismatch.getValueErrorLog())
    }

    private fun child(name: String = "case"): ChildrenItemTestInfo = ChildrenItemTestInfo(1, "", name, "Read")

    private fun characteristic(
        uuid: CommonUUID.Characteristic,
        value: ByteArray,
    ): BluetoothGattCharacteristic =
        mockk<BluetoothGattCharacteristic>().also {
            every { it.uuid } returns UUID.fromString(uuid.toString())
            every { it.value } returns value
        }
}
