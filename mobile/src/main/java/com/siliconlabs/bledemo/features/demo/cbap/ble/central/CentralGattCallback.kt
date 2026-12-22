package com.siliconlabs.bledemo.features.demo.cbap.ble.central

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt

/** Listener for BLE GATT events in the central Full role. */
interface CentralGattListener {
    fun onConnected(device: BluetoothDevice)

    fun onDisconnected(device: BluetoothDevice)

    fun onServicesDiscovered(gatt: BluetoothGatt)

    fun onCertificateReceived(
        kind: String,
        length: Int,
    )

    fun onCertificateVerifyResult(status: Boolean)

    fun onSessionVerified()

    fun onPasskeyReady(
        device: BluetoothDevice,
        passkey: Int,
    )

    fun onAuthenticated(device: BluetoothDevice)

    fun onError(message: String)

    fun onLog(
        isDebug: Boolean,
        message: String,
    )
}
