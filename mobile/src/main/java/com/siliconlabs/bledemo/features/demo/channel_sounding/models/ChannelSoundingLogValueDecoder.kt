package com.siliconlabs.bledemo.features.demo.channel_sounding.models

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.channel_sounding.utils.ChannelSoundingConstant
import java.util.Locale
import java.util.UUID

object ChannelSoundingLogValueDecoder {
    fun isOobService(uuid: UUID): Boolean = uuid == ChannelSoundingConstant.OOB_SERVICE

    fun isOobPsmCharacteristic(uuid: UUID): Boolean = uuid == ChannelSoundingConstant.OOB_PSM_CHARACTERISTICS

    fun oobServiceLabel(context: Context): String = context.getString(R.string.activity_log_channel_sounding_oob_service)

    fun oobPsmCharacteristicLabel(context: Context): String = context.getString(R.string.activity_log_channel_sounding_oob_psm)

    fun confidenceLabel(
        context: Context,
        confidence: Int,
    ): String =
        when (confidence) {
            2 -> context.getString(R.string.activity_log_channel_sounding_confidence_high)
            1 -> context.getString(R.string.activity_log_channel_sounding_confidence_medium)
            0 -> context.getString(R.string.activity_log_channel_sounding_confidence_low)
            else -> context.getString(R.string.unknown)
        }

    fun formatDistanceMeters(distanceMeters: Double): String = String.format(Locale.US, "%.2f m", distanceMeters)

    fun sessionStopReasonLabel(
        context: Context,
        manualStop: Boolean,
    ): String =
        if (manualStop) {
            context.getString(R.string.activity_log_channel_sounding_stop_manual)
        } else {
            context.getString(R.string.activity_log_channel_sounding_stop_automatic)
        }
}
