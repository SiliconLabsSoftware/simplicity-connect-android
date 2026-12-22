package com.siliconlabs.bledemo.features.demo.cbap.utils

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogMessageFormatter
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import java.util.Locale

/**
 * Maps CBAP in-app protocol chat lines into [ActivityLogEntry] records.
 */
class CbapActivityLogFormatter(
    private val context: Context,
) {
    fun fromUiLog(
        isErrorOrDebugHighlight: Boolean,
        message: String,
    ): ActivityLogEntry =
        ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = titleForMessage(message, isErrorOrDebugHighlight),
            details = message,
        )

    fun sessionOpenedEntry(): ActivityLogEntry =
        ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = context.getString(R.string.cbap_activity_log_session_title),
            details = context.getString(R.string.cbap_activity_log_session_details),
        )

    fun attachedCertificatesEntries(): List<ActivityLogEntry> {
        val items =
            listOfNotNull(
                CertificateStore.defaultRoot,
                CertificateStore.defaultFactory,
                CertificateStore.defaultBatch,
                CertificateStore.defaultDevice,
                CertificateStore.defaultDevicePrivateKey,
            )
        if (items.isEmpty()) {
            return listOf(
                ActivityLogEntry(
                    time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
                    title = context.getString(R.string.cbap_activity_log_certificates_title),
                    details = context.getString(R.string.cbap_activity_log_certificates_none),
                ),
            )
        }
        return items.map { certificateAttachedEntry(it) }
    }

    fun certificateAttachedEntry(item: CertificateItem): ActivityLogEntry =
        ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title =
                context.getString(
                    R.string.cbap_activity_log_certificate_attached_title,
                    CbapCertificateDetails.typeLabel(item.type),
                ),
            details = CbapCertificateDetails.summarizeItem(context, item),
        )

    fun certificateReceivedEntry(
        der: ByteArray,
        length: Int,
    ): ActivityLogEntry {
        val summary =
            CbapCertificateDetails.summarizeDer(der, length)
                ?: "Certificate received ($length bytes); unable to parse X.509 details"
        return ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = context.getString(R.string.cbap_activity_log_certificate_received_title),
            details = summary,
        )
    }

    fun certificateVerifyEntry(
        success: Boolean,
        der: ByteArray? = null,
        length: Int = 0,
    ): ActivityLogEntry {
        val status =
            if (success) {
                context.getString(R.string.cbap_activity_log_certificate_verify_success)
            } else {
                context.getString(R.string.cbap_activity_log_certificate_verify_failed)
            }
        val details =
            buildString {
                append(status)
                if (der != null && length > 0) {
                    CbapCertificateDetails.summarizeDer(der, length)?.let {
                        append('\n')
                        append(it)
                    }
                }
            }
        return ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = context.getString(R.string.cbap_activity_log_certificate_verify_title),
            details = details,
        )
    }

    fun demoName(): String = context.getString(R.string.cbap_demo_title)

    fun deviceLabel(
        centralAddresses: Collection<String>,
        peripheralPeerAddress: String?,
        wasAdvertising: Boolean,
    ): String =
        when {
            centralAddresses.isNotEmpty() -> {
                centralAddresses.joinToString(", ").take(MAX_DEVICE_LABEL_LENGTH)
            }

            !peripheralPeerAddress.isNullOrBlank() -> {
                peripheralPeerAddress
            }

            wasAdvertising -> {
                context.getString(R.string.cbap_activity_log_device_peripheral)
            }

            else -> {
                demoName()
            }
        }

    private fun titleForMessage(
        message: String,
        isHighlight: Boolean,
    ): String {
        val normalized = message.uppercase(Locale.US)
        return when {
            "ERROR" in normalized -> {
                context.getString(R.string.cbap_activity_log_entry_error)
            }

            "WARN" in normalized -> {
                context.getString(R.string.cbap_activity_log_entry_warn)
            }

            "CERTIFICATE" in normalized || "CERT " in normalized -> {
                context.getString(R.string.cbap_activity_log_entry_certificate)
            }

            isHighlight -> {
                context.getString(R.string.cbap_activity_log_entry_detail)
            }

            else -> {
                context.getString(R.string.cbap_activity_log_entry_info)
            }
        }
    }

    companion object {
        private const val MAX_DEVICE_LABEL_LENGTH = 120
    }
}
