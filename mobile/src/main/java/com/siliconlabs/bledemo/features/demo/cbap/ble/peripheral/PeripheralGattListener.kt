package com.siliconlabs.bledemo.features.demo.cbap.ble.peripheral

import android.bluetooth.BluetoothDevice
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattCharacteristic

/** GATT server events for the peripheral Full role. */
interface PeripheralGattListener {
    fun onConnectionStatusChanged(
        isConnected: Boolean,
        device: BluetoothDevice,
    )

    fun onMtuChanged(mtu: Int)

    /** @return the ATT status to put in the Write Response. */
    fun onBatchCertClientWritten(value: ByteArray): Int

    fun onDeviceCertClientWritten(value: ByteArray): Int

    fun onSessionKeyClientWritten(value: ByteArray): Int

    fun onCentralSubscribed(characteristic: CBAPGattCharacteristic)

    fun onNotificationSent(
        device: BluetoothDevice,
        status: Int,
    )

    fun onCentralDigitalWrite(value: ByteArray)
}
