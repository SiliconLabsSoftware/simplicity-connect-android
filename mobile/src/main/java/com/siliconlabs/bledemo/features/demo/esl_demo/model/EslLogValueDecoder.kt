package com.siliconlabs.bledemo.features.demo.esl_demo.model

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import java.util.Locale
import java.util.UUID

object EslLogValueDecoder {
    private const val ESL_COMMAND_STATUS_SUCCESS = 0
    private const val ESL_COMMAND_STATUS_FAILURE = 1
    private const val IMAGE_TRANSFER_REQUEST_HEADER = 0xEF
    private const val IMAGE_TRANSFER_CANCEL_BYTE = 0x01
    private const val MAX_DATA_PREVIEW_BYTES = 24

    fun isEslCharacteristic(uuid: UUID): Boolean =
        when (GattCharacteristic.fromUuid(uuid)) {
            GattCharacteristic.EslControlPoint,
            GattCharacteristic.EslTransferImage,
            -> true

            else -> false
        }

    fun isEslControlPoint(uuid: UUID): Boolean = GattCharacteristic.fromUuid(uuid) == GattCharacteristic.EslControlPoint

    fun isEslImageTransfer(uuid: UUID): Boolean = GattCharacteristic.fromUuid(uuid) == GattCharacteristic.EslTransferImage

    fun characteristicLabel(
        context: Context,
        uuid: UUID,
    ): String =
        when (GattCharacteristic.fromUuid(uuid)) {
            GattCharacteristic.EslControlPoint -> {
                context.getString(R.string.activity_log_esl_control_point)
            }

            GattCharacteristic.EslTransferImage -> {
                context.getString(R.string.activity_log_esl_image_transfer)
            }

            else -> {
                uuid.toString()
            }
        }

    fun formatWriteRequestTitle(
        context: Context,
        uuid: UUID,
        value: ByteArray?,
    ): String {
        val payload = formatWriteRequestPayload(context, uuid, value)
        return context.getString(R.string.activity_log_esl_write_request, payload)
    }

    fun formatWriteConfirmedTitle(
        context: Context,
        uuid: UUID,
        value: ByteArray?,
    ): String =
        when {
            isEslImageTransfer(uuid) && isImageTransferCancel(value) -> {
                context.getString(R.string.activity_log_esl_write_confirmed_image_cancel)
            }

            isEslImageTransfer(uuid) && isImageTransferChunk(value) -> {
                context.getString(R.string.activity_log_esl_write_confirmed_image_chunk)
            }

            else -> {
                val payload = formatWriteRequestPayload(context, uuid, value)
                if (payload.isNotBlank() && isEslControlPoint(uuid)) {
                    context.getString(R.string.activity_log_esl_write_confirmed_with_payload, payload)
                } else {
                    context.getString(R.string.activity_log_esl_write_confirmed)
                }
            }
        }

    fun formatNotifyResponseTitle(context: Context): String = context.getString(R.string.activity_log_esl_notify_response)

    fun formatDetailBlock(
        context: Context,
        uuid: UUID,
        value: ByteArray?,
        sourceLine: String,
        includeNotifyFields: Boolean = false,
    ): String {
        val lines = mutableListOf(sourceLine)
        lines.add(
            context.getString(
                R.string.activity_log_esl_characteristic_label,
                characteristicLabel(context, uuid),
            ),
        )
        if (includeNotifyFields && isEslControlPoint(uuid)) {
            lines.addAll(formatNotifyFields(context, value))
        }
        formatDataLine(value)?.let { lines.add(it) }
        return lines.joinToString("\n")
    }

    fun formatImageTransferDetailBlock(
        context: Context,
        sourceLine: String,
        transferredBytes: Int,
        totalBytes: Int,
        percent: Float,
        chunkData: ByteArray?,
    ): String {
        val lines =
            mutableListOf(
                sourceLine,
                context.getString(
                    R.string.activity_log_esl_transferred_label,
                    formatByteRange(transferredBytes, totalBytes),
                ),
                context.getString(
                    R.string.activity_log_esl_progress_label,
                    formatPercent(percent),
                ),
                context.getString(
                    R.string.activity_log_esl_characteristic_label,
                    context.getString(R.string.activity_log_esl_image_transfer),
                ),
            )
        formatDataLine(chunkData)?.let { lines.add(it) }
        return lines.joinToString("\n")
    }

    fun formatImageTransferTitle(
        context: Context,
        percent: Float,
    ): String =
        context.getString(
            R.string.activity_log_esl_image_transfer_title,
            formatPercent(percent),
        )

    fun formatPercent(percent: Float): String = String.format(Locale.US, "%.1f%%", percent.coerceIn(0f, 100f))

    fun formatByteRange(
        transferredBytes: Int,
        totalBytes: Int,
    ): String = "${formatByteCount(transferredBytes)} / ${formatByteCount(totalBytes)}"

    private fun formatWriteRequestPayload(
        context: Context,
        uuid: UUID,
        value: ByteArray?,
    ): String {
        if (value == null || value.isEmpty()) return ""
        return when {
            isEslControlPoint(uuid) -> {
                value.toString(Charsets.UTF_8).trim()
            }

            isEslImageTransfer(uuid) && isImageTransferCancel(value) -> {
                context.getString(R.string.activity_log_esl_image_transfer_cancel)
            }

            isEslImageTransfer(uuid) && isImageTransferChunk(value) -> {
                "Image Chunk"
            }

            else -> {
                formatSpacedHex(value)
            }
        }
    }

    private fun formatNotifyFields(
        context: Context,
        value: ByteArray?,
    ): List<String> {
        if (value == null || value.isEmpty()) return emptyList()
        val commandCode = value[0].toInt() and 0xFF
        val statusCode = value.getOrNull(1)?.toInt()?.and(0xFF)
        val commandName =
            EslCommand.fromCode(commandCode)?.message
                ?: String.format(Locale.US, "0x%02X", commandCode)
        val statusLabel =
            when (statusCode) {
                ESL_COMMAND_STATUS_SUCCESS -> context.getString(R.string.activity_log_esl_status_success)
                ESL_COMMAND_STATUS_FAILURE -> context.getString(R.string.activity_log_esl_status_failure)
                null -> "unknown"
                else -> statusCode.toString()
            }
        return listOf(
            context.getString(R.string.activity_log_esl_command_label, commandName),
            context.getString(
                R.string.activity_log_esl_opcode_label,
                String.format(Locale.US, "0x%02X", commandCode),
            ),
            context.getString(R.string.activity_log_esl_status_label, statusLabel),
        )
    }

    private fun isImageTransferCancel(value: ByteArray?): Boolean =
        value != null &&
            value.size == 1 &&
            (value[0].toInt() and 0xFF) == IMAGE_TRANSFER_CANCEL_BYTE

    private fun isImageTransferChunk(value: ByteArray?): Boolean {
        if (value == null || value.isEmpty() || isImageTransferCancel(value)) return false
        val firstByte = value[0].toInt() and 0xFF
        return firstByte == 0 || firstByte == 1
    }

    private fun formatDataLine(value: ByteArray?): String? {
        if (value == null || value.isEmpty()) return null
        val preview =
            if (value.size <= MAX_DATA_PREVIEW_BYTES) {
                formatSpacedHex(value)
            } else {
                val prefix = formatSpacedHex(value.copyOf(MAX_DATA_PREVIEW_BYTES))
                "$prefix ... (${value.size} bytes)"
            }
        return "data: $preview"
    }

    private fun formatSpacedHex(value: ByteArray): String =
        value.joinToString(" ") { byte ->
            String.format(Locale.US, "%02X", byte.toInt() and 0xFF)
        }

    private fun formatByteCount(bytes: Int): String =
        if (bytes >= 1024) {
            val kb = bytes / 1024f
            if (kb == kb.toInt().toFloat()) {
                "${kb.toInt()} KB"
            } else {
                String.format(Locale.US, "%.1f KB", kb)
            }
        } else {
            "$bytes bytes"
        }
}
