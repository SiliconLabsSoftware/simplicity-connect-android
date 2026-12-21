package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.SecureRandom
import java.security.Security
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-128-CCM pairing parameters.
 * Plaintext is 4 bytes of big-endian passkey plus 1 byte of peripheral IO capability.
 * Ciphertext plus the 16-byte tag is 21 bytes. There is no associated data.
 */
object CBAPPlusPasskey {
    const val PLAINTEXT_SIZE = 5
    const val TAG_BYTES = 16
    const val MESSAGE_SIZE = PLAINTEXT_SIZE + TAG_BYTES
    const val IO_DISPLAY_ONLY = 0
    const val IO_KEYBOARD_DISPLAY = 4
    const val PASSKEY_LIMIT = 1_000_000

    data class Plaintext(
        val passkey: Int,
        val ioCapability: Int,
    )

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun generatePasskey(): Int = SecureRandom().nextInt(PASSKEY_LIMIT)

    fun encrypt(
        passkey: Int,
        ioCapability: Int,
        aesKey: ByteArray,
        nonce: ByteArray,
    ): ByteArray {
        val plain = plaintext(passkey, ioCapability)
        return try {
            val cipher = cipher()
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun decrypt(
        message: ByteArray,
        aesKey: ByteArray,
        nonce: ByteArray,
    ): Plaintext? {
        if (message.size != MESSAGE_SIZE || aesKey.size != 16 || nonce.size != 12) return null
        return try {
            val cipher = cipher()
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            val plain = cipher.doFinal(message)
            if (plain.size != PLAINTEXT_SIZE) {
                plain.fill(0)
                return null
            }
            val passkey =
                ((plain[0].toInt() and 0xFF) shl 24) or
                    ((plain[1].toInt() and 0xFF) shl 16) or
                    ((plain[2].toInt() and 0xFF) shl 8) or
                    (plain[3].toInt() and 0xFF)
            val io = plain[4].toInt() and 0xFF
            plain.fill(0)
            Plaintext(passkey, io)
        } catch (_: Exception) {
            null
        }
    }

    fun plaintext(
        passkey: Int,
        ioCapability: Int,
    ): ByteArray =
        byteArrayOf(
            (passkey ushr 24).toByte(),
            (passkey ushr 16).toByte(),
            (passkey ushr 8).toByte(),
            passkey.toByte(),
            ioCapability.toByte(),
        )

    private fun cipher(): Cipher = Cipher.getInstance("AES/CCM/NoPadding", BouncyCastleProvider.PROVIDER_NAME)
}
