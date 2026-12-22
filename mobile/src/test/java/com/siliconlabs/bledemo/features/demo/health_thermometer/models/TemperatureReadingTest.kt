package com.siliconlabs.bledemo.features.demo.health_thermometer.models

import android.bluetooth.BluetoothGattCharacteristic
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TemperatureReadingTest {
    @Test
    fun temperatureIsClampedToTheScaleRange() {
        val high = TemperatureReading(TemperatureReading.Type.CELSIUS, 80.0, 0)
        val low = TemperatureReading(TemperatureReading.Type.FAHRENHEIT, 10.0, 0)
        val inside = TemperatureReading(TemperatureReading.Type.CELSIUS, 36.6, 0)

        assertEquals(50.0, high.normalizedTemperature, 0.001)
        assertEquals(32.0, low.normalizedTemperature, 0.001)
        assertEquals(36.6, inside.normalizedTemperature, 0.001)
        assertEquals(50f, TemperatureReading.Type.CELSIUS.getRange(), 0.001f)
    }

    @Test
    fun conversionSwitchesBetweenCelsiusAndFahrenheit() {
        val celsius = TemperatureReading(TemperatureReading.Type.CELSIUS, 0.0, 0)
        val fahrenheit = TemperatureReading(TemperatureReading.Type.FAHRENHEIT, 32.0, 0)

        assertEquals(32.0, celsius.getTemperature(TemperatureReading.Type.FAHRENHEIT), 0.001)
        assertEquals(0.0, fahrenheit.getTemperature(TemperatureReading.Type.CELSIUS), 0.001)
        assertEquals(0.0, celsius.getTemperature(TemperatureReading.Type.CELSIUS), 0.001)
    }

    @Test
    fun theClockUsesHoursAndMinutesFromTheReadingTime() {
        val time = 1_700_000_000_000L
        val reading = TemperatureReading(TemperatureReading.Type.CELSIUS, 36.6, time)
        val expected = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(time))

        assertEquals(expected, reading.getFormattedTime())
    }

    @Test
    fun aFahrenheitFlagSelectsFahrenheitAndAPlainFlagSelectsCelsius() {
        val fahrenheit = TemperatureReading.fromCharacteristic(reading(flags = 0x01, temperature = 98.6f))
        val celsius = TemperatureReading.fromCharacteristic(reading(flags = 0x00, temperature = 36.5f))

        assertEquals(TemperatureReading.Type.FAHRENHEIT, fahrenheit.type)
        assertEquals(98.6, fahrenheit.temperature, 0.001)
        assertEquals(TemperatureReading.Type.CELSIUS, celsius.type)
        assertEquals(36.5, celsius.temperature, 0.001)
    }

    private fun reading(
        flags: Int,
        temperature: Float,
    ): BluetoothGattCharacteristic =
        mockk<BluetoothGattCharacteristic>().also {
            every { it.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns flags
            every { it.getFloatValue(BluetoothGattCharacteristic.FORMAT_FLOAT, 1) } returns temperature
        }
}
