package com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub

import android.os.ParcelUuid
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo

enum class FindHubCurve {
    SECP160R1,
    SECP256R1,
    UNKNOWN
}

enum class FindHubBatteryState {
    UNSUPPORTED,
    NORMAL,
    LOW,
    CRITICALLY_LOW
}

enum class FindHubFrameType {
    NORMAL,
    UNWANTED_TRACKING_PROTECTION
}

data class FindHubInfo(
    val curve: FindHubCurve,
    val ephemeralIdentifier: String,
    val unwantedTrackingProtection: Boolean,
    val batteryState: FindHubBatteryState?,
    val hashedFlags: String?,
    val advertisementStructure: com.siliconlabs.bledemo.bluetooth.beacon_utils.BleAdvertisementStructure?,
    val serviceUuid: String,
    val frameType: FindHubFrameType,
    val frameTypeHex: String,
    val serviceDataLength: Int,
    val eidLength: Int,
    val hashedFlagsPresent: Boolean,
    val rawPayloadHex: String? = null,
) {

    companion object {
        val SERVICE_UUID: ParcelUuid = FindHubAdvertisementDecoder.SERVICE_UUID

        fun isFindHub(deviceInfo: BluetoothDeviceInfo): Boolean =
            FindHubAdvertisementDecoder.isFindHub(deviceInfo)

        fun from(deviceInfo: BluetoothDeviceInfo): FindHubInfo? =
            FindHubAdvertisementDecoder.decodeFindHub(deviceInfo)

        fun isGoogleFindHubServiceData(serviceData: ByteArray): Boolean =
            FindHubAdvertisementDecoder.isGoogleFindHubServiceData(serviceData)
    }
}
