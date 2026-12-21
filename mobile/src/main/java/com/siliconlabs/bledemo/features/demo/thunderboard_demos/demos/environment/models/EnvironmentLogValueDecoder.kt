package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.models

import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.model.HallState
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.model.TemperatureScale
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.utils.PreferenceManager
import com.siliconlabs.bledemo.utils.Converters
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

object EnvironmentLogValueDecoder {
    private val environmentCharacteristicUuids =
        setOf(
            GattCharacteristic.EnvironmentTemperature.uuid,
            GattCharacteristic.Humidity.uuid,
            GattCharacteristic.Pressure.uuid,
            GattCharacteristic.SoundLevel.uuid,
            GattCharacteristic.UvIndex.uuid,
            GattCharacteristic.AmbientLightReact.uuid,
            GattCharacteristic.AmbientLightSense.uuid,
            GattCharacteristic.CO2Reading.uuid,
            GattCharacteristic.TVOCReading.uuid,
            GattCharacteristic.HallFieldStrength.uuid,
            GattCharacteristic.HallState.uuid,
        )

    fun isEnvironmentCharacteristic(uuid: UUID): Boolean = uuid in environmentCharacteristicUuids

    fun formatValue(
        context: Context,
        characteristicUuid: UUID,
        value: ByteArray?,
    ): String? {
        if (value == null || value.isEmpty()) return null
        val gattCharacteristic = GattCharacteristic.fromUuid(characteristicUuid) ?: return null
        return when (gattCharacteristic) {
            GattCharacteristic.EnvironmentTemperature -> formatTemperature(context, value)

            GattCharacteristic.Humidity -> formatHumidity(value)

            GattCharacteristic.Pressure -> formatPressure(value)

            GattCharacteristic.SoundLevel -> formatSoundLevel(value)

            GattCharacteristic.UvIndex -> formatUvIndex(value)

            GattCharacteristic.AmbientLightReact,
            GattCharacteristic.AmbientLightSense,
            -> formatAmbientLight(value)

            GattCharacteristic.CO2Reading -> formatCo2(value)

            GattCharacteristic.TVOCReading -> formatTvoc(value)

            GattCharacteristic.HallFieldStrength -> formatHallStrength(value)

            GattCharacteristic.HallState -> formatHallState(context, value)

            else -> null
        }
    }

    fun formatBoardValueLine(
        context: Context,
        characteristicUuid: UUID,
        value: ByteArray?,
    ): String? {
        if (value == null || value.isEmpty()) return null
        val gattCharacteristic = GattCharacteristic.fromUuid(characteristicUuid) ?: return null
        if (gattCharacteristic.format == BluetoothGattCharacteristic.FORMAT_UINT32 &&
            gattCharacteristic != GattCharacteristic.Pressure
        ) {
            return null
        }
        val raw = readRawInt16(value) ?: return null
        val display = formatValue(context, characteristicUuid, value) ?: return null
        return context.getString(
            R.string.activity_log_environment_board_value,
            raw,
            display,
        )
    }

    private fun formatTemperature(
        context: Context,
        value: ByteArray,
    ): String {
        val raw = readRawInt16(value) ?: return ""
        val celsius = raw / 100.0
        val scale = PreferenceManager(context).retrievePreferences().scale
        return if (scale == TemperatureScale.FAHRENHEIT) {
            val fahrenheit = celsius * 9.0 / 5.0 + 32.0
            String.format(Locale.US, "%.1f°F", fahrenheit)
        } else {
            String.format(Locale.US, "%.1f°C", celsius)
        }
    }

    private fun formatHumidity(value: ByteArray): String {
        val raw = readRawUInt16(value) ?: return ""
        val humidity = raw / 100.0
        return String.format(Locale.US, "%.0f%%", humidity)
    }

    private fun formatPressure(value: ByteArray): String {
        val raw = Converters.calculateLongValue(value, false)
        val pressure = raw / 1000.0
        return String.format(Locale.US, "%.0f mbar", pressure)
    }

    private fun formatSoundLevel(value: ByteArray): String {
        val raw = readRawInt16(value) ?: return ""
        val sound = raw / 100.0
        return String.format(Locale.US, "%.0f dB", sound)
    }

    private fun formatUvIndex(value: ByteArray): String {
        val raw = readRawUInt16(value) ?: return ""
        return raw.toString()
    }

    private fun formatAmbientLight(value: ByteArray): String {
        val raw = Converters.calculateLongValue(value, false)
        val lux = (raw / 100.0).roundToInt()
        return "$lux lx"
    }

    private fun formatCo2(value: ByteArray): String {
        val raw = readRawUInt16(value) ?: return ""
        return "$raw ppm"
    }

    private fun formatTvoc(value: ByteArray): String {
        val raw = readRawUInt16(value) ?: return ""
        return "$raw ppb"
    }

    private fun formatHallStrength(value: ByteArray): String {
        val raw = readRawInt32(value) ?: return ""
        return "$raw uT"
    }

    private fun formatHallState(
        context: Context,
        value: ByteArray,
    ): String {
        val raw = value.firstOrNull()?.toInt()?.and(0xFF) ?: return ""
        return when (raw) {
            HallState.OPENED.value -> context.getString(R.string.environment_hall_state_opened)
            HallState.TAMPERED.value -> context.getString(R.string.environment_hall_state_tampered)
            HallState.CLOSED.value -> context.getString(R.string.environment_hall_state_closed)
            else -> raw.toString()
        }
    }

    private fun readRawInt16(value: ByteArray): Int? {
        if (value.size < 2) return null
        val low = value[0].toInt() and 0xFF
        val high = value[1].toInt() and 0xFF
        var combined = (high shl 8) or low
        if (combined and 0x8000 != 0) {
            combined = combined or -0x10000
        }
        return combined
    }

    private fun readRawUInt16(value: ByteArray): Int? {
        if (value.size < 2) return null
        val low = value[0].toInt() and 0xFF
        val high = value[1].toInt() and 0xFF
        return (high shl 8) or low
    }

    private fun readRawInt32(value: ByteArray): Int? {
        if (value.size < 4) return readRawInt16(value)
        val low = value[0].toInt() and 0xFF
        val midLow = value[1].toInt() and 0xFF
        val midHigh = value[2].toInt() and 0xFF
        val high = value[3].toInt() and 0xFF
        return (high shl 24) or (midHigh shl 16) or (midLow shl 8) or low
    }
}
