package com.siliconlabs.bledemo.features.demo.cbap.utils

import android.content.Context
import android.util.Base64
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertType
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Builds human-readable certificate summaries for CBAP Activity Log / uiLogs.
 */
object CbapCertificateDetails {
    private val validityFormat =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

    fun typeLabel(type: CertType): String =
        when (type) {
            CertType.ROOT -> "ROOT"
            CertType.FACTORY -> "FACTORY"
            CertType.BATCH -> "BATCH"
            CertType.DEVICE -> "DEVICE"
            CertType.PRIVATE_KEY -> "Device Private Key"
        }

    fun summarizeItem(
        context: Context,
        item: CertificateItem,
    ): String {
        val sizeLabel = item.sizeBytes?.let { "$it bytes" } ?: "unknown size"
        val header = "${typeLabel(item.type)}: ${item.name} ($sizeLabel)"
        if (item.type == CertType.PRIVATE_KEY) {
            return "$header\nMaterial: private key file (contents not logged)"
        }
        val der = readCertificateDer(context, item) ?: return "$header\nX.509: unable to read certificate bytes"
        val x509 = summarizeDer(der) ?: return "$header\nX.509: unable to parse certificate"
        return "$header\n$x509"
    }

    fun summarizeDer(
        der: ByteArray,
        length: Int = der.size,
    ): String? {
        if (length <= 0 || length > der.size) return null
        return runCatching {
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(der, 0, length)) as X509Certificate
            buildString {
                append("Subject: ").append(cert.subjectX500Principal.name).append('\n')
                append("Issuer: ").append(cert.issuerX500Principal.name).append('\n')
                append("Serial: ").append(cert.serialNumber.toString(16).uppercase(Locale.US)).append('\n')
                append("Not before: ").append(validityFormat.format(cert.notBefore)).append('\n')
                append("Not after: ").append(validityFormat.format(cert.notAfter)).append('\n')
                append("Signature: ").append(cert.sigAlgName).append('\n')
                append("Size: ").append(length).append(" bytes")
            }
        }.getOrNull()
    }

    fun readCertificateDer(
        context: Context,
        item: CertificateItem,
    ): ByteArray? {
        return runCatching {
            val bytes =
                context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
                    ?: return null
            if (String(bytes).contains("-----BEGIN")) pemToDer(bytes) else bytes
        }.getOrNull()
    }

    private fun pemToDer(pemBytes: ByteArray): ByteArray {
        val pemStr =
            String(pemBytes)
                .replace("-----BEGIN CERTIFICATE-----", "")
                .replace("-----END CERTIFICATE-----", "")
                .replace("-----BEGIN EC PRIVATE KEY-----", "")
                .replace("-----END EC PRIVATE KEY-----", "")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\s".toRegex(), "")
        return Base64.decode(pemStr, Base64.DEFAULT)
    }
}
