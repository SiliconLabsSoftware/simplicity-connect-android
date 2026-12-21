package com.siliconlabs.bledemo.features.demo.cbap.ble.common.values

import android.bluetooth.BluetoothGattCharacteristic

interface ValueFactory<T> {
    fun create(value: BluetoothGattCharacteristic): T
}

