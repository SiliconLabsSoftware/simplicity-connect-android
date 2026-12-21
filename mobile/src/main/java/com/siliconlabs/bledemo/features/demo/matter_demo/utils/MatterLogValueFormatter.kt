package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import com.siliconlabs.bledemo.R

object MatterLogValueFormatter {
    const val ON_OFF_CLUSTER_ID = "0x0006"
    const val MATTER_BLE_SERVICE_UUID = "0000FFF6-0000-1000-8000-00805F9B34FB"
    const val MATTER_BLE_MTU = 247
    const val INPUT_METHOD_CAMERA = "Camera"
    const val INPUT_METHOD_MANUAL = "Manual"

    enum class OnOffCommand(val invokeName: String) {
        ON("on"),
        OFF("off"),
        TOGGLE("toggle"),
    }

    fun maskSetupPin(pin: Long): String {
        val pinStr = pin.toString()
        if (pinStr.length <= 2) return pinStr
        return "*".repeat(pinStr.length - 2) + pinStr.takeLast(2)
    }

    fun onOffClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_on_off_cluster_name)
    }

    fun doorLockClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_door_lock_cluster_name)
    }

    fun airQualityClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_air_quality_cluster_name)
    }

    fun contactSensorClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_contact_sensor_cluster_name)
    }

    fun contactSensorStateLabel(context: Context, isClosed: Boolean): String {
        return if (isClosed) {
            context.getString(R.string.activity_log_value_contact_closed)
        } else {
            context.getString(R.string.activity_log_value_contact_open)
        }
    }

    fun occupancySensorClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_occupancy_sensor_cluster_name)
    }

    fun occupancyStateLabel(context: Context, isOccupied: Boolean): String {
        return if (isOccupied) {
            context.getString(R.string.activity_log_value_occupancy_detected)
        } else {
            context.getString(R.string.activity_log_value_occupancy_not_detected)
        }
    }

    fun thermostatClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_thermostat_cluster_name)
    }

    fun windowCoverClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_window_cover_cluster_name)
    }

    fun temperatureSensorClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_temp_sensor_cluster_name)
    }

    fun ovenModeClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_oven_mode_cluster_name)
    }

    fun temperatureLabel(value: String): String = value

    fun evseClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_evse_cluster_name)
    }

    fun evseModeClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_evse_mode_cluster_name)
    }

    fun dishwasherClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_dishwasher_cluster_name)
    }

    fun rangeHoodFanClusterName(context: Context): String {
        return context.getString(R.string.activity_log_matter_range_hood_fan_cluster_name)
    }

    fun fanStateLabel(context: Context, fanMode: Int, speed: Int? = null): String {
        return if (fanMode <= 0) {
            context.getString(R.string.matter_range_hood_fan_off)
        } else if (speed != null) {
            "${context.getString(R.string.matter_range_hood_fan_on)} (Speed $speed)"
        } else {
            context.getString(R.string.matter_range_hood_fan_on)
        }
    }

    fun fanSpeedCommandLabel(context: Context, speed: Int): String {
        return when (speed) {
            1 -> context.getString(R.string.matter_range_hood_fan_speed_1)
            2 -> context.getString(R.string.matter_range_hood_fan_speed_2)
            3 -> context.getString(R.string.matter_range_hood_fan_speed_3)
            4 -> context.getString(R.string.matter_range_hood_fan_speed_4)
            else -> "Speed $speed"
        }
    }

    fun operationalStateLabel(context: Context, state: Int): String {
        return when (state) {
            0 -> context.getString(R.string.activity_log_value_dishwasher_stopped)
            1 -> context.getString(R.string.activity_log_value_dishwasher_running)
            2 -> context.getString(R.string.activity_log_value_dishwasher_paused)
            3 -> context.getString(R.string.activity_log_value_dishwasher_error)
            else -> context.getString(R.string.unknown)
        }
    }

    fun onOffStateOn(context: Context): String {
        return context.getString(R.string.activity_log_value_onoff_on)
    }

    fun onOffStateOff(context: Context): String {
        return context.getString(R.string.activity_log_value_onoff_off)
    }

    fun onOffStateLabel(context: Context, isOn: Boolean): String {
        return if (isOn) onOffStateOn(context) else onOffStateOff(context)
    }
}
