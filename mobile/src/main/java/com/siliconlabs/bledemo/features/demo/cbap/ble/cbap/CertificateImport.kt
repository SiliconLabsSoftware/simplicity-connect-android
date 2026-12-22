package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

import android.content.Context
import android.net.Uri
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertType
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import java.io.ByteArrayInputStream
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Copies an imported PEM/DER file into app storage.
 * Parse/chain validation is deferred to [validateDefaultCertificates] (e.g. on leaving Certificate).
 */
object CertificateImport {
    data class Stored(
        val uri: Uri,
        val name: String,
        val sizeBytes: Long,
    )

    fun import(
        context: Context,
        source: Uri,
        type: CertType,
        displayName: String,
    ): Result<Stored> {
        val raw =
            context.contentResolver.openInputStream(source)?.use { it.readBytes() }
                ?: return Result.failure(IllegalArgumentException("Could not read the file"))
        return importBytes(context, raw, type, displayName)
    }

    /**
     * Stores imported PEM/DER bytes without parse/chain validation.
     * Best-effort normalize when possible; otherwise keep raw bytes.
     * Real validation runs only in [validateDefaultCertificates] (e.g. on back).
     */
    fun importBytes(
        context: Context,
        raw: ByteArray,
        type: CertType,
        displayName: String,
    ): Result<Stored> {
        if (raw.isEmpty()) {
            return Result.failure(IllegalArgumentException("Could not read the file"))
        }
        val storedBytes =
            when (type) {
                CertType.PRIVATE_KEY -> CBAPPlusECDH.normalizePrivateKey(raw) ?: raw
                else -> runCatching { CBAPPlusCertificate.pemOrDerToDer(raw) }.getOrDefault(raw)
            }
        val directory = File(context.filesDir, "cbap-certs").apply { mkdirs() }
        val file = File(directory, "${type.name.lowercase()}-${System.currentTimeMillis()}.pem")
        file.writeBytes(storedBytes)
        return Result.success(Stored(Uri.fromFile(file), displayName, storedBytes.size.toLong()))
    }

    /**
     * Validates the five [CertificateStore] defaults (chain + key match).
     * Intended for Certificate → Home navigation only — not during import / set-default.
     * @return first error message, or null when all defaults are acceptable.
     */
    fun validateDefaultCertificates(context: Context): String? {
        val defaults =
            listOf(
                CertType.ROOT to CertificateStore.defaultRoot,
                CertType.FACTORY to CertificateStore.defaultFactory,
                CertType.BATCH to CertificateStore.defaultBatch,
                CertType.DEVICE to CertificateStore.defaultDevice,
                CertType.PRIVATE_KEY to CertificateStore.defaultDevicePrivateKey,
            )
        for ((type, item) in defaults) {
            if (item == null) {
                return "Missing ${type.name.lowercase().replace('_', ' ')}"
            }
            val bytes =
                runCatching {
                    context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
                }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                return "Could not read ${item.name}"
            }
            CertificateChecker.check(context, type, bytes)?.let { return it }
        }
        return null
    }
}

object CertificateChecker {
    /** @return an error message, or null when the file is acceptable. */
    fun check(
        context: Context,
        type: CertType,
        raw: ByteArray,
    ): String? =
        try {
            when (type) {
                CertType.PRIVATE_KEY -> checkPrivateKey(context, raw)
                else -> checkCertificate(context, type, CBAPPlusCertificate.pemOrDerToDer(raw))
            }
        } catch (e: Exception) {
            "Could not parse ${type.name.lowercase().replace('_', ' ')}: ${e.message ?: "invalid file"}"
        }

    private fun checkCertificate(
        context: Context,
        type: CertType,
        der: ByteArray,
    ): String? {
        parse(der)
        return when (type) {
            CertType.DEVICE -> {
                defaultKey(context)?.let { key ->
                    if (!CBAPPlusECDH.certificateMatchesKey(der, key)) {
                        return "Device certificate does not match the default private key\nPlease import proper certificate."
                    }
                }
                defaultDer(context, CertType.BATCH)?.let { batch ->
                    if (!isIssuedBy(der, batch)) {
                        return "Device certificate is not issued by the default batch certificate\nPlease import proper certificate."
                    }
                }
                null
            }

            CertType.BATCH -> {
                defaultDer(context, CertType.DEVICE)?.let { device ->
                    if (!isIssuedBy(device, der)) {
                        return "Default device certificate is not issued by this batch certificate\nPlease import proper certificate."
                    }
                }
                defaultDer(context, CertType.FACTORY)?.let { factory ->
                    if (!isIssuedBy(der, factory)) {
                        return "Batch certificate is not issued by the default factory certificate\nPlease import proper certificate."
                    }
                }
                null
            }

            CertType.FACTORY -> {
                defaultDer(context, CertType.BATCH)?.let { batch ->
                    if (!isIssuedBy(batch, der)) {
                        return "Default batch certificate is not issued by this factory certificate\nPlease import proper certificate."
                    }
                }
                defaultDer(context, CertType.ROOT)?.let { root ->
                    if (!isIssuedBy(der, root)) {
                        return "Factory certificate is not issued by the default root certificate\nPlease import proper certificate."
                    }
                }
                null
            }

            CertType.ROOT -> {
                defaultDer(context, CertType.FACTORY)?.let { factory ->
                    if (!isIssuedBy(factory, der)) {
                        return "Default factory certificate is not issued by this root certificate\nPlease import proper certificate."
                    }
                }
                null
            }

            CertType.PRIVATE_KEY -> {
                null
            }
        }
    }

    private fun checkPrivateKey(
        context: Context,
        raw: ByteArray,
    ): String? {
        val key =
            CBAPPlusECDH.loadPrivateKey(raw)
                ?: return "Private key is not a readable PEM or DER key"
        val device = defaultDer(context, CertType.DEVICE) ?: return null
        return if (CBAPPlusECDH.certificateMatchesKey(device, key)) {
            null
        } else {
            "Private key does not match the default device certificate"
        }
    }

    private fun defaultDer(
        context: Context,
        type: CertType,
    ): ByteArray? {
        val item =
            when (type) {
                CertType.ROOT -> CertificateStore.defaultRoot
                CertType.FACTORY -> CertificateStore.defaultFactory
                CertType.BATCH -> CertificateStore.defaultBatch
                CertType.DEVICE -> CertificateStore.defaultDevice
                CertType.PRIVATE_KEY -> null
            } ?: return null
        val bytes = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
        return CBAPPlusCertificate.pemOrDerToDer(bytes)
    }

    private fun defaultKey(context: Context) =
        CertificateStore.defaultDevicePrivateKey?.let { item ->
            val bytes = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return@let null
            CBAPPlusECDH.loadPrivateKey(bytes)
        }

    private fun parse(der: ByteArray): X509Certificate =
        CertificateFactory
            .getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate

    private fun isIssuedBy(
        childDer: ByteArray,
        issuerDer: ByteArray,
    ): Boolean =
        try {
            CBAPPlusCertificate.issuedBy(childDer, issuerDer)
            true
        } catch (_: Exception) {
            false
        }
}
