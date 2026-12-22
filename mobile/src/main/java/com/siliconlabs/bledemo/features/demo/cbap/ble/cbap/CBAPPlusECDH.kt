package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.jce.ECNamedCurveTable
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jce.spec.ECNamedCurveSpec
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import timber.log.Timber
import java.io.StringReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Security
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Arrays
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.security.auth.Destroyable

/**
 * Per-connection P-256 ECDH and HKDF for CBAP+.
 * The device certificate key signs the ephemeral public key. It is not the ECDH key.
 */
object CBAPPlusECDH {
    const val PUBLIC_KEY_LENGTH = 65
    const val SIGNATURE_LENGTH = 64
    const val SESSION_LENGTH = PUBLIC_KEY_LENGTH + SIGNATURE_LENGTH
    private const val SALT = "CBAP+HKDFv1"
    private const val INFO_KEY = "CBAP_PLUS_KEYS"
    private const val INFO_IV = "CBAP_PLUS_IV"
    private const val ANDROID_PROVIDER = "AndroidOpenSSL"

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    data class Ephemeral(
        val keyPair: KeyPair,
        val uncompressed: ByteArray,
    )

    data class SessionKeys(
        val aesKey: ByteArray,
        val nonce: ByteArray,
    ) {
        fun wipe() {
            aesKey.fill(0)
            nonce.fill(0)
        }
    }

    /** Fresh P-256 key pair. [uncompressed] is `0x04 ‖ X ‖ Y`. */
    fun generateEphemeral(): Ephemeral {
        val generator = keyPairGenerator()
        generator.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = generator.generateKeyPair()
        return Ephemeral(pair, encodeUncompressed(pair.public))
    }

    fun encodeUncompressed(publicKey: PublicKey): ByteArray {
        val point = (publicKey as ECPublicKey).w
        val out = ByteArray(PUBLIC_KEY_LENGTH)
        out[0] = 0x04
        System.arraycopy(fixed(point.affineX.toByteArray(), 32), 0, out, 1, 32)
        System.arraycopy(fixed(point.affineY.toByteArray(), 32), 0, out, 33, 32)
        return out
    }

    /** SHA-256withECDSA over the 65-byte public key. Returns raw `r ‖ s`. */
    fun signPublicKey(
        deviceKey: PrivateKey,
        uncompressed: ByteArray,
    ): ByteArray? {
        if (uncompressed.size != PUBLIC_KEY_LENGTH || uncompressed[0] != 0x04.toByte()) return null
        return try {
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initSign(deviceKey)
            signature.update(uncompressed)
            derToRaw(signature.sign())
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] sign session key failed")
            null
        }
    }

    fun verifySession(
        session: ByteArray,
        deviceCertificateKey: PublicKey,
    ): Boolean {
        if (session.size != SESSION_LENGTH || session[0] != 0x04.toByte()) return false
        return try {
            val message = session.copyOfRange(0, PUBLIC_KEY_LENGTH)
            val raw = session.copyOfRange(PUBLIC_KEY_LENGTH, SESSION_LENGTH)
            val der = rawToDer(raw) ?: return false
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(deviceCertificateKey)
            signature.update(message)
            signature.verify(der)
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] verify session key failed")
            false
        }
    }

    /**
     * Raw ECDH X coordinate, 32 bytes, then HKDF-SHA256.
     * Salt is the ASCII string `CBAP+HKDFv1` with no trailing NUL.
     */
    fun deriveSessionKeys(
        ourPrivate: PrivateKey,
        peerUncompressed: ByteArray,
    ): SessionKeys? {
        if (peerUncompressed.size != PUBLIC_KEY_LENGTH || peerUncompressed[0] != 0x04.toByte()) {
            return null
        }
        val secret =
            try {
                sharedSecret(ourPrivate, peerUncompressed)
            } catch (e: Exception) {
                Timber.e(e, "[CBAP] ECDH failed")
                null
            } ?: return null
        val keys = derive(secret)
        secret.fill(0)
        return keys
    }

    fun derive(sharedSecret: ByteArray): SessionKeys {
        val salt = SALT.toByteArray(Charsets.US_ASCII)
        val aesKey = hkdfSha256(sharedSecret, salt, INFO_KEY.toByteArray(Charsets.US_ASCII), 16)
        val nonce = hkdfSha256(sharedSecret, salt, INFO_IV.toByteArray(Charsets.US_ASCII), 12)
        return SessionKeys(aesKey, nonce)
    }

    fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        val okm = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val copy = minOf(previous.size, length - offset)
            System.arraycopy(previous, 0, okm, offset, copy)
            offset += copy
            counter++
        }
        prk.fill(0)
        previous.fill(0)
        return okm
    }

    fun certificateMatchesKey(
        certificateDer: ByteArray,
        privateKey: PrivateKey,
    ): Boolean =
        try {
            val certificate =
                java.security.cert.CertificateFactory
                    .getInstance("X.509")
                    .generateCertificate(java.io.ByteArrayInputStream(certificateDer))
            val probe = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(privateKey)
            signer.update(probe)
            val signed = signer.sign()
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(certificate.publicKey)
            verifier.update(probe)
            verifier.verify(signed)
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] device certificate does not match private key")
            false
        }

    fun wipe(key: PrivateKey?) {
        val destroyable = key as? Destroyable ?: return
        if (!destroyable.isDestroyed) {
            runCatching { destroyable.destroy() }
        }
    }

    fun wipe(ephemeral: Ephemeral?) {
        ephemeral ?: return
        ephemeral.uncompressed.fill(0)
        wipe(ephemeral.keyPair.private)
    }

    /** Accepts PEM or DER (PKCS#8 or SEC1) and returns a platform EC private key. */
    fun loadPrivateKey(bytes: ByteArray): PrivateKey? {
        val pkcs8 = extractPkcs8(bytes) ?: return null
        return importPkcs8(pkcs8)
    }

    /** PKCS#8 DER, for storing an imported key. */
    fun normalizePrivateKey(bytes: ByteArray): ByteArray? = loadPrivateKey(bytes)?.encoded

    private fun sharedSecret(
        ourPrivate: PrivateKey,
        peerUncompressed: ByteArray,
    ): ByteArray {
        val params = (ourPrivate as java.security.interfaces.ECPrivateKey).params
        val x = BigInteger(1, peerUncompressed.copyOfRange(1, 33))
        val y = BigInteger(1, peerUncompressed.copyOfRange(33, 65))
        val peer = keyFactory().generatePublic(ECPublicKeySpec(ECPoint(x, y), params))
        val agreement = keyAgreement()
        agreement.init(ourPrivate)
        agreement.doPhase(peer, true)
        return fixed(agreement.generateSecret(), 32)
    }

    private fun keyPairGenerator(): KeyPairGenerator {
        val provider = Security.getProvider(ANDROID_PROVIDER)
        return if (provider != null) {
            KeyPairGenerator.getInstance("EC", provider)
        } else {
            KeyPairGenerator.getInstance("EC")
        }
    }

    private fun keyFactory(): KeyFactory {
        val provider = Security.getProvider(ANDROID_PROVIDER)
        return if (provider != null) {
            KeyFactory.getInstance("EC", provider)
        } else {
            KeyFactory.getInstance("EC")
        }
    }

    private fun keyAgreement(): KeyAgreement {
        val provider = Security.getProvider(ANDROID_PROVIDER)
        return if (provider != null) {
            KeyAgreement.getInstance("ECDH", provider)
        } else {
            KeyAgreement.getInstance("ECDH")
        }
    }

    private fun importPkcs8(pkcs8: ByteArray): PrivateKey? =
        try {
            keyFactory().generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        } catch (e: Exception) {
            try {
                KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
            } catch (fallback: Exception) {
                Timber.e(fallback, "[CBAP] import PKCS8 failed")
                null
            }
        }

    private fun extractPkcs8(bytes: ByteArray): ByteArray? {
        val asText = bytes.toString(Charsets.ISO_8859_1)
        if (asText.contains("BEGIN")) {
            return parsePem(asText)?.encoded
        }
        if (runCatching { PrivateKeyInfo.getInstance(bytes) }.isSuccess) {
            return bytes
        }
        return sec1ToPkcs8(bytes)
    }

    private fun parsePem(pem: String): PrivateKey? =
        try {
            PEMParser(StringReader(pem)).use { parser ->
                when (val obj = parser.readObject()) {
                    is PEMKeyPair -> JcaPEMKeyConverter().getKeyPair(obj).private
                    is PrivateKeyInfo -> JcaPEMKeyConverter().getPrivateKey(obj)
                    is org.bouncycastle.asn1.sec.ECPrivateKey -> sec1Key(obj.key)
                    else -> null
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] PEM private key parse failed")
            null
        }

    private fun sec1ToPkcs8(der: ByteArray): ByteArray? =
        try {
            sec1Key(
                org.bouncycastle.asn1.sec.ECPrivateKey
                    .getInstance(der)
                    .key,
            )?.encoded
        } catch (_: Exception) {
            null
        }

    private fun sec1Key(scalar: BigInteger): PrivateKey? =
        try {
            val named = ECNamedCurveTable.getParameterSpec("secp256r1")
            val spec = ECNamedCurveSpec("secp256r1", named.curve, named.g, named.n, named.h)
            KeyFactory
                .getInstance("EC", BouncyCastleProvider.PROVIDER_NAME)
                .generatePrivate(
                    org.bouncycastle.jce.spec
                        .ECPrivateKeySpec(scalar, named),
                ).let { bcKey ->
                    // Re-import through the platform factory when the curve spec is standard.
                    val pkcs8 = bcKey.encoded
                    importPkcs8(pkcs8) ?: KeyFactory
                        .getInstance("EC")
                        .generatePrivate(ECPrivateKeySpec(scalar, spec as ECParameterSpec))
                }
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] SEC1 private key parse failed")
            null
        }

    private fun derToRaw(der: ByteArray): ByteArray? =
        try {
            val sequence = ASN1Sequence.getInstance(der)
            val r = (sequence.getObjectAt(0) as ASN1Integer).value
            val s = (sequence.getObjectAt(1) as ASN1Integer).value
            val out = ByteArray(SIGNATURE_LENGTH)
            System.arraycopy(fixed(r.toByteArray(), 32), 0, out, 0, 32)
            System.arraycopy(fixed(s.toByteArray(), 32), 0, out, 32, 32)
            out
        } catch (e: Exception) {
            Timber.e(e, "[CBAP] DER signature conversion failed")
            null
        }

    private fun rawToDer(raw: ByteArray): ByteArray? {
        if (raw.size != SIGNATURE_LENGTH) return null
        return try {
            val r = BigInteger(1, raw.copyOfRange(0, 32))
            val s = BigInteger(1, raw.copyOfRange(32, 64))
            val vector = ASN1EncodableVector()
            vector.add(ASN1Integer(r))
            vector.add(ASN1Integer(s))
            DERSequence(vector).encoded
        } catch (_: Exception) {
            null
        }
    }

    private fun fixed(
        src: ByteArray,
        length: Int,
    ): ByteArray {
        val out = ByteArray(length)
        if (src.size >= length) {
            System.arraycopy(src, src.size - length, out, 0, length)
        } else {
            System.arraycopy(src, 0, out, length - src.size, src.size)
        }
        return out
    }

    /** Drops a copy of a secret from the caller when the original should not linger. */
    fun wipe(bytes: ByteArray?) {
        if (bytes != null) Arrays.fill(bytes, 0)
    }
}
