package com.siliconlabs.bledemo.features.configure.gatt_configurator.utils

import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Property
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GattUtilsTest {
    @Test
    fun assignedNumbersIncludeBatteryServiceAndBatteryLevel() {
        val battery = GattUtils.get16BitServices().single { it.identifier == 0x180F }
        val level = GattUtils.get16BitCharacteristics().single { it.identifier == 0x2A19 }
        val configuration = GattUtils.get16BitDescriptors().single { it.identifier == 0x2902 }

        assertEquals("Battery Service", battery.name)
        assertEquals("Battery Level", level.name)
        assertEquals("Client Characteristic Configuration", configuration.name)
    }

    @Test
    fun predefinedDescriptorsUseTheClientConfigurationAndReliableWriteValues() {
        val notify = GattUtils.getIndicateOrNotifyDescriptor()
        val reliableWrite = GattUtils.getReliableWriteDescriptor()

        assertEquals("2902", notify.uuid?.uuid)
        assertEquals(setOf(Property.READ, Property.WRITE), notify.properties.keys)
        assertEquals("0000", notify.value?.value)
        assertEquals("2900", reliableWrite.uuid?.uuid)
        assertEquals("0100", reliableWrite.value?.value)
        assertTrue(notify.isPredefined)
    }
}
