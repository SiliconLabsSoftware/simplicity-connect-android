package com.siliconlabs.bledemo.features.demo.connected_lighting.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import java.util.Locale
import java.util.UUID

object ConnectedLightingLogValueDecoder {
    private const val SOURCE_ADDRESS_LENGTH = 8
    private const val UNKNOWN_SOURCE_ADDRESS = "00:00:00:00:00:00:00:00"

    fun protocolLabel(
        context: Context,
        gattService: GattService,
    ): String =
        when (gattService) {
            GattService.ProprietaryLightService -> context.getString(R.string.light_demo_protocol_proprietary)
            GattService.ZigbeeLightService -> context.getString(R.string.light_demo_protocol_zigbee)
            GattService.ConnectLightService -> context.getString(R.string.light_demo_protocol_connect)
            GattService.ThreadLightService -> context.getString(R.string.light_demo_protocol_thread)
            GattService.TheDMP -> context.getString(R.string.connected_device_protocol_aws_iot_lock)
            GattService.TheAmazonSideWalk -> context.getString(R.string.activity_log_service_amazon_sidewalk)
            else -> gattService.name
        }

    fun protocolLabelFromServiceUuid(
        context: Context,
        uuid: UUID,
    ): String? {
        val gattService = GattService.fromUuid(uuid) ?: return null
        return if (isConnectedLightingService(gattService)) {
            protocolLabel(context, gattService)
        } else {
            null
        }
    }

    fun protocolDisplayName(
        context: Context,
        gattService: GattService,
    ): String = protocolLabel(context, gattService)

    fun protocolArchiveSuffix(
        context: Context,
        gattService: GattService,
    ): String = protocolLabel(context, gattService)

    fun formatConnectedDeviceArchiveName(
        context: Context,
        baseDemoName: String,
        gattService: GattService?,
    ): String {
        val protocol = gattService?.let { protocolLabel(context, it) } ?: return baseDemoName
        return "$baseDemoName ($protocol)"
    }

    fun normalizeLegacyDemoName(demoName: String): String {
        var normalized = demoName
        LEGACY_DEMO_NAME_REPLACEMENTS.forEach { (old, new) ->
            normalized = normalized.replace(old, new)
        }
        return normalized
    }

    fun isConnectedLightingService(gattService: GattService): Boolean =
        when (gattService) {
            GattService.ProprietaryLightService,
            GattService.ZigbeeLightService,
            GattService.ConnectLightService,
            GattService.ThreadLightService,
            GattService.TheDMP,
            GattService.TheAmazonSideWalk,
            -> true

            else -> false
        }

    fun lightValueText(
        context: Context,
        gattService: GattService?,
        value: ByteArray?,
    ): String? {
        val byteValue = value?.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        val isOn = byteValue != 0
        return if (usesLockSemantics(gattService)) {
            if (isOn) {
                context.getString(R.string.activity_log_value_light_locked)
            } else {
                context.getString(R.string.activity_log_value_light_unlocked)
            }
        } else if (isOn) {
            context.getString(R.string.activity_log_value_light_on)
        } else {
            context.getString(R.string.activity_log_value_light_off)
        }
    }

    fun triggerSourceValueText(
        context: Context,
        gattService: GattService?,
        value: ByteArray?,
    ): String? {
        val rawValue = value?.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        val source = mapTriggerSource(gattService, rawValue)
        return triggerSourceLabel(context, source)
    }

    fun mapTriggerSource(
        gattService: GattService?,
        rawValue: Int,
    ): TriggerSource {
        var source = TriggerSource.forValue(rawValue)
        when {
            gattService == GattService.ProprietaryLightService && source == TriggerSource.ZIGBEE -> {
                source = TriggerSource.PROPRIETARY
            }

            gattService == GattService.ConnectLightService -> {
                source = TriggerSource.CONNECT
            }

            gattService == GattService.ThreadLightService -> {
                source = TriggerSource.THREAD
            }

            gattService == GattService.TheDMP && rawValue == TriggerSource.ZIGBEE.value -> {
                source = TriggerSource.AWS
            }
        }
        return source
    }

    fun sourceAddressValueText(
        context: Context,
        value: ByteArray?,
    ): String? {
        if (value == null || value.isEmpty()) return null
        var sourceAddress = ""
        var i = 0
        while (i < SOURCE_ADDRESS_LENGTH && i < value.size) {
            sourceAddress +=
                String.format(
                    Locale.US,
                    if (i < SOURCE_ADDRESS_LENGTH - 1) "%02x:" else "%02x",
                    value[i].toInt() and 0xFF,
                )
            i++
        }
        if (sourceAddress == UNKNOWN_SOURCE_ADDRESS) {
            return context.getString(R.string.activity_log_value_source_unknown)
        }
        return StringBuffer(sourceAddress).reverse().toString()
    }

    fun isConnectedLightingCharacteristic(characteristicUuid: UUID): Boolean =
        when (GattCharacteristic.fromUuid(characteristicUuid)) {
            GattCharacteristic.Light,
            GattCharacteristic.TriggerSource,
            GattCharacteristic.SourceAddress,
            -> true

            else -> false
        }

    private fun usesLockSemantics(gattService: GattService?): Boolean =
        gattService == GattService.TheDMP || gattService == GattService.TheAmazonSideWalk

    private fun triggerSourceLabel(
        context: Context,
        source: TriggerSource,
    ): String =
        when (source) {
            TriggerSource.UNKNOWN -> context.getString(R.string.activity_log_value_source_unknown)
            TriggerSource.BLUETOOTH -> context.getString(R.string.light_demo_protocol_bluetooth)
            TriggerSource.ZIGBEE -> context.getString(R.string.light_demo_protocol_zigbee)
            TriggerSource.BUTTON -> context.getString(R.string.light_demo_local_control)
            TriggerSource.PROPRIETARY -> context.getString(R.string.light_demo_protocol_proprietary)
            TriggerSource.CONNECT -> context.getString(R.string.light_demo_protocol_connect)
            TriggerSource.THREAD -> context.getString(R.string.light_demo_protocol_thread)
            TriggerSource.AWS -> context.getString(R.string.activity_log_value_source_aws_iot)
            TriggerSource.SMART_LOCK -> context.getString(R.string.smart_lock_demo_dashboard)
        }

    private val LEGACY_DEMO_NAME_REPLACEMENTS =
        listOf(
            "(Dynamic Multiprotocol (DMP))" to "(AWS IoT Lock)",
            "(DMP)" to "(AWS IoT Lock)",
            "(TheDMP)" to "(AWS IoT Lock)",
            "(Proprietary Light)" to "(Proprietary)",
            "(Zigbee Light)" to "(Zigbee)",
            "(Connect Light)" to "(Connect)",
            "(Thread Light)" to "(Thread)",
        )
}
