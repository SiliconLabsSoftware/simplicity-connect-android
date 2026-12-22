package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.model.LedRGBState
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.viewmodels.BlinkyThunderboardViewModel
import java.util.Locale
import java.util.UUID

object BlinkyThunderboardLogValueDecoder {
    private val thunderboardIoDataUuids =
        setOf(
            GattCharacteristic.Digital.uuid,
            GattCharacteristic.RgbLeds.uuid,
            GattCharacteristic.BatteryLevel.uuid,
        )

    fun isThunderboardIoDataCharacteristic(uuid: UUID): Boolean = uuid in thunderboardIoDataUuids

    fun isThunderboardIoWriteCharacteristic(uuid: UUID): Boolean =
        uuid == GattCharacteristic.Digital.uuid || uuid == GattCharacteristic.RgbLeds.uuid

    fun formatDigitalNotifyLines(
        context: Context,
        value: ByteArray?,
    ): List<String> {
        if (value == null || value.isEmpty()) return emptyList()
        val mask = value[0].toInt() and 0xFF
        val lines =
            mutableListOf(
                context.getString(R.string.activity_log_thunderboard_btn_mask_label, formatMaskHex(mask)),
                context.getString(
                    R.string.activity_log_thunderboard_btn_state_line,
                    0,
                    buttonStateLabel(context, mask and BlinkyThunderboardViewModel.BUTTON_0_ON != 0),
                ),
                context.getString(
                    R.string.activity_log_thunderboard_btn_state_line,
                    1,
                    buttonStateLabel(context, mask and BlinkyThunderboardViewModel.BUTTON_1_ON != 0),
                ),
            )
        return lines
    }

    fun formatRgbLedWriteLines(
        context: Context,
        value: ByteArray?,
    ): List<String> {
        if (value == null || value.size < 4) return emptyList()
        val on = value[0].toInt() and 0xFF != 0
        val red = value[1].toInt() and 0xFF
        val green = value[2].toInt() and 0xFF
        val blue = value[3].toInt() and 0xFF
        return formatRgbLedLines(context, on, red, green, blue)
    }

    fun formatRgbColorSetLines(
        context: Context,
        state: LedRGBState,
    ): List<String> = formatRgbLedLines(context, state.on, state.red, state.green, state.blue)

    fun formatBtnStateLine(
        context: Context,
        buttonIndex: Int,
        pressed: Boolean,
    ): String =
        context.getString(
            R.string.activity_log_thunderboard_btn_state_line,
            buttonIndex,
            buttonStateLabel(context, pressed),
        )

    private fun formatRgbLedLines(
        context: Context,
        on: Boolean,
        red: Int,
        green: Int,
        blue: Int,
    ): List<String> {
        val lines = mutableListOf<String>()
        lines.add(
            context.getString(
                R.string.activity_log_thunderboard_rgb_led_label,
                if (on) {
                    context.getString(R.string.blinky_tb_on)
                } else {
                    context.getString(R.string.blinky_tb_off)
                },
            ),
        )
        lines.add(context.getString(R.string.activity_log_thunderboard_rgb_value_label, red, green, blue))
        if (!on) {
            lines.add(
                context.getString(
                    R.string.activity_log_value_label,
                    context.getString(R.string.activity_log_thunderboard_rgb_led_off_value),
                ),
            )
        }
        return lines
    }

    private fun buttonStateLabel(
        context: Context,
        pressed: Boolean,
    ): String =
        if (pressed) {
            context.getString(R.string.activity_log_value_pressed)
        } else {
            context.getString(R.string.activity_log_value_released)
        }

    private fun formatMaskHex(mask: Int): String = "0x${mask.toString(16).padStart(2, '0').uppercase(Locale.US)}"
}
