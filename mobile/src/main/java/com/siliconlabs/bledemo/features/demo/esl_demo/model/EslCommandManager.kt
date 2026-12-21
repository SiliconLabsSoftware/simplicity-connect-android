package com.siliconlabs.bledemo.features.demo.esl_demo.model

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.utils.GattQueue

class EslCommandManager(
    private val gatt: BluetoothGatt?,
    private val startTimeoutCount: () -> Unit,
) {
    private val gattQueue = GattQueue(gatt)
    private val eslControlCharacteristic = getEslControlPointCharacteristic()
    private val eslTransferImageCharacteristic = getEslTransferImageCharacteristic()

    fun subscribeToCharacteristic() {
        gattQueue.queueNotify(eslControlCharacteristic)
        gattQueue.queueNotify(eslTransferImageCharacteristic)
    }

    fun handleGattCommandProcessed() {
        gattQueue.handleCommandProcessed()
    }

    fun connectTagByQr(qrCodeData: QrCodeData) {
        sendWriteCommand(qrCodeData.fullCommand)
    }

    fun connectTagById(
        eslId: Int,
        groupId: Int? = null,
    ) {
        val message =
            listOf(
                EslCommand.CONNECT.message,
                addressToken(eslId.toString(), groupId),
            ).joinToString(SPACE_SEPARATOR)
        sendWriteCommand(message)
    }

    fun configureTag() {
        val message =
            buildString {
                append(EslCommand.CONFIGURE.message).append(SPACE_SEPARATOR)
                append(CONFIG_COMMAND_PARAMETER)
            }
        sendWriteCommand(message)
    }

    /** Assigns ESL ID + group ID on a connected tag (`config -i <id> -g <group>`). */
    fun assignGroup(
        eslId: Int,
        groupId: Int,
    ) {
        val message =
            buildString {
                append(EslCommand.CONFIGURE.message).append(SPACE_SEPARATOR)
                append("-i").append(SPACE_SEPARATOR).append(eslId).append(SPACE_SEPARATOR)
                append("-g").append(SPACE_SEPARATOR).append(groupId)
            }
        sendWriteCommand(message)
    }

    fun terminateLoading() {
        val message =
            buildString {
                append("0x01")
            }
        sendWriteCommand(message)
    }

    /**
     * Cancels an in-flight image transfer by writing 0x01 to the transfer characteristic
     * (mirrors iOS SILESLImageUpdate.cancelUploadingImage).
     */
    fun cancelImageTransfer() {
        eslTransferImageCharacteristic
            ?.apply { this.value = byteArrayOf(IMAGE_TRANSFER_CANCEL_BYTE) }
            ?.also { gattQueue.queueWrite(it) }
    }

    fun loadTagsInfo() {
        val message = EslCommand.LOAD_INFO.message
        sendWriteCommand(message)
    }

    fun pingTag(
        eslId: Int,
        groupId: Int? = null,
    ) {
        val message =
            listOf(
                EslCommand.PING.message,
                addressToken(eslId.toString(), groupId),
            ).joinToString(SPACE_SEPARATOR)
        sendWriteCommand(message)
    }

    fun disconnectTag() {
        val message =
            listOf(
                EslCommand.DISCONNECT.message,
            ).joinToString(SPACE_SEPARATOR)
        sendWriteCommand(message)
    }

    /**
     * CLI: `unassociate <esl_id|all> [-g <group>]` — group is required when the tag
     * is not in the default group (0), otherwise the AP cannot address ESL ID in groups 1–2.
     */
    fun removeTag(
        eslId: Int,
        groupId: Int? = null,
    ) {
        val message =
            listOf(
                EslCommand.REMOVE.message,
                addressToken(eslId.toString(), groupId),
            ).joinToString(SPACE_SEPARATOR)
        sendWriteCommand(message)
    }

    fun toggleLed(
        shouldSubmitStateOn: Boolean,
        eslId: Int,
        groupId: Int? = null,
        time: String? = null,
        delayMs: Long? = null,
        /**
         * iOS Reset parity: append `index=0 --absolute=0` to clear a pending timed LED
         * via the same control-point `led` command (not `delete_timed`).
         */
        clearPendingTimed: Boolean = false,
    ) {
        val message =
            buildString {
                append(EslCommand.TOGGLE_LED.message).append(SPACE_SEPARATOR)
                append(if (shouldSubmitStateOn) LED_ON_COMMAND_PARAMETER else LED_OFF_COMMAND_PARAMETER)
                    .append(SPACE_SEPARATOR)
                append(addressToken(eslId.toString(), groupId))
                append(timeToken(time))
                append(delayToken(delayMs))
                append(clearPendingTimedToken(clearPendingTimed))
            }
        sendWriteCommand(message)
    }

    fun toggleAllLeds(
        shouldSubmitStateOn: Boolean,
        groupId: Int? = null,
        time: String? = null,
        delayMs: Long? = null,
        /** Same as [toggleLed] — used by Group Reset LED. */
        clearPendingTimed: Boolean = false,
    ) {
        val message =
            buildString {
                append(EslCommand.TOGGLE_LED.message).append(SPACE_SEPARATOR)
                append(if (shouldSubmitStateOn) LED_ON_COMMAND_PARAMETER else LED_OFF_COMMAND_PARAMETER)
                    .append(SPACE_SEPARATOR)
                append(addressToken(ALL_COMMAND_PARAMETER, groupId))
                append(timeToken(time))
                append(delayToken(delayMs))
                append(clearPendingTimedToken(clearPendingTimed))
            }
        sendWriteCommand(message)
    }

    fun updateTagLedImage(
        imageIndex: Int,
        imageFilepath: String,
    ) {
        val message =
            buildString {
                append(EslCommand.UPDATE_IMAGE.message).append(SPACE_SEPARATOR)
                append(imageIndex).append(SPACE_SEPARATOR)
                append(imageFilepath)
            }
        sendWriteCommand(message)
    }

    fun displayTagLedImage(
        eslId: Int,
        imageIndex: Int,
        displayIndex: Int,
        groupId: Int? = null,
        time: String? = null,
        delayMs: Long? = null,
    ) {
        val message =
            buildString {
                append(
                    listOf(
                        EslCommand.DISPLAY_IMAGE.message,
                        addressToken(eslId.toString(), groupId),
                        imageIndex,
                        displayIndex,
                    ).joinToString(SPACE_SEPARATOR),
                )
                append(timeToken(time))
                append(delayToken(delayMs))
            }
        sendWriteCommand(message)
    }

    fun displayAllTagsImage(
        imageIndex: Int,
        displayIndex: Int,
        groupId: Int? = null,
        time: String? = null,
        delayMs: Long? = null,
    ) {
        val message =
            buildString {
                append(
                    listOf(
                        EslCommand.DISPLAY_IMAGE.message,
                        addressToken(ALL_COMMAND_PARAMETER, groupId),
                        imageIndex,
                        displayIndex,
                    ).joinToString(SPACE_SEPARATOR),
                )
                append(timeToken(time))
                append(delayToken(delayMs))
            }
        sendWriteCommand(message)
    }

    /**
     * Cancels pending timed LED/display commands.
     * CLI: `delete_timed <esl_id|all> [-g <group>]` — does not accept `-t`.
     */
    fun deleteTimed(
        eslIdOrAll: String,
        groupId: Int? = null,
    ) {
        val message =
            listOf(
                EslCommand.DELETE_TIMED.message,
                addressToken(eslIdOrAll, groupId),
            ).joinToString(SPACE_SEPARATOR)
        sendWriteCommand(message)
    }

    /** Appends ` -g <id>` when a group filter is provided (CLI parity with iOS). */
    fun addressToken(
        eslIdOrAll: String,
        groupId: Int? = null,
    ): String =
        if (groupId == null) {
            eslIdOrAll
        } else {
            "$eslIdOrAll -g $groupId"
        }

    /** Appends ` -t hh:mm:ss[.f]` when a validated time string is provided. */
    fun timeToken(time: String?): String {
        val normalized = EslTimedTime.normalizeOrNull(time) ?: return ""
        return "$SPACE_SEPARATOR-t$SPACE_SEPARATOR$normalized"
    }

    /** Appends ` --delay <ms>` for relative timed LED/display scheduling. */
    fun delayToken(delayMs: Long?): String {
        if (delayMs == null || delayMs <= 0L) return ""
        return "$SPACE_SEPARATOR--delay$SPACE_SEPARATOR$delayMs"
    }

    /** Appends ` index=0 --absolute=0` to clear pending timed LED (AP demo / iOS Reset). */
    private fun clearPendingTimedToken(clearPendingTimed: Boolean): String {
        if (!clearPendingTimed) return ""
        return "$SPACE_SEPARATOR$LED_INDEX_ZERO$SPACE_SEPARATOR$LED_ABSOLUTE_ZERO"
    }

    private fun sendWriteCommand(stringCommand: String) {
        startTimeoutCount()
        eslControlCharacteristic
            ?.apply { this.value = stringCommand.toByteArray() }
            ?.also { gattQueue.queueWrite(it) }
    }

    fun sendImageWrite(
        data: ByteArray,
        lastChunk: Boolean = false,
    ) {
        val isLastChunkFlag = (if (lastChunk) 1 else 0).toByte()
        startTimeoutCount()
        eslTransferImageCharacteristic
            ?.apply { this.value = byteArrayOf(isLastChunkFlag) + data }
            ?.also { gattQueue.queueWrite(it) }
    }

    private fun getEslControlPointCharacteristic(): BluetoothGattCharacteristic? =
        gatt
            ?.getService(GattService.EslDemoService.number)
            ?.getCharacteristic(GattCharacteristic.EslControlPoint.uuid)

    private fun getEslTransferImageCharacteristic(): BluetoothGattCharacteristic? =
        gatt
            ?.getService(GattService.EslDemoService.number)
            ?.getCharacteristic(GattCharacteristic.EslTransferImage.uuid)

    companion object {
        private const val SPACE_SEPARATOR = " "
        private const val CONFIG_COMMAND_PARAMETER = "full"
        private const val ALL_COMMAND_PARAMETER = "all"
        private const val LED_ON_COMMAND_PARAMETER = "on"
        private const val LED_OFF_COMMAND_PARAMETER = "off"
        private const val LED_INDEX_ZERO = "index=0"
        private const val LED_ABSOLUTE_ZERO = "--absolute=0"
        private const val IMAGE_TRANSFER_CANCEL_BYTE: Byte = 0x01
    }
}
