package com.siliconlabs.bledemo.features.demo.awsiot

import android.content.Context
import com.siliconlabs.bledemo.R
import org.json.JSONObject
import java.util.Locale

object AwsIotLogValueFormatter {
    fun formatSensorValue(
        context: Context,
        jsonObject: JSONObject,
    ): String? {
        val parts = mutableListOf<String>()

        val temperatureKey = context.getString(R.string.aws_temperature)
        val humidityKey = context.getString(R.string.aws_humidity)
        val ambientLightKey = context.getString(R.string.aws_ambient_light)
        val whiteLightKey = context.getString(R.string.aws_white_light)
        val accelerometerKey = context.getString(R.string.aws_accelerometer)
        val gyroKey = context.getString(R.string.aws_gyro)

        if (jsonObject.has(temperatureKey)) {
            val value = jsonObject.opt(temperatureKey)
            if (value !is JSONObject) {
                parts.add("Temperature: $value °C")
            }
        }
        if (jsonObject.has(humidityKey)) {
            val value = jsonObject.opt(humidityKey)
            if (value !is JSONObject) {
                parts.add("Humidity: $value %")
            }
        }
        if (jsonObject.has(ambientLightKey)) {
            val value = jsonObject.opt(ambientLightKey)
            if (value !is JSONObject) {
                parts.add("Ambient Light: $value lx")
            }
        }
        if (jsonObject.has(whiteLightKey)) {
            val value = jsonObject.opt(whiteLightKey)
            if (value !is JSONObject) {
                parts.add("White Light: $value lx")
            }
        }
        if (jsonObject.has(accelerometerKey)) {
            val acc = jsonObject.optJSONObject(accelerometerKey)
            if (acc != null) {
                parts.add(
                    String.format(
                        Locale.US,
                        "Accelerometer: X=%.2f, Y=%.2f, Z=%.2f",
                        acc.optDouble("x"),
                        acc.optDouble("y"),
                        acc.optDouble("z"),
                    ),
                )
            }
        }
        if (jsonObject.has(gyroKey)) {
            val gyro = jsonObject.optJSONObject(gyroKey)
            if (gyro != null) {
                parts.add(
                    String.format(
                        Locale.US,
                        "Orientation: X=%.2f, Y=%.2f, Z=%.2f",
                        gyro.optDouble("x"),
                        gyro.optDouble("y"),
                        gyro.optDouble("z"),
                    ),
                )
            }
        }

        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    fun formatLedBody(
        isRedOn: Boolean,
        isGreenOn: Boolean,
        isBlueOn: Boolean,
    ): String = "red=${ledState(isRedOn)}, green=${ledState(isGreenOn)}, blue=${ledState(isBlueOn)}"

    fun certificateDisplayName(fileName: String?): String = fileName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown"

    private fun ledState(isOn: Boolean): String = if (isOn) "on" else "off"
}
