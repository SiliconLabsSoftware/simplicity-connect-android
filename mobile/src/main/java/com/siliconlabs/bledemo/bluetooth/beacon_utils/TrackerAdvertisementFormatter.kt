package com.siliconlabs.bledemo.bluetooth.beacon_utils

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub.FindHubBatteryState
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub.FindHubCurve
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub.FindHubFrameType
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findhub.FindHubInfo
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMyBatteryState
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMyDetectionSource
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMyInfo
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMyState
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMySubtype
import java.util.Locale

object TrackerAdvertisementFormatter {
    fun formatStructureSection(
        context: Context,
        structure: BleAdvertisementStructure?,
    ): String {
        if (structure == null) return ""

        return StringBuilder()
            .apply {
                appendLine(context, R.string.adv_label_total_length, "${structure.totalLength} B")
                if (structure.fields.isNotEmpty()) {
                    appendLine(context, R.string.adv_label_ad_structure, structure.adTypeSummary)
                }
                if (structure.serviceUuidSummary.isNotEmpty()) {
                    appendLine(context, R.string.adv_label_service_uuids, structure.serviceUuidSummary)
                }
                if (structure.manufacturerIdSummary.isNotEmpty()) {
                    appendLine(context, R.string.adv_label_manufacturer_ids, structure.manufacturerIdSummary)
                }
                structure.flagsValue?.let {
                    appendLine(context, R.string.adv_label_flags, String.format(Locale.US, "0x%02X", it))
                }
                structure.txPowerLevel?.let {
                    if (it != Int.MIN_VALUE) {
                        appendLine(context, R.string.adv_label_tx_power, "$it dBm")
                    }
                }
            }.toString()
            .trimEnd()
    }

    fun formatFindMyDetails(
        context: Context,
        info: FindMyInfo,
    ): String {
        if (!info.hasManufacturerPayload) {
            return formatFindMySignatureDetails(context, info)
        }

        val useLabel =
            context.getString(
                when (info.state) {
                    FindMyState.NEARBY -> R.string.find_my_state_nearby
                    FindMyState.SEPARATED -> R.string.find_my_state_separated
                    FindMyState.UNKNOWN -> R.string.find_my_state_unknown
                },
            )
        val securityLabel =
            context.getString(
                when (info.state) {
                    FindMyState.NEARBY -> R.string.find_my_security_nearby
                    FindMyState.SEPARATED -> R.string.find_my_security_separated
                    FindMyState.UNKNOWN -> R.string.find_my_security_unknown
                },
            )
        val locationUnavailable = context.getString(R.string.find_my_location_not_in_advertisement)

        return StringBuilder()
            .apply {
                appendLine(context, R.string.find_my_label_subtype, findMySubtypeLabel(context, info.subtype))
                appendLine(context, R.string.find_my_label_use, useLabel)
                appendLine(context, R.string.find_my_label_security_type, securityLabel)
                appendLine(context, R.string.find_my_label_battery, findMyBatteryLabel(context, info.batteryState))
                appendLine(context, R.string.find_my_label_latitude, locationUnavailable)
                appendLine(context, R.string.find_my_label_longitude, locationUnavailable)
                appendLine(
                    context,
                    R.string.find_my_label_maintained,
                    yesNo(context, info.maintained),
                )
                append("<br>")

                formatStructureSection(context, info.advertisementStructure).takeIf { it.isNotEmpty() }?.let {
                    append(it).append("<br>")
                }

                appendLine(context, R.string.adv_label_manufacturer_data, context.getString(R.string.adv_value_present))
                appendLine(context, R.string.adv_label_company_id, info.companyId.orEmpty())
                appendLine(context, R.string.adv_label_payload_type, info.payloadType.orEmpty())
                appendLine(
                    context,
                    R.string.adv_label_declared_payload_length,
                    info.declaredPayloadLength?.let { "$it B" }.orEmpty(),
                )
                appendLine(
                    context,
                    R.string.adv_label_actual_data_length,
                    info.actualManufacturerDataLength?.let { "$it B" }.orEmpty(),
                )
                info.statusByte?.let {
                    appendLine(context, R.string.adv_label_status_byte, it)
                }
                appendLine(
                    context,
                    R.string.adv_label_static_random_address,
                    yesNo(context, info.staticRandomAddress),
                )
                appendLine(context, R.string.find_my_label_state, useLabel)
                info.publicKeyBits?.let {
                    appendLine(context, R.string.adv_label_public_key_bits, it)
                }
                appendLine(context, R.string.find_my_label_public_key_address, info.publicKeyFromAddress)
                info.publicKeyFragment?.let {
                    appendLine(context, R.string.find_my_label_public_key_fragment, it)
                }
                info.hint?.let {
                    appendLine(context, R.string.find_my_label_hint, it)
                }
                info.rawPayloadHex?.let {
                    appendLine(context, R.string.find_my_label_raw_payload, it)
                }
            }.toString()
            .trimEnd()
    }

    private fun formatFindMySignatureDetails(
        context: Context,
        info: FindMyInfo,
    ): String =
        StringBuilder()
            .apply {
                appendLine(context, R.string.find_my_label_subtype, findMySubtypeLabel(context, info.subtype))
                appendLine(
                    context,
                    R.string.find_my_label_detection_source,
                    findMyDetectionSourceLabel(context, info.detectionSource),
                )
                info.matchedServiceUuid?.let {
                    appendLine(context, R.string.find_my_label_matched_service_uuid, it)
                }
                appendLine(context, R.string.find_my_label_public_key_address, info.publicKeyFromAddress)
                appendLine(
                    context,
                    R.string.adv_label_static_random_address,
                    yesNo(context, info.staticRandomAddress),
                )
                appendLine(context, R.string.find_my_signature_detected, context.getString(R.string.adv_value_yes))
                info.rawPayloadHex?.let {
                    appendLine(context, R.string.find_my_label_raw_payload, it)
                }
                formatStructureSection(context, info.advertisementStructure).takeIf { it.isNotEmpty() }?.let {
                    append("<br>").append(it)
                }
            }.toString()
            .trimEnd()

    fun formatFindHubDetails(
        context: Context,
        info: FindHubInfo,
    ): String =
        StringBuilder()
            .apply {
                formatStructureSection(context, info.advertisementStructure).takeIf { it.isNotEmpty() }?.let {
                    append(it).append("<br>")
                }

                appendLine(context, R.string.adv_label_service_uuid, info.serviceUuid)
                appendLine(context, R.string.adv_label_frame_type, "${info.frameTypeHex} (${frameTypeLabel(context, info.frameType)})")
                appendLine(context, R.string.adv_label_service_data_length, "${info.serviceDataLength} B")
                appendLine(context, R.string.adv_label_eid_length, "${info.eidLength} B")
                appendLine(
                    context,
                    R.string.adv_label_hashed_flags_present,
                    yesNo(context, info.hashedFlagsPresent),
                )

                appendLine(
                    context,
                    R.string.find_hub_label_curve,
                    context.getString(
                        when (info.curve) {
                            FindHubCurve.SECP160R1 -> R.string.find_hub_curve_secp160r1
                            FindHubCurve.SECP256R1 -> R.string.find_hub_curve_secp256r1
                            FindHubCurve.UNKNOWN -> R.string.find_hub_curve_unknown
                        },
                    ),
                )
                appendLine(context, R.string.find_hub_label_ephemeral_id, info.ephemeralIdentifier)
                appendLine(
                    context,
                    R.string.find_hub_label_utp,
                    context.getString(
                        if (info.unwantedTrackingProtection) {
                            R.string.find_hub_utp_active
                        } else {
                            R.string.find_hub_utp_inactive
                        },
                    ),
                )
                info.batteryState?.let {
                    appendLine(context, R.string.find_my_label_battery, findHubBatteryLabel(context, it))
                }
                info.hashedFlags?.let {
                    appendLine(context, R.string.find_hub_label_hashed_flags, it)
                }
                info.rawPayloadHex?.let {
                    appendLine(context, R.string.find_hub_label_raw_payload, it)
                }
            }.toString()
            .trimEnd()

    private fun findMySubtypeLabel(
        context: Context,
        subtype: FindMySubtype,
    ): String {
        val resId =
            when (subtype) {
                FindMySubtype.AIR_TAG -> R.string.find_my_subtype_air_tag
                FindMySubtype.FIND_MY_ACCESSORY -> R.string.find_my_subtype_accessory
                FindMySubtype.FIND_MY_DEVICE -> R.string.find_my_subtype_device
                FindMySubtype.UNKNOWN -> R.string.find_my_subtype_unknown
            }
        return context.getString(resId)
    }

    private fun findMyDetectionSourceLabel(
        context: Context,
        source: FindMyDetectionSource,
    ): String {
        val resId =
            when (source) {
                FindMyDetectionSource.MANUFACTURER_PAYLOAD -> R.string.find_my_detection_manufacturer
                FindMyDetectionSource.SERVICE_UUID -> R.string.find_my_detection_service_uuid
                FindMyDetectionSource.NAME_HINT -> R.string.find_my_detection_name_hint
            }
        return context.getString(resId)
    }

    private fun frameTypeLabel(
        context: Context,
        frameType: FindHubFrameType,
    ): String =
        when (frameType) {
            FindHubFrameType.NORMAL -> {
                context.getString(R.string.find_hub_frame_type_normal)
            }

            FindHubFrameType.UNWANTED_TRACKING_PROTECTION -> {
                context.getString(R.string.find_hub_frame_type_utp)
            }
        }

    private fun findMyBatteryLabel(
        context: Context,
        batteryState: FindMyBatteryState?,
    ): String {
        val resId =
            when (batteryState) {
                FindMyBatteryState.FULL -> R.string.find_my_battery_full
                FindMyBatteryState.MEDIUM -> R.string.find_my_battery_medium
                FindMyBatteryState.LOW -> R.string.find_my_battery_low
                FindMyBatteryState.CRITICALLY_LOW -> R.string.find_my_battery_critically_low
                null -> R.string.find_my_battery_unknown
            }
        return context.getString(resId)
    }

    private fun findHubBatteryLabel(
        context: Context,
        batteryState: FindHubBatteryState,
    ): String {
        val resId =
            when (batteryState) {
                FindHubBatteryState.UNSUPPORTED -> R.string.find_hub_battery_unsupported
                FindHubBatteryState.NORMAL -> R.string.find_hub_battery_normal
                FindHubBatteryState.LOW -> R.string.find_hub_battery_low
                FindHubBatteryState.CRITICALLY_LOW -> R.string.find_hub_battery_critically_low
            }
        return context.getString(resId)
    }

    private fun yesNo(
        context: Context,
        value: Boolean,
    ): String = context.getString(if (value) R.string.adv_value_yes else R.string.adv_value_no)

    private fun StringBuilder.appendLine(
        context: Context,
        labelResId: Int,
        value: String,
    ) {
        append(context.getString(labelResId)).append(": ").append(value).append("<br>")
    }
}
