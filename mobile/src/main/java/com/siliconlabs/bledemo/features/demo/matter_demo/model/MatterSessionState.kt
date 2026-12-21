package com.siliconlabs.bledemo.features.demo.matter_demo.model

import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.COLOR_TEMPERATURE_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMABLE_Light_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ENHANCED_COLOR_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_LIGHT_TYPE

object MatterSessionState {
    var isDeviceConnected: Boolean = false

    fun isLightDeviceType(deviceType: Int): Boolean {
        return deviceType == ON_OFF_LIGHT_TYPE ||
            deviceType == DIMMABLE_Light_TYPE ||
            deviceType == COLOR_TEMPERATURE_LIGHT_TYPE ||
            deviceType == ENHANCED_COLOR_LIGHT_TYPE
    }
}
