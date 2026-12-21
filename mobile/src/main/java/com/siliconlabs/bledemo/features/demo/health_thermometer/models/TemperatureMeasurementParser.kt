package com.siliconlabs.bledemo.features.demo.health_thermometer.models

import com.siliconlabs.bledemo.bluetooth.parsing.Common
import java.util.Locale
import kotlin.math.round

object TemperatureMeasurementParser {
    data class ParsedTemperature(
        val celsius: Double,
        val fahrenheit: Double,
    )

    fun parse(bytes: ByteArray?): ParsedTemperature? {
        if (bytes == null || bytes.size < 5) return null
        val flags = bytes[0].toInt() and 0xFF
        val isFahrenheit = flags and 0x01 != 0
        val temperature = Common.readFloat(bytes, 1, 3).toDouble()
        if (!temperature.isFinite()) return null
        val celsius =
            if (isFahrenheit) {
                TemperatureReading.fahrenheitToCelsius(temperature)
            } else {
                temperature
            }
        val fahrenheit =
            if (isFahrenheit) {
                temperature
            } else {
                TemperatureReading.celsiusToFahrenheit(temperature)
            }
        return ParsedTemperature(celsius, fahrenheit)
    }

    fun formatLogValue(bytes: ByteArray?): String? {
        val parsed = parse(bytes) ?: return null
        val celsius = roundToTenth(parsed.celsius)
        val fahrenheit = roundToTenth(parsed.fahrenheit)
        return String.format(
            Locale.US,
            "%.1f °C / %.1f °F",
            celsius,
            fahrenheit,
        )
    }

    private fun roundToTenth(value: Double): Double = round(value * 10) / 10
}
