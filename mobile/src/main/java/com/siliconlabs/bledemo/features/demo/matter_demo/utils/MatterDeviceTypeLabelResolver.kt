package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.AIR_QUALITY_SENSOR_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.COLOR_DIMMER_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.COLOR_TEMPERATURE_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.CONTACT_SENSOR_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMABLE_Light_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMABLE_PLUG_IN_UNIT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMER_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DISHWASHER_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DOOR_LOCK_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ENERGY_EVSE_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ENHANCED_COLOR_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.GENERIC_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.MICROWAVE_OVEN
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.OCCUPANCY_SENSOR_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_LIGHT_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_PLUG_IN_UNIT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.OVEN
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.RANGE_HOOD
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.TEMPERATURE_SENSOR_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.THERMOSTAT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.WINDOW_COVERING_TYPE

object MatterDeviceTypeLabelResolver {
    fun sessionLabel(
        context: Context,
        deviceType: Int,
        fallbackName: String? = null,
    ): String =
        when (deviceType) {
            AIR_QUALITY_SENSOR_TYPE -> {
                context.getString(R.string.activity_log_matter_air_quality_cluster_name)
            }

            ENERGY_EVSE_TYPE -> {
                context.getString(R.string.matter_evse_session_label)
            }

            GENERIC_SWITCH,
            DIMMER_SWITCH,
            COLOR_DIMMER_SWITCH,
            ON_OFF_LIGHT_SWITCH,
            -> {
                context.getString(R.string.activity_log_matter_device_type_name_switch)
            }

            else -> {
                label(context, deviceType, fallbackName)
            }
        }

    fun label(
        context: Context,
        deviceType: Int,
        fallbackName: String? = null,
    ): String {
        val resolved =
            when (deviceType) {
                DOOR_LOCK_TYPE -> {
                    context.getString(R.string.matter_lock_list)
                }

                ON_OFF_PLUG_IN_UNIT_TYPE,
                DIMMABLE_PLUG_IN_UNIT_TYPE,
                -> {
                    context.getString(R.string.matter_plug_list)
                }

                OCCUPANCY_SENSOR_TYPE -> {
                    context.getString(R.string.matter_multiple_sensor_title)
                }

                TEMPERATURE_SENSOR_TYPE -> {
                    context.getString(R.string.matter_temperature_sensor_list)
                }

                CONTACT_SENSOR_TYPE -> {
                    context.getString(R.string.matter_contact_sensor_list)
                }

                THERMOSTAT_TYPE -> {
                    context.getString(R.string.matter_thermostat_list)
                }

                DIMMABLE_Light_TYPE,
                ENHANCED_COLOR_LIGHT_TYPE,
                ON_OFF_LIGHT_TYPE,
                COLOR_TEMPERATURE_LIGHT_TYPE,
                -> {
                    context.getString(R.string.matter_light_list)
                }

                WINDOW_COVERING_TYPE -> {
                    context.getString(R.string.matter_window_list)
                }

                DISHWASHER_TYPE -> {
                    context.getString(R.string.matter_dish_washer_list)
                }

                AIR_QUALITY_SENSOR_TYPE -> {
                    context.getString(R.string.matter_air_quality_sensor_list)
                }

                GENERIC_SWITCH,
                DIMMER_SWITCH,
                COLOR_DIMMER_SWITCH,
                ON_OFF_LIGHT_SWITCH,
                -> {
                    context.getString(R.string.activity_log_matter_device_type_name_switch)
                }

                ENERGY_EVSE_TYPE -> {
                    context.getString(R.string.matter_ev_charger)
                }

                OVEN,
                MICROWAVE_OVEN,
                -> {
                    context.getString(R.string.matter_oven_device)
                }

                RANGE_HOOD -> {
                    context.getString(R.string.matter_range_hood_device)
                }

                else -> {
                    fallbackName?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.activity_log_matter_device_type_name_unknown)
                }
            }
        return resolved
    }
}
