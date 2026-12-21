package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

import android.content.Context
import android.util.Base64
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.security.PublicKey
import java.security.cert.CertPathValidator
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate

/**
 * Batch and device certificates for CBAP+.
 * The peer chain is anchored at the local factory certificate. The root is not a trust anchor.
 */
class CBAPPlusCertificate {
    var rootDer: ByteArray? = null
        private set
    var factoryDer: ByteArray? = null
        private set
    var localBatchDer: ByteArray? = null
        private set
    var localDeviceDer: ByteArray? = null
        private set
    var remoteBatchDer: ByteArray? = null
        private set
    var remoteDeviceDer: ByteArray? = null
        private set
    var remoteDevicePubKey: PublicKey? = null
        private set

    fun loadLocalMaterials(context: Context): Boolean {
        if (!CertificateStore.hasAllDefaults) {
            Timber.w("[CBAP] Missing defaults: ${CertificateStore.missingDefaultsDescription}")
            return false
        }
        return runCatching {
            val factory = readDer(context, CertificateStore.defaultFactory!!.uri)
            val batch = readDer(context, CertificateStore.defaultBatch!!.uri)
            val device = readDer(context, CertificateStore.defaultDevice!!.uri)
            val root = CertificateStore.defaultRoot?.let { readDer(context, it.uri) }
            if (factory.size > CBAPFraming.CERTIFICATE_MAX_SIZE ||
                batch.size > CBAPFraming.CERTIFICATE_MAX_SIZE ||
                device.size > CBAPFraming.CERTIFICATE_MAX_SIZE
            ) {
                error("local certificate exceeds ${CBAPFraming.CERTIFICATE_MAX_SIZE} B")
            }
            rootDer = root
            factoryDer = factory
            localBatchDer = batch
            localDeviceDer = device
            if (root != null) {
                val rooted = runCatching { issuedBy(factory, root) }.getOrDefault(false)
                Timber.i("[CBAP] Optional root check of factory certificate: $rooted")
            }
            Timber.i(
                "[CBAP] Local materials factory=${factory.size} batch=${batch.size} device=${device.size} root=${root?.size ?: 0}",
            )
            true
        }.getOrElse {
            Timber.e(it, "[CBAP] loadLocalMaterials failed")
            false
        }
    }

    fun storeRemoteBatch(der: ByteArray) {
        remoteBatchDer = der
    }

    fun storeRemoteDevice(der: ByteArray) {
        remoteDeviceDer = der
    }

    /**
     * Path is the peer device certificate, then the peer batch certificate.
     * The local factory certificate is the only trust anchor.
     */
    fun verifyRemoteChain(): Boolean {
        val factory = factoryDer ?: return false
        val batch = remoteBatchDer ?: return false
        val device = remoteDeviceDer ?: return false
        if (batch.size > CBAPFraming.CERTIFICATE_MAX_SIZE || device.size > CBAPFraming.CERTIFICATE_MAX_SIZE) {
            Timber.e("[CBAP] Remote certificate exceeds ${CBAPFraming.CERTIFICATE_MAX_SIZE} B")
            return false
        }
        return try {
            val certificates = CertificateFactory.getInstance("X.509")
            val deviceCert = certificates.generateCertificate(ByteArrayInputStream(device)) as X509Certificate
            val batchCert = certificates.generateCertificate(ByteArrayInputStream(batch)) as X509Certificate
            val factoryCert = certificates.generateCertificate(ByteArrayInputStream(factory)) as X509Certificate
            val path = certificates.generateCertPath(listOf(deviceCert, batchCert))
            val params = PKIXParameters(setOf(TrustAnchor(factoryCert, null)))
            params.isRevocationEnabled = false
            CertPathValidator.getInstance("PKIX").validate(path, params)
            remoteDevicePubKey = deviceCert.publicKey
            Timber.i("[CBAP] Chain verify PASSED batch=${batch.size} device=${device.size}")
            true
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] Chain verify FAILED")
            false
        }
    }

    fun resetState() {
        remoteBatchDer = null
        remoteDeviceDer = null
        remoteDevicePubKey = null
    }

    private fun readDer(
        context: Context,
        uri: android.net.Uri,
    ): ByteArray {
        val bytes =
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Failed to read $uri")
        return pemOrDerToDer(bytes)
    }

    companion object {
        fun pemOrDerToDer(bytes: ByteArray): ByteArray {
            val text = bytes.toString(Charsets.ISO_8859_1)
            if (!text.contains("BEGIN CERTIFICATE")) return bytes
            val cleaned =
                text
                    .replace("-----BEGIN CERTIFICATE-----", "")
                    .replace("-----END CERTIFICATE-----", "")
                    .replace("\\s".toRegex(), "")
            return Base64.decode(cleaned, Base64.DEFAULT)
        }

        fun issuedBy(
            childDer: ByteArray,
            issuerDer: ByteArray,
        ) {
            val certificates = CertificateFactory.getInstance("X.509")
            val child = certificates.generateCertificate(ByteArrayInputStream(childDer)) as X509Certificate
            val issuer = certificates.generateCertificate(ByteArrayInputStream(issuerDer)) as X509Certificate
            child.verify(issuer.publicKey)
        }
    }
}
