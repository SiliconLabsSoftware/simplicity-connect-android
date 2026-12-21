package com.siliconlabs.bledemo.features.demo.channel_sounding.services

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic

/**
 * Optional hook for logging central GATT requests from the reflector foreground service.
 */
interface ReflectorGattActivityLogNotifier {
    fun onDiscoverServicesRequested(deviceAddress: String)

    fun onReadRequested(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    )

    fun onEnableNotificationsRequested(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    )
}
