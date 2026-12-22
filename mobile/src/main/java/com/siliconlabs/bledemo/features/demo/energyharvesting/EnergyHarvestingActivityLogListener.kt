package com.siliconlabs.bledemo.features.demo.energyharvesting

interface EnergyHarvestingActivityLogListener {
    fun onEnergyHarvestingScanStarted()

    fun onEnergyHarvestingDeviceFound(
        deviceAddress: String,
        deviceIdentifier: String?,
    )

    fun onEnergyHarvestingAdvertisement(
        voltageMv: Int?,
        rssi: Int,
        advIntervalMs: Int,
        deviceAddress: String?,
    )

    fun onEnergyHarvestingScanStopped()
}
