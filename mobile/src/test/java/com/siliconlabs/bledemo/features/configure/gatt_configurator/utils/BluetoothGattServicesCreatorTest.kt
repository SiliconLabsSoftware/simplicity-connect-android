package com.siliconlabs.bledemo.features.configure.gatt_configurator.utils

import android.bluetooth.BluetoothGattCharacteristic
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Characteristic
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.GattServer
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Property
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Service
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Uuid
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Value
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothGattServicesCreatorTest {
    @Test
    fun aSavedServerBecomesOneBluetoothServicePerModelService() {
        val batteryLevel =
            Characteristic(
                name = "Battery Level",
                uuid = Uuid("2A19"),
                properties = hashMapOf(Property.READ to hashSetOf()),
                value = Value("64", Value.Type.HEX, 1),
            )
        val battery =
            Service(
                name = "Battery",
                uuid = Uuid("180F"),
                type = Service.Type.PRIMARY,
                characteristics = arrayListOf(batteryLevel),
            )

        val services =
            BluetoothGattServicesCreator.getBluetoothGattServices(
                GattServer(name = "Demo", services = arrayListOf(battery)),
            )

        assertEquals(1, services.size)
        assertEquals(BluetoothGattCharacteristic.PROPERTY_READ, batteryLevel.getBluetoothGattProperties())
        assertEquals("64", batteryLevel.value?.value)
    }
}
