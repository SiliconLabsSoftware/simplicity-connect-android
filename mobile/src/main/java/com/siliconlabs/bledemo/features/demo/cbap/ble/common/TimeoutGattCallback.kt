package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.bluetooth.BluetoothGattCallback

abstract class TimeoutGattCallback : BluetoothGattCallback() {
    open fun onTimeout() {}
}

