package com.siliconlabs.bledemo.features.activity_log.data

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.connected_lighting.models.ConnectedLightingLogValueDecoder

object ActivityLogSessionDisplay {
    const val MAX_CUSTOM_NAME_LENGTH = 64

    fun displayName(
        customName: String?,
        demoName: String,
    ): String = customName?.trim()?.takeIf { it.isNotEmpty() } ?: demoName

    fun isBleBrowserDemo(demoType: String): Boolean = demoType == ActivityLogDemoTypes.BLE_BROWSER

    fun bleBrowserCardTitle(
        context: Context,
        deviceName: String,
    ): String {
        val deviceLabel = deviceName.trim().ifBlank { context.getString(R.string.unknown) }
        return context.getString(R.string.activity_log_ble_browser_card_title, deviceLabel)
    }

    fun displayBleBrowserName(
        context: Context,
        customName: String?,
        deviceName: String,
    ): String = displayName(customName, bleBrowserCardTitle(context, deviceName))

    fun formatDemoNameForDisplay(
        demoType: String,
        demoName: String,
    ): String =
        when (demoType) {
            ActivityLogDemoTypes.MATTER_DEMO -> {
                normalizeMatterSessionTitle(demoName)
            }

            ActivityLogDemoTypes.CONNECTED_DEVICE -> {
                ConnectedLightingLogValueDecoder.normalizeLegacyDemoName(demoName)
            }

            ActivityLogDemoTypes.CHANNEL_SOUNDING_INITIATOR,
            ActivityLogDemoTypes.CHANNEL_SOUNDING_REFLECTOR,
            -> {
                demoName
            }

            ActivityLogDemoTypes.CHANNEL_SOUNDING -> {
                when {
                    demoName.contains("Reflector", ignoreCase = true) -> demoName
                    demoName.contains("Initiator", ignoreCase = true) -> demoName
                    else -> "Channel Sounding (Initiator)"
                }
            }

            else -> {
                demoName
            }
        }

    fun displayName(
        customName: String?,
        demoType: String,
        demoName: String,
    ): String = displayName(customName, formatDemoNameForDisplay(demoType, demoName))

    fun showDemoTypeSubtitle(
        customName: String?,
        demoName: String,
    ): Boolean = customName?.trim()?.isNotEmpty() == true

    fun normalizeCustomName(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        return trimmed.take(MAX_CUSTOM_NAME_LENGTH)
    }

    fun formatSessionDate(endedAtEpochMs: Long): String = SESSION_DATE_FORMAT.format(java.util.Date(endedAtEpochMs))

    private val SESSION_DATE_FORMAT =
        java.text.SimpleDateFormat("ddMMMM yyyy hh:mma", java.util.Locale.ENGLISH)

    private val MATTER_SESSION_TITLE_PATTERN =
        Regex("""Matter .+ Demo \(.+\)""")

    private val LEGACY_MATTER_SESSION_TITLE_PATTERN =
        Regex("""Matter Demo \((.+?) — (.+)\)""")

    private fun normalizeMatterSessionTitle(demoName: String): String {
        if (MATTER_SESSION_TITLE_PATTERN.matches(demoName)) {
            return demoName
        }
        val legacyMatch = LEGACY_MATTER_SESSION_TITLE_PATTERN.find(demoName) ?: return demoName
        val deviceLabel = normalizeMatterSessionDeviceLabel(legacyMatch.groupValues[1].trim())
        val networkLabel = legacyMatch.groupValues[2].trim()
        return "Matter $deviceLabel Demo ($networkLabel)"
    }

    private fun normalizeMatterSessionDeviceLabel(deviceLabel: String): String =
        when (deviceLabel) {
            "Air Quality Sensor" -> "Air Quality"
            "Electric Vehicles" -> "EVSE"
            "Light Switch" -> "Switch"
            else -> deviceLabel
        }
}
