package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.motion.models

import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import java.util.Locale
import java.util.UUID

object MotionLogValueDecoder {

    private val suppressedNotificationUuids = setOf(
        GattCharacteristic.Acceleration.uuid,
        GattCharacteristic.Orientation.uuid,
    )

    fun isSuppressedDataCharacteristic(uuid: UUID): Boolean {
        return uuid in suppressedNotificationUuids
    }

    fun isMotionDataCharacteristic(uuid: UUID): Boolean {
        return uuid in suppressedNotificationUuids
    }

    fun formatOrientationComponent(value: Float): String {
        return String.format(Locale.US, "%.1f", value)
    }

    fun formatAccelerationComponent(value: Float): String {
        return String.format(Locale.US, "%.3f", value)
    }
}
