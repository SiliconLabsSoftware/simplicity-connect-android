package com.siliconlabs.bledemo.features.demo.matter_demo.model

interface MatterActivityLogListener {
    fun onMatterCommissioningScreenOpened()

    fun onMatterCommissioningStep1()

    fun onMatterQrScannerStarted()

    fun onMatterQrCodeDetected(
        rawPayload: String,
        payloadLength: Int,
    )

    fun onMatterQrScannerStopped(reason: String)

    fun onMatterQrPayloadParseStarted(inputMethod: String)

    fun onMatterCommissioningStep2(qrContext: MatterQrPayloadContext)

    fun onMatterCameraQrPayloadParsed(qrContext: MatterQrPayloadContext)

    fun onMatterQrInfoConfirmed()

    fun onMatterNetworkModeSelected(transport: String)

    fun onMatterWifiCredentialsSubmitted(ssid: String)

    fun onMatterThreadDatasetSubmitted()

    fun onMatterBlePairingStarted(deviceId: Long)

    fun onMatterCommissioningStep3(deviceId: Long)

    fun onMatterCommissioningStep4(deviceId: Long)

    fun onMatterCommissioningSessionEstablished()

    fun onMatterNetworkCredentialsSent(
        ssid: String?,
        transport: String,
    )

    fun onMatterProductIdentityRead(
        vendorId: Int,
        productId: Int,
    )

    fun onMatterCommissioningStep5(
        vendorId: Int,
        productId: Int,
    )

    fun onMatterCommissioningStep6(deviceId: Long)

    fun onMatterCommissioningStep7(
        ssid: String?,
        transport: String,
    )

    fun onMatterCommissioningStep8()

    fun onMatterCommissioningStatusUpdate(
        status: String,
        phase: String,
        transport: String,
        deviceId: Long,
        vendorId: Int,
        productId: Int,
        discriminator: Int,
        ssid: String?,
        networkCredentialsSent: Boolean,
    )

    fun onMatterCommissioningStep9()

    fun onMatterCommissioningComplete(nodeId: Long)

    fun onMatterDescriptorReadStarted(nodeId: Long)

    fun onMatterDeviceTypeDiscovered(
        deviceType: Int,
        deviceTypeLabel: String,
    )

    fun onMatterCommissioningStep10(
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
    )

    fun onMatterDeviceSaved(
        title: String,
        nodeId: Long,
        deviceType: Int,
        commissionedVia: String,
    )

    fun onMatterCommissioningFailed(errorCode: Long)

    fun onMatterCommissioningTimeout()

    fun onMatterBleScanFailed()

    fun onMatterLightControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterDeviceConnected()

    fun onMatterOnOffStateReceived(
        state: String,
        source: String,
    )

    fun onMatterOnOffSubscriptionStarted()

    fun onMatterOnOffCommandSent(command: String)

    fun onMatterOnOffCommandResponse(
        command: String,
        result: String,
        state: String,
    )

    fun onMatterLightControlClosed()

    fun onMatterPlugControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterPlugControlClosed()

    fun onMatterDishwasherControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterDishwasherControlClosed()

    fun onMatterDishwasherOperationalStateReceived(
        state: String,
        source: String,
    )

    fun onMatterDishwasherOperationalStateObservationStarted()

    fun onMatterDishwasherCommandSent(command: String)

    fun onMatterDishwasherCommandResponse(
        command: String,
        result: String,
        state: String,
    )

    fun onMatterSwitchControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterSwitchControlClosed()

    fun onMatterDoorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterLockStateReceived(
        state: String,
        source: String,
    )

    fun onMatterLockSubscriptionStarted()

    fun onMatterLockCommandSent(command: String)

    fun onMatterLockCommandResponse(
        command: String,
        result: String,
        state: String,
    )

    fun onMatterDoorControlClosed()

    fun onMatterAirQualityControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterAirQualityStateReceived(
        state: String,
        source: String,
    )

    fun onMatterAirQualitySubscriptionStarted()

    fun onMatterAirQualityReadCommandSent(command: String)

    fun onMatterAirQualityReadCommandResponse(
        command: String,
        result: String,
        state: String,
    )

    fun onMatterAirQualityControlClosed()

    fun onMatterContactSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterContactSensorStateReceived(
        state: String,
        source: String,
    )

    fun onMatterContactSensorSubscriptionStarted()

    fun onMatterContactSensorControlClosed()

    fun onMatterOccupancySensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterOccupancySensorStateReceived(
        state: String,
        source: String,
    )

    fun onMatterOccupancySensorSubscriptionStarted()

    fun onMatterOccupancySensorControlClosed()

    fun onMatterMultipleSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterMultipleSensorTemperatureReceived(
        value: String,
        source: String,
    )

    fun onMatterMultipleSensorHumidityReceived(
        value: String,
        source: String,
    )

    fun onMatterMultipleSensorControlClosed()

    fun onMatterThermostatControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterThermostatReadCommandSent()

    fun onMatterThermostatTemperatureReceived(
        temperature: String,
        source: String,
    )

    fun onMatterThermostatControlClosed()

    fun onMatterWindowCoverControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterWindowCoverCommandSent(
        command: String,
        positionLabel: String? = null,
    )

    fun onMatterWindowCoverCommandResponse(
        command: String,
        result: String,
        positionLabel: String? = null,
    )

    fun onMatterWindowCoverControlClosed()

    fun onMatterTemperatureSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterTemperatureSensorTemperatureReceived(
        temperature: String,
        source: String,
    )

    fun onMatterTemperatureSensorSubscriptionStarted()

    fun onMatterTemperatureSensorControlClosed()

    fun onMatterOvenModeCommandSent(
        modeId: Int,
        modeLabel: String,
    )

    fun onMatterOvenModeCommandResponse(
        modeId: Int,
        result: String,
        modeLabel: String,
    )

    fun onMatterWifiCredentialsDialogOpened()

    fun onMatterThreadDatasetDialogOpened()

    fun onMatterDescriptorReadFailed(errorMessage: String)

    fun onMatterOvenControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterOvenControlClosed()

    fun onMatterRangeHoodControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterRangeHoodControlClosed()

    fun onMatterRangeHoodFanCommandSent(command: String)

    fun onMatterRangeHoodFanCommandResponse(
        command: String,
        result: String,
        state: String,
    )

    fun onMatterRangeHoodFanStateReceived(
        state: String,
        source: String,
    )

    fun onMatterRangeHoodFanStateObservationStarted()

    fun onMatterOvenRangeHoodBindingStarted(
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
    )

    fun onMatterAclRead(
        targetNodeId: Long,
        entryCount: Int,
    )

    fun onMatterAclWriteSent(
        targetNodeId: Long,
        subjectNodeId: Long,
        entryCount: Int,
    )

    fun onMatterAclWriteResponse(
        success: Boolean,
        errorMessage: String?,
    )

    fun onMatterAclVerify(
        passed: Boolean,
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
    )

    fun onMatterBindingWriteSent(
        sourceNodeId: Long,
        targetNodeId: Long,
        endpoint: Int,
    )

    fun onMatterBindingWriteResponse(
        success: Boolean,
        endpoint: Int,
        errorMessage: String?,
    )

    fun onMatterOvenRangeHoodBindingComplete(
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
        endpoint: Int,
    )

    fun onMatterOvenRangeHoodBindingFailed(
        phase: String,
        errorMessage: String,
    )

    fun onMatterOvenRangeHoodUnbindStarted(
        ovenNodeId: Long,
        rangeHoodNodeId: Long?,
    )

    fun onMatterOvenRangeHoodUnbindComplete(
        ovenNodeId: Long,
        endpoint: Int,
    )

    fun onMatterOvenRangeHoodUnbindFailed(errorMessage: String)

    fun onMatterSwitchLightBindingStarted(
        switchNodeId: Long,
        lightNodeId: Long,
    )

    fun onMatterSwitchLightBindingComplete(
        switchNodeId: Long,
        lightNodeId: Long,
        endpoint: Int,
    )

    fun onMatterSwitchLightBindingFailed(
        phase: String,
        errorMessage: String,
    )

    fun onMatterSwitchLightUnbindStarted(
        switchNodeId: Long,
        lightNodeId: Long?,
    )

    fun onMatterSwitchLightUnbindComplete(
        switchNodeId: Long,
        endpoint: Int,
    )

    fun onMatterSwitchLightUnbindFailed(errorMessage: String)

    fun onMatterEvseControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    )

    fun onMatterEvseControlClosed()

    fun onMatterEvseChargingStateReceived(
        state: String,
        source: String,
    )

    fun onMatterEvseChargingStateObservationStarted()

    fun onMatterEvseStateOfChargeReceived(
        stateOfCharge: String?,
        source: String,
    )

    fun onMatterEvseModeChangeCommandSent(
        modeId: Int,
        modeLabel: String,
    )

    fun onMatterEvseModeChangeCommandResponse(
        modeId: Int,
        result: String,
        modeLabel: String,
    )

    fun onMatterEvseCurrentModeReceived(
        modeId: Int,
        modeLabel: String?,
        source: String,
    )

    fun onMatterEvseVehicleIdReceived(
        vehicleId: String?,
        source: String,
    )
}
