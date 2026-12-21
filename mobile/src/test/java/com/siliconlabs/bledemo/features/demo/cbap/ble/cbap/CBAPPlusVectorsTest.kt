package com.siliconlabs.bledemo.features.demo.cbap.ble.cbap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPrivateKeySpec

/**
 * Vectors from the CBAP+ EFR specification, section 2.4.
 */
class CBAPPlusVectorsTest {
    @Test
    fun hkdfMatchesTheEfrVector() {
        val keys = CBAPPlusECDH.derive(hex(SHARED_SECRET))
        assertEquals("1acd2d61f529ec3054556bb2bfef183a", hex(keys.aesKey))
        assertEquals("458f9c27cb24999be3a95c2c", hex(keys.nonce))
    }

    @Test
    fun ecdhAndHkdfMatchTheEfrVector() {
        val parameters =
            AlgorithmParameters
                .getInstance("EC")
                .apply {
                    init(ECGenParameterSpec("secp256r1"))
                }.getParameterSpec(ECParameterSpec::class.java)
        val privateA =
            KeyFactory.getInstance("EC").generatePrivate(
                ECPrivateKeySpec(BigInteger(1, hex(PRIVATE_A)), parameters),
            )
        val keys = CBAPPlusECDH.deriveSessionKeys(privateA, hex(PUBLIC_B))
        assertEquals("1acd2d61f529ec3054556bb2bfef183a", hex(keys!!.aesKey))
        assertEquals("458f9c27cb24999be3a95c2c", hex(keys.nonce))
    }

    @Test
    fun ccmEncryptsTheKeyboardDisplayVector() {
        val keys = CBAPPlusECDH.derive(hex(SHARED_SECRET))
        val ciphertext =
            CBAPPlusPasskey.encrypt(
                123456,
                CBAPPlusPasskey.IO_KEYBOARD_DISPLAY,
                keys.aesKey,
                keys.nonce,
            )
        assertEquals(CBAPPlusPasskey.MESSAGE_SIZE, ciphertext.size)
        assertEquals("4fe12ac817f5b0fd3abf11d54179b5643d262335e5", hex(ciphertext))
    }

    @Test
    fun ccmEncryptsTheDisplayOnlyVector() {
        val keys = CBAPPlusECDH.derive(hex(SHARED_SECRET))
        val ciphertext =
            CBAPPlusPasskey.encrypt(
                987654,
                CBAPPlusPasskey.IO_DISPLAY_ONLY,
                keys.aesKey,
                keys.nonce,
            )
        assertEquals("4fefda8e13d0f6c104a4676da7b8038c79e4c75aba", hex(ciphertext))
        val plain = CBAPPlusPasskey.decrypt(ciphertext, keys.aesKey, keys.nonce)
        assertEquals(987654, plain!!.passkey)
        assertEquals(0, plain.ioCapability)
    }

    @Test
    fun ccmRejectsATamperedTag() {
        val keys = CBAPPlusECDH.derive(hex(SHARED_SECRET))
        val ciphertext = CBAPPlusPasskey.encrypt(123456, 4, keys.aesKey, keys.nonce)
        ciphertext[ciphertext.lastIndex] = (ciphertext[ciphertext.lastIndex].toInt() xor 0x01).toByte()
        assertNull(CBAPPlusPasskey.decrypt(ciphertext, keys.aesKey, keys.nonce))
    }

    @Test
    fun passkeyIsUniformOverSixDigits() {
        val seen = HashSet<Int>()
        repeat(32) {
            val passkey = CBAPPlusPasskey.generatePasskey()
            assertTrue(passkey in 0 until CBAPPlusPasskey.PASSKEY_LIMIT)
            seen.add(passkey)
        }
        assertTrue(seen.size > 1)
    }

    @Test
    fun sessionSignatureRoundTrips() {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val device = generator.generateKeyPair()
        val ephemeral = CBAPPlusECDH.generateEphemeral()
        val signature = CBAPPlusECDH.signPublicKey(device.private, ephemeral.uncompressed)
        assertEquals(CBAPPlusECDH.SIGNATURE_LENGTH, signature!!.size)
        val session = ephemeral.uncompressed + signature
        assertEquals(CBAPPlusECDH.SESSION_LENGTH, session.size)
        assertTrue(CBAPPlusECDH.verifySession(session, device.public as ECPublicKey))
        session[10] = (session[10].toInt() xor 0x01).toByte()
        assertEquals(false, CBAPPlusECDH.verifySession(session, device.public))
    }

    @Test
    fun certificateFramingFollowsTheMtu() {
        val payload = ByteArray(636) { it.toByte() }
        val frames = CBAPFraming.frame(payload, CBAPFraming.payloadLimit(247))
        assertEquals(3, frames.size)
        assertEquals(244, frames[0].size)
        assertEquals(1, frames[0][0].toInt() and 0xFF)
        assertEquals(244, frames[1].size)
        assertEquals(1, frames[1][0].toInt() and 0xFF)
        assertEquals(151, frames[2].size)
        assertEquals(0, frames[2][0].toInt() and 0xFF)
        val assembler = CBAPFraming.Assembler(CBAPFraming.CERTIFICATE_MAX_SIZE)
        assertTrue(assembler.accept(frames[0]) is AssembleResult.NeedMore)
        assertTrue(assembler.accept(frames[1]) is AssembleResult.NeedMore)
        val done = assembler.accept(frames[2]) as AssembleResult.Complete
        assertTrue(payload.contentEquals(done.value))
    }

    @Test
    fun sessionAndPairingFitInOneFragmentAtMtu247() {
        val session = CBAPFraming.frame(ByteArray(129), CBAPFraming.payloadLimit(247))
        assertEquals(1, session.size)
        assertEquals(130, session[0].size)
        assertEquals(0, session[0][0].toInt() and 0xFF)
        val pairing = CBAPFraming.frame(ByteArray(21), CBAPFraming.payloadLimit(247))
        assertEquals(1, pairing.size)
        assertEquals(22, pairing[0].size)
        assertNotEquals(true, pairing[0].size > CBAPFraming.attValueLimit(247))
    }

    private fun hex(value: String): ByteArray =
        value
            .replace("\\s".toRegex(), "")
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

    private fun hex(value: ByteArray): String = value.joinToString("") { "%02x".format(it) }

    companion object {
        private const val PRIVATE_A =
            "1111111111111111111111111111111111111111111111111111111111111111"
        private const val PUBLIC_B =
            "04d65a93977caa3d1b081852ff57a79e465f1660577304baead505dd3a48589cf3" +
                "50185e895372df6221ea3a137557e473fddb6755f05bd507c3c533fce9c91285"
        private const val SHARED_SECRET =
            "ccfc261f58193c98ca4ad4a53bbac6f0ee29bc4d48438090446908622ca79af6"
    }
}
