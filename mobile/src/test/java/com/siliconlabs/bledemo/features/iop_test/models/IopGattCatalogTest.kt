package com.siliconlabs.bledemo.features.iop_test.models

import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class IopGattCatalogTest {
    @Test
    fun boardsMapCodesAndNamesToTheirOtaImages() {
        assertEquals(IopBoard.BRD_4181A, IopBoard.fromBoardCode(2))
        assertEquals("xG21", IopBoard.BRD_4181A.icName.text)
        assertEquals("iop-4181a-update.gbl", IopBoard.BRD_4181A.ota1FileName)
        assertEquals("iop-4181a.gbl", IopBoard.BRD_4181A.ota2FileName)
        assertEquals(IopBoard.BRD_4186B, IopBoard.fromBoardString("BRD4186B"))
        assertEquals(IopBoard.UNKNOWN, IopBoard.fromBoardCode(9))
        assertEquals(IopBoard.UNKNOWN, IopBoard.fromBoardString("BRD9999A"))
    }

    @Test
    fun characteristicBitsCollapseToReadWriteAndNotifyLabels() {
        val readWriteNotify =
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY
        assertEquals(
            listOf(IOPGattProperty.READ, IOPGattProperty.WRITE, IOPGattProperty.NOTIFY),
            IOPGattProperty.fromCharacteristicProperties(readWriteNotify),
        )

        val writeWithoutResponseAndIndicate =
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or
                BluetoothGattCharacteristic.PROPERTY_INDICATE
        assertEquals(
            listOf(IOPGattProperty.WRITE, IOPGattProperty.NOTIFY),
            IOPGattProperty.fromCharacteristicProperties(writeWithoutResponseAndIndicate),
        )
        assertEquals(emptyList<IOPGattProperty>(), IOPGattProperty.fromCharacteristicProperties(0))
    }

    @Test
    fun propertyBitsFollowTheEnumOrder() {
        val readAndNotify = (1 shl Common.PropertyType.READ.ordinal) or (1 shl Common.PropertyType.NOTIFY.ordinal)

        assertTrue(Common.isSetProperty(Common.PropertyType.READ, readAndNotify))
        assertTrue(Common.isSetProperty(Common.PropertyType.NOTIFY, readAndNotify))
        assertFalse(Common.isSetProperty(Common.PropertyType.WRITE, readAndNotify))
    }

    @Test
    fun catalogNamesCoverTheIopServicesAndCharacteristics() {
        val context = mockk<Context>(relaxed = true)

        assertEquals(
            "Generic Access Service",
            IOPGattReferenceCatalog.serviceName(
                UUID.fromString(CommonUUID.Service.UUID_GENERIC_ACCESS.toString()),
                context,
            ),
        )
        assertEquals(
            "IOP Test Version",
            IOPGattReferenceCatalog.characteristicName(
                UUID.fromString(CommonUUID.Characteristic.FIRMWARE_VERSION.toString()),
                context,
            ),
        )
        assertEquals(
            "IOP Test Read Only Length 255",
            IOPGattReferenceCatalog.characteristicName(
                UUID.fromString(CommonUUID.Characteristic.READ_ONLY_LENGTH_255.toString()),
                context,
            ),
        )
    }

    @Test
    fun repeatedExpertLinesCollapseAndMilestonesStaySeparate() {
        val first = IOPExpertLogEntry("10:00", "GATT", "Read", "55", "info")
        val repeat = IOPExpertLogEntry("10:01", "GATT", "Read", "55", "info")
        val differentDetail = IOPExpertLogEntry("10:02", "GATT", "Read", "00", "info")
        val milestone = IOPExpertLogEntry("10:03", "SCENARIO", "Read", "55", "info")

        assertTrue(first.canCollapseWith(repeat))
        assertFalse(first.canCollapseWith(differentDetail))
        assertTrue(milestone.isMilestone)
        assertFalse(milestone.canCollapseWith(repeat))
    }
}
