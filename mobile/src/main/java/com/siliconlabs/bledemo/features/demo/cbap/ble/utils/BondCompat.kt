package com.siliconlabs.bledemo.features.demo.cbap.ble.utils

import android.bluetooth.BluetoothDevice
import timber.log.Timber

/** Hidden platform API. Normal apps cannot remove a bond any other way. */
object BondCompat {
    fun remove(device: BluetoothDevice): Boolean {
        return try {
            val method = device.javaClass.getMethod("removeBond")
            val removed = method.invoke(device) as? Boolean ?: false
            Timber.i("[CBAP] removeBond ${device.address} -> $removed")
            removed
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] removeBond failed")
            false
        }
    }
}
