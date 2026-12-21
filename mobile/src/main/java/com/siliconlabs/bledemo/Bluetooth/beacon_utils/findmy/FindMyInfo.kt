package com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy

import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleAdvertisementStructure
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo

enum class FindMyState {
    NEARBY,
    SEPARATED,
    UNKNOWN,
}

enum class FindMyBatteryState {
    FULL,
    MEDIUM,
    LOW,
    CRITICALLY_LOW
}

enum class FindMyDetectionSource {
    MANUFACTURER_PAYLOAD,
    SERVICE_UUID,
    NAME_HINT,
}

enum class FindMySubtype {
    AIR_TAG,
    FIND_MY_ACCESSORY,
    FIND_MY_DEVICE,
    UNKNOWN,
}

data class FindMyInfo(
    val state: FindMyState,
    val batteryState: FindMyBatteryState?,
    val maintained: Boolean,
    val publicKeyFromAddress: String,
    val publicKeyFragment: String?,
    val hint: String?,
    val advertisementStructure: BleAdvertisementStructure?,
    val companyId: String?,
    val payloadType: String?,
    val declaredPayloadLength: Int?,
    val actualManufacturerDataLength: Int?,
    val statusByte: String?,
    val publicKeyBits: String?,
    val staticRandomAddress: Boolean,
    val detectionSource: FindMyDetectionSource = FindMyDetectionSource.MANUFACTURER_PAYLOAD,
    val subtype: FindMySubtype = FindMySubtype.UNKNOWN,
    val rawPayloadHex: String? = null,
    val matchedServiceUuid: String? = null,
) {

    val hasManufacturerPayload: Boolean
        get() = detectionSource == FindMyDetectionSource.MANUFACTURER_PAYLOAD

    companion object {
        const val APPLE_COMPANY_ID = 0x004C

        fun isFindMy(deviceInfo: BluetoothDeviceInfo): Boolean =
            FindMyAdvertisementDecoder.isAppleFindMy(deviceInfo)

        fun from(deviceInfo: BluetoothDeviceInfo): FindMyInfo? =
            FindMyAdvertisementDecoder.decodeAppleFindMy(deviceInfo)
    }
}
