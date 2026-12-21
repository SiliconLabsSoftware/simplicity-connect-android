package com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub

import android.os.ParcelUuid
import android.os.SystemClock
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleAdvertisementStructure
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleFormat
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothUuid
import com.siliconlabs.bledemo.bluetooth.ble.ScanRecordCompat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Find Hub filter — tracker tags only (no brand-name allowlist, no bare Fast Pair).
 *
 * A device qualifies by one of:
 * 1. **FMDN / FEAA** — frame `0x40` / `0x41` with EID ≥ 20 bytes (Chipolo / Moto / Jio
 *    provisioned tags). Valid FMDN is sufficient; connectable/name flags are not required
 *    because some phones report those incorrectly for beacon ads
 * 2. **Tag signature** — beacon-actions UUID **and** Fast Pair (`0xFE2C`), **or**
 *    companion manufacturer `0x0059` type `0x5A` + Link Loss + Device Info
 * 3. **Sticky** — Fast Pair-only ads from an address that recently matched (1) or (2)
 *
 * Other named peripherals without a strict tag
 * signature are rejected. Fast Pair alone is rejected so earbuds / speakers stay out.
 */
object FindHubAdvertisementDecoder {
    /** Eddystone / FMDN service UUID used by Google Find Hub network devices. */
    val SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("0000FEAA-0000-1000-8000-00805F9B34FB")

    /** Fast Pair service UUID (0xFE2C) advertised by Find Hub tag accessories. */
    val FAST_PAIR_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("0000FE2C-0000-1000-8000-00805F9B34FB")

    /**
     * Beacon-actions GATT characteristic UUID. Some Find Hub tags also expose this UUID in the
     * advertisement service list.
     */
    val FIND_HUB_TAG_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("FE2C1238-8366-4814-8EB0-01DE32100BEA")

    /** Link Loss service UUID seen on Find Hub tag companion advertisements. */
    private val LINK_LOSS_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("00001803-0000-1000-8000-00805F9B34FB")

    /** Device Information service UUID carrying tag identity in companion advertisements. */
    private val DEVICE_INFO_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("0000180A-0000-1000-8000-00805F9B34FB")

    /** Silabs CBAP+ demo service — never a Find Hub tag. */
    private val CBAP_PLUS_SERVICE_UUID: ParcelUuid =
        ParcelUuid.fromString("d8818cc6-8147-414d-918e-dd40d0285610")

    private const val FEAA_SERVICE_UUID_HEX = "0xFEAA"
    private const val FAST_PAIR_SERVICE_UUID_HEX = "0xFE2C"
    private const val FIND_HUB_TAG_COMPANION_MANUFACTURER_ID = 0x0059
    private const val FIND_HUB_TAG_COMPANION_TYPE_BYTE = 0x5A
    private const val DATA_TYPE_SERVICE_DATA = 0x16
    private const val FRAME_TYPE_NORMAL = 0x40
    private const val FRAME_TYPE_UTP = 0x41
    private const val EID_LENGTH_160 = 20
    private const val EID_LENGTH_256 = 32
    private const val FMDN_STICKY_TTL_MS = 90_000L

    private val recentFindHubByAddress = ConcurrentHashMap<String, Long>()

    /**
     * FEAA FMDN service data: frame `0x40`/`0x41` plus an EID of at least 20 bytes
     * (spec is 20 or 32, optional hashed-flags; some trackers use nearby lengths).
     */
    fun isGoogleFindHubServiceData(serviceData: ByteArray): Boolean {
        val frameTypeValue = serviceData.firstOrNull()?.toInt()?.and(0xFF) ?: return false
        if (frameTypeValue != FRAME_TYPE_NORMAL && frameTypeValue != FRAME_TYPE_UTP) return false
        val afterFrame = serviceData.size - 1
        return afterFrame >= EID_LENGTH_160 && afterFrame <= EID_LENGTH_256 + 1
    }

    fun isFindHub(deviceInfo: BluetoothDeviceInfo): Boolean = decodeFindHub(deviceInfo) != null

    fun decodeFindHub(deviceInfo: BluetoothDeviceInfo): FindHubInfo? {
        val scanRecord = deviceInfo.scanInfo?.scanRecord ?: return null
        val address = deviceInfo.address

        // Silabs CBAP+ peripheral ads are connectable demos, never Find Hub tags.
        if (hasServiceUuid(scanRecord, CBAP_PLUS_SERVICE_UUID)) {
            forgetFindHubAddress(address)
            return null
        }

        // Path 1 — provisioned tag FMDN (Chipolo Pop / JioTag Go / Moto Tag, etc.).
        // Valid FMDN alone is enough; do not gate on name/connectable (unreliable on Android).
        decodeFromGoogleFindHubFeaa(deviceInfo)?.let {
            rememberFindHubAddress(address)
            return it
        }

        val hasStrictTagSignature = hasFindHubTagSignature(scanRecord)

        // Named demos / peripherals (Prime800D_BLE, speakers, …) without a tag signature
        // must not enter via sticky / companion false-positives.
        if (hasAdvertisedLocalName(scanRecord) && !hasStrictTagSignature) {
            forgetFindHubAddress(address)
            return null
        }

        // Path 2 — tag accessory / companion signature (not Fast Pair alone).
        if (hasStrictTagSignature) {
            rememberFindHubAddress(address)
            return decodeFromFindHubTagSignature(deviceInfo)
        }

        // Path 3 — interleaved Fast Pair after a prior FMDN / tag match (often connectable).
        if (hasRecentFindHubEvidence(address) && hasFastPairPresence(scanRecord)) {
            rememberFindHubAddress(address)
            return decodeFromFindHubTagSignature(deviceInfo)
        }

        return null
    }

    /** FMDN frames on FEAA from provisioned Find Hub tags. */
    private fun decodeFromGoogleFindHubFeaa(deviceInfo: BluetoothDeviceInfo): FindHubInfo? {
        val scanRecord = deviceInfo.scanInfo?.scanRecord ?: return null
        val serviceData = getFeaaServiceData(scanRecord) ?: return null
        if (!isGoogleFindHubServiceData(serviceData)) return null
        return decodeFeaaPayload(scanRecord, serviceData)
    }

    private fun hasAdvertisedLocalName(scanRecord: ScanRecordCompat): Boolean = !scanRecord.deviceName.isNullOrBlank()

    // region Tag signature (iOS Path 1)

    private fun hasFindHubTagSignature(scanRecord: ScanRecordCompat): Boolean =
        hasFindHubTagServiceUuid(scanRecord) || hasFindHubTagCompanionSignature(scanRecord)

    /** Beacon-actions UUID required; Fast Pair UUID or service data also required. */
    private fun hasFindHubTagServiceUuid(scanRecord: ScanRecordCompat): Boolean =
        hasServiceUuid(scanRecord, FIND_HUB_TAG_SERVICE_UUID) && (
            hasServiceUuid(scanRecord, FAST_PAIR_SERVICE_UUID) ||
                hasServiceData(scanRecord, FAST_PAIR_SERVICE_UUID)
        )

    private fun hasFastPairPresence(scanRecord: ScanRecordCompat): Boolean =
        hasServiceUuid(scanRecord, FAST_PAIR_SERVICE_UUID) ||
            hasServiceData(scanRecord, FAST_PAIR_SERVICE_UUID)

    /**
     * Companion advertisement: manufacturer 0x0059 type 0x5A + Link Loss + Device Info service data.
     */
    private fun hasFindHubTagCompanionSignature(scanRecord: ScanRecordCompat): Boolean {
        val manufacturerData =
            scanRecord.getManufacturerSpecificData(FIND_HUB_TAG_COMPANION_MANUFACTURER_ID)
                ?: return false
        if (manufacturerData.size < 2) return false
        if ((manufacturerData[1].toInt() and 0xFF) != FIND_HUB_TAG_COMPANION_TYPE_BYTE) return false
        return hasServiceUuid(scanRecord, LINK_LOSS_SERVICE_UUID) &&
            hasServiceData(scanRecord, DEVICE_INFO_SERVICE_UUID)
    }

    private fun decodeFromFindHubTagSignature(deviceInfo: BluetoothDeviceInfo): FindHubInfo? {
        val scanRecord = deviceInfo.scanInfo?.scanRecord ?: return null

        val feaaServiceData = getFeaaServiceData(scanRecord)
        // Prefer rich FEAA detail when the tag also advertises FMDN (enrichment only).
        if (feaaServiceData != null && isGoogleFindHubServiceData(feaaServiceData)) {
            decodeFeaaPayload(scanRecord, feaaServiceData)?.let { enriched ->
                return enriched.copy(serviceUuid = matchedServiceUuid(scanRecord))
            }
        }

        val fastPairServiceData =
            getServiceData(scanRecord, FAST_PAIR_SERVICE_UUID)
                ?: findFastPairServiceDataInRawBytes(scanRecord.bytes)
        val companionManufacturerData =
            scanRecord.getManufacturerSpecificData(FIND_HUB_TAG_COMPANION_MANUFACTURER_ID)
        val frameTypeValue = feaaServiceData?.firstOrNull()?.toInt()?.and(0xFF)
        val frameType =
            when (frameTypeValue) {
                FRAME_TYPE_UTP -> FindHubFrameType.UNWANTED_TRACKING_PROTECTION
                FRAME_TYPE_NORMAL -> FindHubFrameType.NORMAL
                else -> FindHubFrameType.NORMAL
            }

        val rawPayload =
            feaaServiceData
                ?: fastPairServiceData
                ?: companionManufacturerData
                ?: getServiceData(scanRecord, DEVICE_INFO_SERVICE_UUID)

        return FindHubInfo(
            curve = FindHubCurve.UNKNOWN,
            ephemeralIdentifier = deviceInfo.address.replace(":", "").uppercase(Locale.US),
            unwantedTrackingProtection = frameType == FindHubFrameType.UNWANTED_TRACKING_PROTECTION,
            batteryState = null,
            hashedFlags = null,
            advertisementStructure = scanRecord.bytes?.let { BleAdvertisementStructure.from(it) },
            serviceUuid = matchedServiceUuid(scanRecord),
            frameType = frameType,
            frameTypeHex =
                frameTypeValue?.let {
                    String.format(Locale.US, "0x%02X", it)
                } ?: "N/A",
            serviceDataLength = rawPayload?.size ?: 0,
            eidLength = feaaServiceData?.let { maxOf(it.size - 1, 0) } ?: 0,
            hashedFlagsPresent = false,
            rawPayloadHex =
                rawPayload?.let { BleFormat.bytesToHex(it) }
                    ?: "Detected via Find Hub Tag Signature",
        )
    }

    private fun matchedServiceUuid(scanRecord: ScanRecordCompat): String =
        when {
            hasServiceUuid(scanRecord, FIND_HUB_TAG_SERVICE_UUID) -> {
                FIND_HUB_TAG_SERVICE_UUID.toString().uppercase(Locale.US)
            }

            hasServiceUuid(scanRecord, FAST_PAIR_SERVICE_UUID) ||
                hasServiceData(scanRecord, FAST_PAIR_SERVICE_UUID) -> {
                FAST_PAIR_SERVICE_UUID_HEX
            }

            hasFindHubTagCompanionSignature(scanRecord) -> {
                "0x1803/0x180A"
            }

            else -> {
                FIND_HUB_TAG_SERVICE_UUID.toString().uppercase(Locale.US)
            }
        }

    // region Sticky

    private fun rememberFindHubAddress(address: String) {
        recentFindHubByAddress[address.uppercase(Locale.US)] = SystemClock.elapsedRealtime()
    }

    private fun forgetFindHubAddress(address: String) {
        recentFindHubByAddress.remove(address.uppercase(Locale.US))
    }

    private fun hasRecentFindHubEvidence(address: String): Boolean {
        val key = address.uppercase(Locale.US)
        val seenAt = recentFindHubByAddress[key] ?: return false
        if (SystemClock.elapsedRealtime() - seenAt > FMDN_STICKY_TTL_MS) {
            recentFindHubByAddress.remove(key)
            return false
        }
        return true
    }

    // region FEAA parse (enrichment)

    private fun decodeFeaaPayload(
        scanRecord: ScanRecordCompat,
        serviceData: ByteArray,
    ): FindHubInfo? {
        val frameTypeValue = serviceData[0].toInt() and 0xFF
        val frameType =
            if (frameTypeValue == FRAME_TYPE_UTP) {
                FindHubFrameType.UNWANTED_TRACKING_PROTECTION
            } else {
                FindHubFrameType.NORMAL
            }

        val parsedPayload = parseCurveAndEid(serviceData) ?: return null
        val hashedFlagsByte = parsedPayload.hashedFlags
        val utpFromFrameType = frameType == FindHubFrameType.UNWANTED_TRACKING_PROTECTION
        val utpFromHashedFlags =
            hashedFlagsByte?.let { (it.toInt() and 0xFF) and 0x80 != 0 } == true

        return FindHubInfo(
            curve = parsedPayload.curve,
            ephemeralIdentifier = BleFormat.bytesToHex(parsedPayload.eid),
            unwantedTrackingProtection = utpFromFrameType || utpFromHashedFlags,
            batteryState = hashedFlagsByte?.let { parseBatteryState(it) },
            hashedFlags =
                hashedFlagsByte?.let {
                    String.format(Locale.US, "0x%02X", it.toInt() and 0xFF)
                },
            advertisementStructure = BleAdvertisementStructure.from(scanRecord.bytes),
            serviceUuid = FEAA_SERVICE_UUID_HEX,
            frameType = frameType,
            frameTypeHex = String.format(Locale.US, "0x%02X", frameTypeValue),
            serviceDataLength = serviceData.size,
            eidLength = parsedPayload.eid.size,
            hashedFlagsPresent = hashedFlagsByte != null,
            rawPayloadHex = BleFormat.bytesToHex(serviceData),
        )
    }

    private fun getFeaaServiceData(scanRecord: ScanRecordCompat): ByteArray? {
        getServiceData(scanRecord, SERVICE_UUID)?.let { return it }
        scanRecord.serviceData
            ?.entries
            ?.firstOrNull { (uuid, _) ->
                BluetoothUuid.is16BitUuid(uuid) &&
                    BluetoothUuid.getServiceIdentifierFromParcelUuid(uuid) == 0xFEAA
            }?.value
            ?.let { return it }
        return findFeaaServiceDataInRawBytes(scanRecord.bytes)
    }

    private fun findFeaaServiceDataInRawBytes(bytes: ByteArray?): ByteArray? {
        if (bytes == null) return null
        var index = 0
        while (index < bytes.size) {
            val length = bytes[index].toInt() and 0xFF
            if (length == 0) break
            val fieldEnd = index + length + 1
            if (fieldEnd > bytes.size) break
            val fieldType = bytes[index + 1].toInt() and 0xFF
            if (fieldType == DATA_TYPE_SERVICE_DATA && length >= 3) {
                val uuidLow = bytes[index + 2].toInt() and 0xFF
                val uuidHigh = bytes[index + 3].toInt() and 0xFF
                if (uuidLow == 0xAA && uuidHigh == 0xFE) {
                    val payload = bytes.copyOfRange(index + 4, fieldEnd)
                    if (isGoogleFindHubServiceData(payload)) return payload
                }
            }
            index = fieldEnd
        }
        return null
    }

    private fun findFastPairServiceDataInRawBytes(bytes: ByteArray?): ByteArray? {
        if (bytes == null) return null
        var index = 0
        while (index < bytes.size) {
            val length = bytes[index].toInt() and 0xFF
            if (length == 0) break
            val fieldEnd = index + length + 1
            if (fieldEnd > bytes.size) break
            val fieldType = bytes[index + 1].toInt() and 0xFF
            if (fieldType == DATA_TYPE_SERVICE_DATA && length >= 3) {
                val uuidLow = bytes[index + 2].toInt() and 0xFF
                val uuidHigh = bytes[index + 3].toInt() and 0xFF
                if (uuidLow == 0x2C && uuidHigh == 0xFE) {
                    return bytes.copyOfRange(index + 4, fieldEnd)
                }
            }
            index = fieldEnd
        }
        return null
    }

    private fun getServiceData(
        scanRecord: ScanRecordCompat,
        serviceUuid: ParcelUuid,
    ): ByteArray? {
        scanRecord.serviceData?.get(serviceUuid)?.let { return it }
        val expected = serviceUuid.uuid.toString().uppercase(Locale.US)
        return scanRecord.serviceData
            ?.entries
            ?.firstOrNull { (uuid, _) ->
                uuid.uuid.toString().uppercase(Locale.US) == expected
            }?.value
    }

    private fun hasServiceUuid(
        scanRecord: ScanRecordCompat,
        serviceUuid: ParcelUuid,
    ): Boolean {
        val expected = serviceUuid.uuid.toString().uppercase(Locale.US)
        return scanRecord.serviceUuids.orEmpty().any {
            it.uuid.toString().uppercase(Locale.US) == expected
        }
    }

    private fun hasServiceData(
        scanRecord: ScanRecordCompat,
        serviceUuid: ParcelUuid,
    ): Boolean =
        getServiceData(scanRecord, serviceUuid) != null ||
            (
                serviceUuid == FAST_PAIR_SERVICE_UUID &&
                    findFastPairServiceDataInRawBytes(scanRecord.bytes) != null
            ) ||
            (
                serviceUuid == DEVICE_INFO_SERVICE_UUID &&
                    getServiceData(scanRecord, DEVICE_INFO_SERVICE_UUID) != null
            )

    private fun parseCurveAndEid(serviceData: ByteArray): ParsedPayload? {
        val payloadLength = serviceData.size - 1
        if (payloadLength < EID_LENGTH_160) return null
        return if (payloadLength >= EID_LENGTH_256) {
            val eidEnd = 1 + EID_LENGTH_256
            ParsedPayload(
                curve = FindHubCurve.SECP256R1,
                eid = serviceData.copyOfRange(1, eidEnd),
                hashedFlags = serviceData.getOrNull(eidEnd),
            )
        } else {
            val eidEnd = 1 + EID_LENGTH_160
            ParsedPayload(
                curve = FindHubCurve.SECP160R1,
                eid = serviceData.copyOfRange(1, eidEnd),
                hashedFlags = serviceData.getOrNull(eidEnd),
            )
        }
    }

    private data class ParsedPayload(
        val curve: FindHubCurve,
        val eid: ByteArray,
        val hashedFlags: Byte?,
    )

    private fun parseBatteryState(hashedFlags: Byte): FindHubBatteryState {
        val batteryBits = (hashedFlags.toInt() and 0xFF) shr 5 and 0x03
        return when (batteryBits) {
            0 -> FindHubBatteryState.UNSUPPORTED
            1 -> FindHubBatteryState.NORMAL
            2 -> FindHubBatteryState.LOW
            else -> FindHubBatteryState.CRITICALLY_LOW
        }
    }

    // endregion
}
