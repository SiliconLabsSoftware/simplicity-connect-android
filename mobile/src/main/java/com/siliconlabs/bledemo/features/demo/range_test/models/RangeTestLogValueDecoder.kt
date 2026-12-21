package com.siliconlabs.bledemo.features.demo.range_test.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import java.util.Locale
import java.util.UUID

object RangeTestLogValueDecoder {
    private val suppressedNotificationUuids =
        setOf(
            GattCharacteristic.RangeTestPacketsSend.uuid,
            GattCharacteristic.RangeTestPacketsReceived.uuid,
            GattCharacteristic.RangeTestPacketsCount.uuid,
            GattCharacteristic.RangeTestPER.uuid,
            GattCharacteristic.RangeTestMA.uuid,
        )

    fun isSuppressedDataCharacteristic(uuid: UUID): Boolean = uuid in suppressedNotificationUuids

    fun characteristicLabel(
        context: Context,
        characteristic: GattCharacteristic,
    ): String =
        when (characteristic) {
            GattCharacteristic.RangeTestIsRunning -> context.getString(R.string.activity_log_range_test_is_running)
            GattCharacteristic.RangeTestRadioMode -> context.getString(R.string.activity_log_range_test_radio_mode)
            GattCharacteristic.RangeTestTxPower -> context.getString(R.string.activity_log_range_test_tx_power)
            GattCharacteristic.RangeTestPayload -> context.getString(R.string.activity_log_range_test_payload)
            GattCharacteristic.RangeTestMaSize -> context.getString(R.string.activity_log_range_test_ma_size)
            GattCharacteristic.RangeTestChannel -> context.getString(R.string.activity_log_range_test_channel)
            GattCharacteristic.RangeTestPacketsRequired -> context.getString(R.string.activity_log_range_test_packets_required)
            GattCharacteristic.RangeTestSourceId -> context.getString(R.string.activity_log_range_test_source_id)
            GattCharacteristic.RangeTestDestinationId -> context.getString(R.string.activity_log_range_test_destination_id)
            GattCharacteristic.RangeTestLog -> context.getString(R.string.activity_log_range_test_uart_log)
            GattCharacteristic.RangePhyConfig -> context.getString(R.string.activity_log_range_test_phy_config)
            else -> characteristic.name
        }

    fun formatModeValue(
        context: Context,
        value: ByteArray?,
    ): String {
        val code = value?.firstOrNull()?.toInt()?.and(0xFF) ?: return formatHex(value)
        val mode = runCatching { RangeTestMode.fromCode(code) }.getOrNull()
        return when (mode) {
            RangeTestMode.Tx -> context.getString(R.string.activity_log_range_test_mode_tx)
            RangeTestMode.Rx -> context.getString(R.string.activity_log_range_test_mode_rx)
            null -> formatHex(value)
        }
    }

    fun formatRunningValue(
        context: Context,
        value: ByteArray?,
    ): String {
        val running = value?.firstOrNull()?.toInt()?.and(0xFF) == 1
        return if (running) {
            context.getString(R.string.activity_log_range_test_running_on)
        } else {
            context.getString(R.string.activity_log_range_test_running_off)
        }
    }

    fun formatHex(value: ByteArray?): String {
        if (value == null || value.isEmpty()) return "0x"
        return value
            .joinToString("") { byte ->
                String.format(Locale.US, "%02X", byte)
            }.let { "0x$it" }
    }
}
