package com.siliconlabs.bledemo.features.demo.smartlock.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import java.util.UUID

object SmartLockLogValueDecoder {
    private const val CMD_QUERY: Byte = 0x39
    private const val CMD_LOCK: Byte = 0x01
    private const val CMD_UNLOCK: Byte = 0x00

    private val smartLockCharacteristicUuids =
        setOf(
            GattCharacteristic.WifiCommissioningWrite.uuid,
            GattCharacteristic.WifiCommissioningRead.uuid,
            GattCharacteristic.WifiCommissioningNotify.uuid,
        )

    fun isSmartLockCharacteristic(uuid: UUID): Boolean = uuid in smartLockCharacteristicUuids

    fun isSmartLockWriteCommand(value: ByteArray?): Boolean {
        if (value == null || value.size != 1) return false
        return value[0] == CMD_QUERY || value[0] == CMD_LOCK || value[0] == CMD_UNLOCK
    }

    fun isSmartLockPayload(value: ByteArray?): Boolean {
        if (value == null || value.isEmpty()) return false
        if (isSmartLockWriteCommand(value)) return true
        return parseLockState(value) != null
    }

    fun characteristicRoleLabel(
        context: Context,
        uuid: UUID,
    ): String? =
        when (GattCharacteristic.fromUuid(uuid)) {
            GattCharacteristic.WifiCommissioningWrite -> {
                context.getString(R.string.activity_log_smart_lock_role_write)
            }

            GattCharacteristic.WifiCommissioningNotify -> {
                context.getString(R.string.activity_log_smart_lock_role_notify)
            }

            GattCharacteristic.WifiCommissioningRead -> {
                context.getString(R.string.activity_log_smart_lock_role_read)
            }

            else -> {
                null
            }
        }

    fun formatWriteDetailLines(
        context: Context,
        value: ByteArray?,
    ): List<String> {
        if (!isSmartLockWriteCommand(value)) return emptyList()
        val commandLabel = commandLabel(context, value!![0]) ?: return emptyList()
        return listOf(context.getString(R.string.activity_log_smart_lock_command_label, commandLabel))
    }

    fun formatReadResponseLines(
        context: Context,
        value: ByteArray?,
    ): List<String> {
        val stateLabel = lockStateLabel(context, value) ?: return emptyList()
        return listOf(context.getString(R.string.activity_log_value_label, stateLabel))
    }

    fun formatNotificationValue(
        context: Context,
        value: ByteArray?,
    ): String? = lockStateLabel(context, value)

    fun formatMqttLockStatus(
        context: Context,
        message: String,
    ): String? {
        val lower = message.trim().lowercase()
        if (lower.contains(" from ble") || lower.contains(" from mqtt") || lower.contains(" is active")) {
            return null
        }
        return when {
            lower == "query" || lower == "lock" || lower == "unlock" -> {
                null
            }

            lower == "unlocked" -> {
                context.getString(R.string.activity_log_value_light_unlocked)
            }

            lower == "locked" -> {
                context.getString(R.string.activity_log_value_light_locked)
            }

            lower.contains("\"state\"") && Regex("\\bunlocked\\b").containsMatchIn(lower) -> {
                context.getString(R.string.activity_log_value_light_unlocked)
            }

            lower.contains("\"state\"") && Regex("\\blocked\\b").containsMatchIn(lower) -> {
                context.getString(R.string.activity_log_value_light_locked)
            }

            Regex("\\bunlocked\\b").containsMatchIn(lower) -> {
                context.getString(R.string.activity_log_value_light_unlocked)
            }

            Regex("\\blocked\\b").containsMatchIn(lower) -> {
                context.getString(R.string.activity_log_value_light_locked)
            }

            else -> {
                null
            }
        }
    }

    private fun commandLabel(
        context: Context,
        command: Byte,
    ): String? =
        when (command) {
            CMD_QUERY -> context.getString(R.string.activity_log_smart_lock_command_query)
            CMD_LOCK -> context.getString(R.string.activity_log_smart_lock_command_lock)
            CMD_UNLOCK -> context.getString(R.string.activity_log_smart_lock_command_unlock)
            else -> null
        }

    private fun lockStateLabel(
        context: Context,
        value: ByteArray?,
    ): String? =
        when (parseLockState(value)) {
            LockState.LOCKED -> context.getString(R.string.activity_log_value_light_locked)
            LockState.UNLOCKED -> context.getString(R.string.activity_log_value_light_unlocked)
            null -> null
        }

    private fun parseLockState(value: ByteArray?): LockState? {
        if (value == null || value.isEmpty()) return null
        if (value.size == 1) {
            return when (value[0].toInt() and 0xFF) {
                0 -> LockState.LOCKED
                1 -> LockState.UNLOCKED
                else -> null
            }
        }
        if (value.size >= 3) {
            val value0 = value[0].toInt() and 0xFF
            val value1 = value[1].toInt() and 0xFF
            val value2 = value[2].toInt() and 0xFF
            if ((value0 == 9 || value0 == 11) && value1 == 1) {
                return when (value2) {
                    1 -> LockState.LOCKED
                    0 -> LockState.UNLOCKED
                    else -> null
                }
            }
        }
        return null
    }

    private enum class LockState {
        LOCKED,
        UNLOCKED,
    }
}
