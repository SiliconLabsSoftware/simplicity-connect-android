package com.siliconlabs.bledemo.common.views

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.button.MaterialButton
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo

class ActionButton(
    context: Context,
    attrs: AttributeSet,
) : MaterialButton(context, attrs) {
    fun setActionButtonState(connectionState: BluetoothDeviceInfo.ConnectionState) {
        when (connectionState) {
            BluetoothDeviceInfo.ConnectionState.CONNECTING -> {
                isEnabled = true
                isClickable = false
                isFocusable = false
            }

            else -> {
                isEnabled = true
                isClickable = true
                isFocusable = true
            }
        }
    }
}
