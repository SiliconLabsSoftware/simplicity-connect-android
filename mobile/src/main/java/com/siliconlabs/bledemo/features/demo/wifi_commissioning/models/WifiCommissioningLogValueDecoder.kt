package com.siliconlabs.bledemo.features.demo.wifi_commissioning.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.utils.Converters
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object WifiCommissioningLogValueDecoder {
    enum class ReadContext {
        SINGLE_AFTER_WRITE,
        POLLING_JOIN,
    }

    private val wifiCharacteristicUuids =
        setOf(
            GattCharacteristic.WifiCommissioningWrite.uuid,
            GattCharacteristic.WifiCommissioningRead.uuid,
            GattCharacteristic.WifiCommissioningNotify.uuid,
        )

    private val selectedNetworkByDevice = ConcurrentHashMap<String, String>()
    private val readContextByDevice = ConcurrentHashMap<String, ReadContext>()

    fun isWifiCommissioningCharacteristic(uuid: UUID): Boolean = uuid in wifiCharacteristicUuids

    fun characteristicShortUuid(uuid: UUID): String =
        when (GattCharacteristic.fromUuid(uuid)) {
            GattCharacteristic.WifiCommissioningWrite -> "1AA1"
            GattCharacteristic.WifiCommissioningRead -> "1BB1"
            GattCharacteristic.WifiCommissioningNotify -> "1CC1"
            else -> uuid.toString().uppercase(Locale.US)
        }

    fun characteristicRoleLabel(
        context: Context,
        uuid: UUID,
    ): String? =
        when (GattCharacteristic.fromUuid(uuid)) {
            GattCharacteristic.WifiCommissioningWrite -> {
                context.getString(R.string.activity_log_wifi_role_write)
            }

            GattCharacteristic.WifiCommissioningRead -> {
                context.getString(R.string.activity_log_wifi_role_read)
            }

            GattCharacteristic.WifiCommissioningNotify -> {
                context.getString(R.string.activity_log_wifi_role_notify)
            }

            else -> {
                null
            }
        }

    fun readContextLabel(
        context: Context,
        readContext: ReadContext,
    ): String =
        when (readContext) {
            ReadContext.SINGLE_AFTER_WRITE -> {
                context.getString(R.string.activity_log_wifi_read_context_single)
            }

            ReadContext.POLLING_JOIN -> {
                context.getString(R.string.activity_log_wifi_read_context_polling)
            }
        }

    fun setSelectedNetwork(
        deviceAddress: String,
        network: String?,
    ) {
        if (network.isNullOrBlank()) {
            selectedNetworkByDevice.remove(deviceAddress)
        } else {
            selectedNetworkByDevice[deviceAddress] = network
        }
    }

    fun getSelectedNetwork(deviceAddress: String): String? = selectedNetworkByDevice[deviceAddress]

    fun setReadContext(
        deviceAddress: String?,
        readContext: ReadContext?,
    ) {
        if (deviceAddress.isNullOrBlank() || readContext == null) return
        readContextByDevice[deviceAddress] = readContext
    }

    fun consumeReadContext(deviceAddress: String?): ReadContext? {
        if (deviceAddress.isNullOrBlank()) return null
        return readContextByDevice.remove(deviceAddress)
    }

    fun securityModeLabel(mode: SecurityMode): String =
        when (mode) {
            SecurityMode.OPEN -> "Open"
            SecurityMode.WPA -> "WPA"
            SecurityMode.WPA2 -> "WPA2"
            SecurityMode.WEP -> "WEP"
            SecurityMode.EAP_WPA -> "EAP WPA"
            SecurityMode.EAP_WPA2 -> "EAP WPA2"
            SecurityMode.WPA_WPA2 -> "WPA/WPA2"
            SecurityMode.WPA3 -> "WPA3"
            SecurityMode.WPA2_WPA3 -> "WPA2/WPA3"
            SecurityMode.OWE -> "OWE"
            SecurityMode.OWE_TRANSITION -> "OWE Transition"
            SecurityMode.WPA3_EAP -> "WPA3 EAP"
            SecurityMode.WPA3_EAP_192 -> "WPA3 EAP 192"
            SecurityMode.WPA2_WPA3_EAP -> "WPA2/WPA3 EAP"
            SecurityMode.WPA3_SAE_EXT -> "WPA3 SAE Ext"
            SecurityMode.UNKNOWN -> "Unknown"
        }

    fun formatWriteDetailLines(
        context: Context,
        value: ByteArray?,
        deviceAddress: String?,
    ): List<String> {
        if (value == null || value.isEmpty()) return emptyList()
        val command = parseSendCommand(value) ?: return emptyList()
        val lines = mutableListOf<String>()
        val commandLabelRes =
            when (command) {
                BoardCommand.Send.SCAN -> R.string.activity_log_wifi_command_scan
                BoardCommand.Send.GET_FIRMWARE_VERSION -> R.string.activity_log_wifi_command_firmware
                BoardCommand.Send.SSID -> R.string.activity_log_wifi_command_join
                BoardCommand.Send.SECURITY_TYPE -> R.string.activity_log_wifi_command_set_security
                BoardCommand.Send.PASSWORD -> R.string.activity_log_wifi_command_set_password
                BoardCommand.Send.CHECK_CONNECTION -> R.string.activity_log_wifi_command_connection_status
                BoardCommand.Send.DISCONNECTION -> R.string.activity_log_wifi_command_disconnect
                BoardCommand.Send.UNKNOWN -> return emptyList()
            }
        lines.add(
            context.getString(
                R.string.activity_log_wifi_command_label,
                context.getString(commandLabelRes),
            ),
        )
        when (command) {
            BoardCommand.Send.SSID -> {
                parsePayloadFromWrite(value)?.let { network ->
                    lines.add(context.getString(R.string.activity_log_wifi_network_label, network))
                    deviceAddress?.let { setSelectedNetwork(it, network) }
                } ?: getSelectedNetwork(deviceAddress.orEmpty())?.let { network ->
                    lines.add(context.getString(R.string.activity_log_wifi_network_label, network))
                }
            }

            BoardCommand.Send.SECURITY_TYPE -> {
                parsePayloadFromWrite(value)?.toIntOrNull()?.let { securityCode ->
                    val mode = SecurityMode.fromInt(securityCode)
                    lines.add(context.getString(R.string.activity_log_wifi_type_label, securityModeLabel(mode)))
                }
            }

            BoardCommand.Send.PASSWORD -> {
                parsePayloadFromWrite(value)?.let { password ->
                    lines.add(
                        context.getString(
                            R.string.activity_log_wifi_password_length_label,
                            password.length.toString(),
                        ),
                    )
                }
            }

            else -> {}
        }
        return lines
    }

    fun formatReadResponseLines(
        context: Context,
        value: ByteArray?,
        deviceAddress: String?,
    ): List<String> {
        if (value == null || value.size < 2) return emptyList()
        val response = BoardCommand.Response.fromInt(value[0].toInt() and 0xFF)
        val status = value[1].toInt() and 0xFF
        val lines = mutableListOf<String>()
        when (response) {
            BoardCommand.Response.CONNECTION -> {
                if (status == 1) {
                    lines.add(
                        context.getString(
                            R.string.activity_log_value_label,
                            context.getString(R.string.activity_log_wifi_value_connected),
                        ),
                    )
                    deviceAddress?.let { getSelectedNetwork(it) }?.let { network ->
                        lines.add(context.getString(R.string.activity_log_wifi_network_label, network))
                    }
                    if (value.size >= 14) {
                        lines.add(
                            context.getString(
                                R.string.activity_log_wifi_mac_label,
                                formatMacAddress(value.copyOfRange(3, 9)),
                            ),
                        )
                        lines.add(
                            context.getString(
                                R.string.activity_log_wifi_ip_label,
                                formatIpAddress(value.copyOfRange(10, 14)),
                            ),
                        )
                    }
                } else {
                    lines.add(
                        context.getString(
                            R.string.activity_log_value_label,
                            context.getString(R.string.activity_log_wifi_value_join_in_progress),
                        ),
                    )
                }
            }

            BoardCommand.Response.DISCONNECTION -> {
                val label =
                    if (status == 1) {
                        context.getString(R.string.activity_log_wifi_value_disconnected)
                    } else {
                        context.getString(R.string.activity_log_wifi_value_failed)
                    }
                lines.add(context.getString(R.string.activity_log_value_label, label))
            }

            BoardCommand.Response.CHECK_CONNECTION -> {
                val label =
                    if (status == 1) {
                        context.getString(R.string.activity_log_wifi_value_connected)
                    } else {
                        context.getString(R.string.activity_log_wifi_value_not_connected)
                    }
                lines.add(context.getString(R.string.activity_log_value_label, label))
            }

            BoardCommand.Response.FIRMWARE_VERSION -> {
                if (status > 0) {
                    formatFirmwareVersion(value)?.let { version ->
                        lines.add(context.getString(R.string.activity_log_value_label, version))
                    }
                }
            }

            BoardCommand.Response.UNKNOWN -> {}
        }
        return lines
    }

    fun formatNotificationValue(
        context: Context,
        value: ByteArray?,
    ): String? {
        if (value == null || value.size < 3) return null
        val securityMode = SecurityMode.fromInt(value[0].toInt() and 0xFF)
        val ssid = parseSsid(value) ?: return null
        val securityLabel = securityModeLabel(securityMode)
        return context.getString(R.string.activity_log_wifi_notify_value, ssid, securityLabel)
    }

    private fun parseSendCommand(value: ByteArray): BoardCommand.Send? {
        val text = String(value, Charsets.UTF_8).trim()
        if (text.isEmpty()) return null
        val code = text.first().digitToIntOrNull() ?: return null
        return BoardCommand.Send.entries.firstOrNull { it.value == code && it != BoardCommand.Send.UNKNOWN }
    }

    private fun parsePayloadFromWrite(value: ByteArray): String? {
        val text = String(value, Charsets.UTF_8).trim()
        if (text.length < 2) return null
        val remaining = text.substring(1)
        for (lengthDigits in listOf(2, 1, 3)) {
            if (remaining.length <= lengthDigits) continue
            val length = remaining.substring(0, lengthDigits).toIntOrNull() ?: continue
            val end = lengthDigits + length
            if (remaining.length >= end) {
                return remaining.substring(lengthDigits, end)
            }
        }
        return null
    }

    private fun parseSsid(value: ByteArray): String? {
        if (value.size <= 2) return null
        return String(value, 2, value.size - 2, Charsets.UTF_8)
            .replace(Regex("[\\x00-\\x1F]"), "")
            .trim()
            .ifBlank { null }
    }

    private fun formatMacAddress(rawData: ByteArray): String =
        buildString {
            rawData.forEachIndexed { index, byte ->
                val hexValue = Integer.toHexString(Converters.getIntFromTwosComplement(byte))
                append(hexValue)
                if (hexValue.length == 1) insert(length - 1, '0')
                if (index != rawData.size - 1) append(':')
            }
        }

    private fun formatIpAddress(rawData: ByteArray): String =
        buildString {
            rawData.forEachIndexed { index, byte ->
                append(Converters.getIntFromTwosComplement(byte))
                if (index != rawData.size - 1) append('.')
            }
        }

    private fun formatFirmwareVersion(value: ByteArray): String? {
        if (value.size < 9) return null
        return buildString {
            for (index in 2 until minOf(9, value.size)) {
                val byte = value[index]
                when (index) {
                    2, 3 -> {
                        append(byte.toUByte().toString(16).padStart(2, '0'))
                    }

                    in 4..7 -> {
                        append(".${byte.toUByte()}")
                    }

                    else -> {}
                }
            }
        }.ifBlank { null }
    }
}
