package com.siliconlabs.bledemo.features.demo.cbap.ble.common.values

import android.bluetooth.BluetoothGattCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.values.ValueFactory

/**
 * The plain byte array of the characteristic.
 */
class ByteArrayValue {
    class Factory : ValueFactory<ByteArray> {
        override fun create(value: BluetoothGattCharacteristic): ByteArray {
            return value.value
        }
    }
}

