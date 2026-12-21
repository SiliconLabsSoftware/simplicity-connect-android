package com.siliconlabs.bledemo.features.demo.throughput.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.throughput.utils.Converter
import com.siliconlabs.bledemo.utils.Converters
import java.util.Locale
import java.util.UUID

object ThroughputLogValueDecoder {
    fun isSuppressedDataCharacteristic(characteristicUuid: UUID): Boolean {
        val characteristic = GattCharacteristic.fromUuid(characteristicUuid) ?: return false
        return characteristic == GattCharacteristic.ThroughputNotifications ||
            characteristic == GattCharacteristic.ThroughputIndications
    }

    fun isThroughputCharacteristic(characteristicUuid: UUID): Boolean =
        GattCharacteristic.fromUuid(characteristicUuid) in THROUGHPUT_CHARACTERISTICS

    fun isThroughputResultCharacteristic(characteristicUuid: UUID): Boolean =
        GattCharacteristic.fromUuid(characteristicUuid) == GattCharacteristic.ThroughputResult

    fun valueText(
        context: Context,
        characteristicUuid: UUID,
        value: ByteArray?,
    ): String? {
        if (value == null || value.isEmpty()) return null
        return when (GattCharacteristic.fromUuid(characteristicUuid)) {
            GattCharacteristic.ThroughputPhyStatus -> {
                context.getString(Converter.getPhyStatus(value[0]).stringResId)
            }

            GattCharacteristic.ThroughputConnectionInterval -> {
                Converter.getInterval(value).toString().plus(context.getString(R.string.throughput_ms))
            }

            GattCharacteristic.ThroughputSlaveLatency -> {
                Converter.getLatency(value).toString().plus(context.getString(R.string.throughput_ms))
            }

            GattCharacteristic.ThroughputSupervisionTimeout -> {
                Converter.getSupervisionTimeout(value).toString().plus(context.getString(R.string.throughput_ms))
            }

            GattCharacteristic.ThroughputPduSize -> {
                context.getString(R.string.throughput_n_bytes, Converter.getPduValue(value[0]))
            }

            GattCharacteristic.ThroughputMtuSize -> {
                context.getString(R.string.throughput_n_bytes, Converter.getMtuValue(value[0]))
            }

            GattCharacteristic.ThroughputTransmissionOn -> {
                if (value[0] == 1.toByte()) {
                    context.getString(R.string.activity_log_throughput_test_active)
                } else {
                    context.getString(R.string.activity_log_throughput_test_inactive)
                }
            }

            GattCharacteristic.ThroughputResult -> {
                formatResultHexValue(value)
            }

            else -> {
                null
            }
        }
    }

    fun formatResultHexValue(value: ByteArray?): String {
        if (value == null || value.isEmpty()) return "0x??"
        return "0x" + Converters.bytesToHex(value).lowercase(Locale.US)
    }

    fun formatThroughputKbps(speedBitsPerSec: Int): String {
        val kbps = speedBitsPerSec / 1000.0
        return String.format(Locale.US, "%.2f kbps", kbps)
    }

    fun transmissionModeLabel(
        context: Context,
        notifications: Boolean,
    ): String =
        if (notifications) {
            context.getString(R.string.throughput_label_notifications)
        } else {
            context.getString(R.string.throughput_label_indications)
        }

    fun transmissionModeLabelOrNone(
        context: Context,
        notifications: Boolean?,
        testActive: Boolean,
    ): String {
        if (!testActive || notifications == null) {
            return context.getString(R.string.activity_log_throughput_mode_none)
        }
        return transmissionModeLabel(context, notifications)
    }

    fun directionLabel(
        context: Context,
        isUpload: Boolean,
    ): String =
        if (isUpload) {
            context.getString(R.string.activity_log_throughput_direction_phone_to_efr)
        } else {
            context.getString(R.string.activity_log_throughput_direction_efr_to_phone)
        }

    fun transmissionOnCharacteristicLabel(context: Context): String =
        context.getString(R.string.activity_log_throughput_transmission_on_characteristic)

    fun throughputResultCharacteristicLabel(context: Context): String = context.getString(R.string.throughput_result_characteristic_name)

    private val THROUGHPUT_CHARACTERISTICS =
        setOf(
            GattCharacteristic.ThroughputPhyStatus,
            GattCharacteristic.ThroughputConnectionInterval,
            GattCharacteristic.ThroughputSlaveLatency,
            GattCharacteristic.ThroughputSupervisionTimeout,
            GattCharacteristic.ThroughputPduSize,
            GattCharacteristic.ThroughputMtuSize,
            GattCharacteristic.ThroughputTransmissionOn,
            GattCharacteristic.ThroughputResult,
            GattCharacteristic.ThroughputNotifications,
            GattCharacteristic.ThroughputIndications,
        )
}
