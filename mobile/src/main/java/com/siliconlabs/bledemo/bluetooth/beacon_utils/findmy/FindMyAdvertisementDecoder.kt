package com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy

import android.os.ParcelUuid
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleAdvertisementStructure
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleFormat
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub.FindHubInfo
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo
import timber.log.Timber
import java.util.Locale

/**
 * Android counterpart to iOS [SILFindMyAdvertisementDecoder].
 *
 * Find My filter accepts only:
 * 1. **AirTag** — OF type `0x12` with status bit 4, unpaired type `0x07`, or `7DFC*` UUIDs
 * 2. **Find My device** — separated OF with status `0x00`, or FD43/FD44/info service UUIDs
 *
 * Nearby phone spam (`0x12020001`) and Find My accessories (status bit 5) are excluded.
 */
object FindMyAdvertisementDecoder {
    private val FIND_MY_OFFERED_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("0000FD43-0000-1000-8000-00805F9B34FB")
    private val FIND_MY_SOUND_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("0000FD44-0000-1000-8000-00805F9B34FB")
    private val FIND_MY_INFO_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("87290102-3C51-43B1-A1A9-11B9DC38478B")

    private val AIR_TAG_OWNER_CONFIG_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("7DFC6000-7D1C-4951-86AA-8D9728F8D66C")
    private val AIR_TAG_NON_OWNER_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("7DFC7000-7D1C-4951-86AA-8D9728F8D66C")
    private val AIR_TAG_DEBUG_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("7DFC8000-7D1C-4951-86AA-8D9728F8D66C")
    private val AIR_TAG_SOUND_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("7DFC9000-7D1C-4951-86AA-8D9728F8D66C")

    private val AIR_TAG_SERVICE_UUIDS: Set<ParcelUuid> =
        setOf(
            AIR_TAG_OWNER_CONFIG_SERVICE_UUID,
            AIR_TAG_NON_OWNER_SERVICE_UUID,
            AIR_TAG_DEBUG_SERVICE_UUID,
            AIR_TAG_SOUND_SERVICE_UUID,
        )

    private val FIND_MY_DEVICE_SERVICE_UUIDS: Set<ParcelUuid> =
        setOf(
            FIND_MY_OFFERED_SERVICE_UUID,
            FIND_MY_SOUND_SERVICE_UUID,
            FIND_MY_INFO_SERVICE_UUID,
        )

    private val ALL_FIND_MY_SERVICE_UUIDS: Set<ParcelUuid> =
        AIR_TAG_SERVICE_UUIDS + FIND_MY_DEVICE_SERVICE_UUIDS

    fun isAppleFindMy(deviceInfo: BluetoothDeviceInfo): Boolean = decodeAppleFindMy(deviceInfo) != null

    fun decodeAppleFindMy(deviceInfo: BluetoothDeviceInfo): FindMyInfo? {
        if (FindHubInfo.isFindHub(deviceInfo)) return null
        val info =
            decodeFromManufacturerPayload(deviceInfo)
                ?: decodeFromFallbackSignature(deviceInfo)
                ?: return null
        return info.takeIf {
            it.subtype == FindMySubtype.AIR_TAG || it.subtype == FindMySubtype.FIND_MY_DEVICE
        }
    }

    private fun resolveStatusSubtype(
        statusByte: Int,
        payloadLength: Int,
    ): FindMySubtype {
        val hasAirTagBit = (statusByte and STATUS_AIRTAG_BIT) != 0
        val hasAccessoryBit = (statusByte and STATUS_ACCESSORY_BIT) != 0
        // Find My Network accessories (bit 5) are never shown in the Find My filter.
        if (hasAccessoryBit) return FindMySubtype.FIND_MY_ACCESSORY
        return when {
            hasAirTagBit -> {
                FindMySubtype.AIR_TAG
            }

            statusByte == 0x00 && payloadLength == PAYLOAD_LENGTH_SEPARATED -> {
                FindMySubtype.FIND_MY_DEVICE
            }

            else -> {
                FindMySubtype.UNKNOWN
            }
        }
    }

    private fun decodeFromManufacturerPayload(deviceInfo: BluetoothDeviceInfo): FindMyInfo? {
        val scanRecord = deviceInfo.scanInfo?.scanRecord ?: return null
        val manufacturerData =
            findAppleFindMyPayload(
                scanRecord.bytes,
                scanRecord.getManufacturerSpecificData(FindMyInfo.APPLE_COMPANY_ID),
            ) ?: return null
        if (manufacturerData.size < MIN_OFFLINE_FINDING_DATA_LENGTH) return null

        val payloadTypeValue = manufacturerData[0].toInt() and 0xFF
        val statusByte = manufacturerData.getOrNull(2)?.toInt()?.and(0xFF) ?: return null

        return when (payloadTypeValue) {
            PAYLOAD_TYPE_OFFLINE_FINDING -> {
                decodeOfflineFindingPayload(deviceInfo, scanRecord.bytes, manufacturerData, statusByte)
            }

            PAYLOAD_TYPE_UNPAIRED_AIRTAG -> {
                decodeUnpairedAirTagPayload(deviceInfo, scanRecord.bytes, manufacturerData, statusByte)
            }

            else -> {
                null
            }
        }
    }

    private fun decodeOfflineFindingPayload(
        deviceInfo: BluetoothDeviceInfo,
        rawBytes: ByteArray?,
        manufacturerData: ByteArray,
        statusByte: Int,
    ): FindMyInfo? {
        val payloadLength = manufacturerData[1].toInt() and 0xFF
        val subtype = resolveStatusSubtype(statusByte, payloadLength)
        if (subtype != FindMySubtype.AIR_TAG && subtype != FindMySubtype.FIND_MY_DEVICE) {
            Timber.d(
                "FindMy rejecting OF status=0x%02X len=0x%02X addr=%s",
                statusByte,
                payloadLength,
                deviceInfo.address,
            )
            return null
        }

        val publicKeyFromAddress = deviceInfo.address.replace(":", "").uppercase(Locale.US)
        val common =
            CommonFields(
                advertisementStructure = BleAdvertisementStructure.from(rawBytes),
                companyId = String.format(Locale.US, "0x%04X", FindMyInfo.APPLE_COMPANY_ID),
                payloadType = String.format(Locale.US, "0x%02X", PAYLOAD_TYPE_OFFLINE_FINDING),
                declaredPayloadLength = payloadLength,
                actualManufacturerDataLength = manufacturerData.size,
                staticRandomAddress = isStaticRandomAddress(deviceInfo.address),
                rawPayloadHex = BleFormat.bytesToHex(manufacturerData),
                subtype = subtype,
            )

        val parsed =
            when (payloadLength) {
                PAYLOAD_LENGTH_NEARBY -> {
                    parseNearbyPayload(manufacturerData, publicKeyFromAddress, common)
                }

                PAYLOAD_LENGTH_SEPARATED -> {
                    parseSeparatedPayload(manufacturerData, publicKeyFromAddress, common)
                }

                PAYLOAD_LENGTH_NEARBY_INTERACTION -> {
                    parseGenericPayload(
                        manufacturerData,
                        publicKeyFromAddress,
                        common,
                        FindMyState.UNKNOWN,
                        MIN_NEARBY_INTERACTION_DATA_LENGTH,
                    )
                }

                else -> {
                    parseGenericPayload(
                        manufacturerData,
                        publicKeyFromAddress,
                        common,
                        FindMyState.UNKNOWN,
                        MIN_OFFLINE_FINDING_DATA_LENGTH,
                    )
                }
            } ?: return null

        return parsed.copy(detectionSource = FindMyDetectionSource.MANUFACTURER_PAYLOAD)
    }

    private fun decodeUnpairedAirTagPayload(
        deviceInfo: BluetoothDeviceInfo,
        rawBytes: ByteArray?,
        manufacturerData: ByteArray,
        statusByte: Int,
    ): FindMyInfo? =
        FindMyInfo(
            state = FindMyState.UNKNOWN,
            batteryState = null,
            maintained = false,
            publicKeyFromAddress = deviceInfo.address.replace(":", "").uppercase(Locale.US),
            publicKeyFragment = null,
            hint = null,
            advertisementStructure = BleAdvertisementStructure.from(rawBytes),
            companyId = String.format(Locale.US, "0x%04X", FindMyInfo.APPLE_COMPANY_ID),
            payloadType = String.format(Locale.US, "0x%02X", PAYLOAD_TYPE_UNPAIRED_AIRTAG),
            declaredPayloadLength = manufacturerData.getOrNull(1)?.toInt()?.and(0xFF),
            actualManufacturerDataLength = manufacturerData.size,
            statusByte = formatByte(statusByte),
            publicKeyBits = null,
            staticRandomAddress = isStaticRandomAddress(deviceInfo.address),
            detectionSource = FindMyDetectionSource.MANUFACTURER_PAYLOAD,
            subtype = FindMySubtype.AIR_TAG,
            rawPayloadHex = BleFormat.bytesToHex(manufacturerData),
        )

    private fun findAppleFindMyPayload(
        rawBytes: ByteArray?,
        sparseArrayPayload: ByteArray?,
    ): ByteArray? {
        if (sparseArrayPayload != null &&
            sparseArrayPayload.size >= 2 &&
            isFindMyPayloadType(sparseArrayPayload[0].toInt() and 0xFF)
        ) {
            return sparseArrayPayload
        }
        return findFindMyPayloadInRawBytes(rawBytes)
    }

    private fun isFindMyPayloadType(payloadType: Int): Boolean =
        payloadType == PAYLOAD_TYPE_OFFLINE_FINDING ||
            payloadType == PAYLOAD_TYPE_UNPAIRED_AIRTAG

    private fun findFindMyPayloadInRawBytes(bytes: ByteArray?): ByteArray? {
        if (bytes == null) return null
        var index = 0
        while (index < bytes.size) {
            val length = bytes[index].toInt() and 0xFF
            if (length == 0) break
            val fieldEnd = index + length + 1
            if (fieldEnd > bytes.size) break
            val fieldType = bytes[index + 1].toInt() and 0xFF
            if (fieldType == DATA_TYPE_MANUFACTURER_SPECIFIC_DATA && length >= 4) {
                val companyLow = bytes[index + 2].toInt() and 0xFF
                val companyHigh = bytes[index + 3].toInt() and 0xFF
                if (companyLow == 0x4C && companyHigh == 0x00) {
                    val payload = bytes.copyOfRange(index + 4, fieldEnd)
                    if (payload.isNotEmpty() && isFindMyPayloadType(payload[0].toInt() and 0xFF)) {
                        return payload
                    }
                }
            }
            index = fieldEnd
        }
        return null
    }

    private fun decodeFromFallbackSignature(deviceInfo: BluetoothDeviceInfo): FindMyInfo? {
        val matchedServiceUuid = matchedFindMyServiceUuid(deviceInfo) ?: return null
        val subtype =
            when (matchedServiceUuid) {
                in AIR_TAG_SERVICE_UUIDS -> FindMySubtype.AIR_TAG
                in FIND_MY_DEVICE_SERVICE_UUIDS -> FindMySubtype.FIND_MY_DEVICE
                else -> return null // Find My accessories are excluded from the filter
            }

        val scanRecord = deviceInfo.scanInfo?.scanRecord
        val manufacturerData =
            findAppleFindMyPayload(
                scanRecord?.bytes,
                scanRecord?.getManufacturerSpecificData(FindMyInfo.APPLE_COMPANY_ID),
            ) ?: scanRecord?.getManufacturerSpecificData(FindMyInfo.APPLE_COMPANY_ID)

        return FindMyInfo(
            state = FindMyState.UNKNOWN,
            batteryState = null,
            maintained = false,
            publicKeyFromAddress = deviceInfo.address.replace(":", "").uppercase(Locale.US),
            publicKeyFragment = null,
            hint = null,
            advertisementStructure = scanRecord?.bytes?.let { BleAdvertisementStructure.from(it) },
            companyId =
                manufacturerData?.let {
                    String.format(Locale.US, "0x%04X", FindMyInfo.APPLE_COMPANY_ID)
                },
            payloadType =
                manufacturerData?.firstOrNull()?.let {
                    String.format(Locale.US, "0x%02X", it.toInt() and 0xFF)
                },
            declaredPayloadLength = manufacturerData?.getOrNull(1)?.let { it.toInt() and 0xFF },
            actualManufacturerDataLength = manufacturerData?.size,
            statusByte = null,
            publicKeyBits = null,
            staticRandomAddress = isStaticRandomAddress(deviceInfo.address),
            detectionSource = FindMyDetectionSource.SERVICE_UUID,
            subtype = subtype,
            rawPayloadHex = manufacturerData?.let { BleFormat.bytesToHex(it) },
            matchedServiceUuid = matchedServiceUuid.toString().uppercase(Locale.US),
        )
    }

    private fun matchedFindMyServiceUuid(deviceInfo: BluetoothDeviceInfo): ParcelUuid? {
        val serviceUuids =
            deviceInfo.scanInfo
                ?.scanRecord
                ?.serviceUuids
                .orEmpty()
        return serviceUuids.firstOrNull { it in ALL_FIND_MY_SERVICE_UUIDS }
    }

    private data class CommonFields(
        val advertisementStructure: BleAdvertisementStructure?,
        val companyId: String,
        val payloadType: String,
        val declaredPayloadLength: Int,
        val actualManufacturerDataLength: Int,
        val staticRandomAddress: Boolean,
        val rawPayloadHex: String,
        val subtype: FindMySubtype,
    )

    private fun parseNearbyPayload(
        manufacturerData: ByteArray,
        publicKeyFromAddress: String,
        common: CommonFields,
    ): FindMyInfo? {
        if (manufacturerData.size < 4) return null
        val statusByteValue = manufacturerData[2].toInt() and 0xFF
        val publicKeyBitsValue = manufacturerData[3].toInt() and 0x03
        return FindMyInfo(
            state = FindMyState.NEARBY,
            batteryState = parseBatteryState(statusByteValue),
            maintained = (statusByteValue and 0x04) != 0,
            publicKeyFromAddress = publicKeyFromAddress,
            publicKeyFragment = null,
            hint = null,
            advertisementStructure = common.advertisementStructure,
            companyId = common.companyId,
            payloadType = common.payloadType,
            declaredPayloadLength = common.declaredPayloadLength,
            actualManufacturerDataLength = common.actualManufacturerDataLength,
            statusByte = formatByte(statusByteValue),
            publicKeyBits = formatPublicKeyBits(publicKeyBitsValue),
            staticRandomAddress = common.staticRandomAddress,
            subtype = common.subtype,
            rawPayloadHex = common.rawPayloadHex,
        )
    }

    private fun parseSeparatedPayload(
        manufacturerData: ByteArray,
        publicKeyFromAddress: String,
        common: CommonFields,
    ): FindMyInfo? {
        if (manufacturerData.size < 27) return null
        val statusByteValue = manufacturerData[2].toInt() and 0xFF
        val keyFragment = BleFormat.bytesToHex(manufacturerData.copyOfRange(3, 25))
        val publicKeyBitsValue = manufacturerData[25].toInt() and 0x03
        val hint = String.format(Locale.US, "%02X", manufacturerData[26].toInt() and 0xFF)
        return FindMyInfo(
            state = FindMyState.SEPARATED,
            batteryState = parseBatteryState(statusByteValue),
            maintained = (statusByteValue and 0x04) != 0,
            publicKeyFromAddress = publicKeyFromAddress,
            publicKeyFragment = keyFragment,
            hint = hint,
            advertisementStructure = common.advertisementStructure,
            companyId = common.companyId,
            payloadType = common.payloadType,
            declaredPayloadLength = common.declaredPayloadLength,
            actualManufacturerDataLength = common.actualManufacturerDataLength,
            statusByte = formatByte(statusByteValue),
            publicKeyBits = formatPublicKeyBits(publicKeyBitsValue),
            staticRandomAddress = common.staticRandomAddress,
            subtype = common.subtype,
            rawPayloadHex = common.rawPayloadHex,
        )
    }

    private fun parseGenericPayload(
        manufacturerData: ByteArray,
        publicKeyFromAddress: String,
        common: CommonFields,
        state: FindMyState,
        minimumLength: Int,
    ): FindMyInfo? {
        if (manufacturerData.size < minimumLength) return null
        val statusByteValue = manufacturerData[2].toInt() and 0xFF
        return FindMyInfo(
            state = state,
            batteryState = parseBatteryState(statusByteValue),
            maintained = (statusByteValue and 0x04) != 0,
            publicKeyFromAddress = publicKeyFromAddress,
            publicKeyFragment = null,
            hint = null,
            advertisementStructure = common.advertisementStructure,
            companyId = common.companyId,
            payloadType = common.payloadType,
            declaredPayloadLength = common.declaredPayloadLength,
            actualManufacturerDataLength = common.actualManufacturerDataLength,
            statusByte = formatByte(statusByteValue),
            publicKeyBits = null,
            staticRandomAddress = common.staticRandomAddress,
            subtype = common.subtype,
            rawPayloadHex = common.rawPayloadHex,
        )
    }

    private fun parseBatteryState(statusByte: Int): FindMyBatteryState =
        when ((statusByte shr 6) and 0x03) {
            0 -> FindMyBatteryState.FULL
            1 -> FindMyBatteryState.MEDIUM
            2 -> FindMyBatteryState.LOW
            else -> FindMyBatteryState.CRITICALLY_LOW
        }

    private fun isStaticRandomAddress(address: String): Boolean {
        val firstByte = address.substringBefore(':').toIntOrNull(16) ?: return false
        return firstByte and 0xC0 == 0xC0
    }

    private fun formatByte(value: Int): String = String.format(Locale.US, "0x%02X", value)

    private fun formatPublicKeyBits(bits: Int): String = String.format(Locale.US, "0x%02X (bits 6-7 of key byte 0)", bits)

    private const val DATA_TYPE_MANUFACTURER_SPECIFIC_DATA = 0xFF
    private const val PAYLOAD_TYPE_OFFLINE_FINDING = 0x12
    private const val PAYLOAD_TYPE_UNPAIRED_AIRTAG = 0x07
    private const val PAYLOAD_LENGTH_NEARBY = 0x02
    private const val PAYLOAD_LENGTH_SEPARATED = 0x19
    private const val PAYLOAD_LENGTH_NEARBY_INTERACTION = 0x1E
    private const val MIN_OFFLINE_FINDING_DATA_LENGTH = 3
    private const val MIN_NEARBY_INTERACTION_DATA_LENGTH = 32
    private const val STATUS_ACCESSORY_BIT = 0x20
    private const val STATUS_AIRTAG_BIT = 0x10
}
