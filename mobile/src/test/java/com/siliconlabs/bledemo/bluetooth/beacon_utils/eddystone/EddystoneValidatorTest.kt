package com.siliconlabs.bledemo.bluetooth.beacon_utils.eddystone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class EddystoneValidatorTest {
    @Test
    fun uidFrame_acceptsAStableNonZeroIdentifier() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -50)
        val frame = uidFrame(txPower = -60, namespaceAndInstance = ByteArray(16) { 0x11 })

        UidValidator.validate("AA:BB:CC:DD:EE:FF", frame, beacon)
        UidValidator.validate("AA:BB:CC:DD:EE:FF", frame, beacon)

        assertTrue(beacon.hasUidFrame)
        assertEquals(-60, beacon.uidStatus.txPower)
        assertEquals("", beacon.uidStatus.errors)
    }

    @Test
    fun uidFrame_rejectsAllZeroIdentifierOutOfRangePowerAndNonZeroRfu() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -50)
        val frame = uidFrame(txPower = 30, namespaceAndInstance = ByteArray(16), rfu = byteArrayOf(0x01, 0x00))

        UidValidator.validate("AA:BB:CC:DD:EE:FF", frame, beacon)

        assertTrue(beacon.uidStatus.errTx!!.contains("Tx power"))
        assertTrue(beacon.uidStatus.errUid!!.contains("all 0x00"))
        assertTrue(beacon.uidStatus.errRfu!!.contains("RFU"))
    }

    @Test
    fun uidFrame_rejectsAnIdentifierThatChanges() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -50)
        UidValidator.validate("AA:BB:CC:DD:EE:FF", uidFrame(namespaceAndInstance = ByteArray(16) { 0x01 }), beacon)
        UidValidator.validate("AA:BB:CC:DD:EE:FF", uidFrame(namespaceAndInstance = ByteArray(16) { 0x02 }), beacon)

        assertTrue(beacon.uidStatus.errUid!!.contains("invariant"))
    }

    @Test
    fun urlFrame_acceptsReasonableTxPowerAndNonZeroUrlBytes() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -40)
        val frame = ByteArray(20)
        frame[0] = 0x10
        frame[1] = 0x00
        frame[2] = 0x00
        "google".toByteArray().copyInto(frame, destinationOffset = 3)
        frame[9] = 0x00

        UrlValidator.validate("AA:BB:CC:DD:EE:FF", frame, beacon)

        assertTrue(beacon.hasUrlFrame)
        assertEquals("", beacon.urlStatus.errors)
    }

    @Test
    fun urlFrame_rejectsZeroedUrlBytesAndExtremeTxPower() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -40)
        val frame = ByteArray(20)
        frame[0] = 0x10
        frame[1] = 40

        UrlValidator.validate("AA:BB:CC:DD:EE:FF", frame, beacon)

        assertTrue(beacon.urlStatus.txPower!!.contains("Tx power"))
        assertTrue(beacon.urlStatus.urlNotSet!!.contains("all 0x00"))
    }

    @Test
    fun tlmFrame_acceptsASaneFirstFrame() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -30)
        TlmValidator.validate(
            "AA:BB:CC:DD:EE:FF",
            tlmFrame(voltage = 3000, tempIntegral = 22, advCount = 10, uptime = 100),
            beacon,
        )

        assertTrue(beacon.hasTlmFrame)
        assertEquals("0x00", beacon.tlmStatus.version)
        assertEquals("3000", beacon.tlmStatus.voltage)
        assertEquals("", beacon.tlmStatus.errors)
    }

    @Test
    fun tlmFrame_rejectsBadVersionVoltageTemperatureAndCounters() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -30)
        TlmValidator.validate(
            "AA:BB:CC:DD:EE:FF",
            tlmFrame(version = 0x01, voltage = 100, tempIntegral = 80, advCount = 0, uptime = 0),
            beacon,
        )

        assertTrue(beacon.tlmStatus.errVersion!!.contains("Bad TLM version"))
        assertTrue(beacon.tlmStatus.errVoltage!!.contains("voltage"))
        assertTrue(beacon.tlmStatus.errTemp!!.contains("temperature"))
        assertTrue(beacon.tlmStatus.errPduCnt!!.contains("positive"))
        assertTrue(beacon.tlmStatus.errSecCnt!!.contains("positive"))
    }

    @Test
    fun decodeUrnUuid_returnsNullWhenTheBufferIsTooShort() {
        assertNull(UrlUtils.decodeUrnUuid(byteArrayOf(0, 1, 2), offset = 2, urnBuilder = StringBuilder("urn:uuid:")))
    }

    @Test
    fun beaconContains_matchesAddressUidAndUrlWithoutCase() {
        val beacon = Beacon("AA:BB:CC:DD:EE:FF", -20)
        beacon.uidStatus.uidValue = "001122"
        beacon.urlStatus.urlValue = "http://www.Example.com/"

        assertTrue(beacon.contains(null))
        assertTrue(beacon.contains("aabbcc"))
        assertTrue(beacon.contains("1122"))
        assertTrue(beacon.contains("EXAMPLE"))
        assertTrue(!beacon.contains("missing"))
    }

    private fun uidFrame(
        txPower: Int = 0,
        namespaceAndInstance: ByteArray = ByteArray(16) { 0x11 },
        rfu: ByteArray = byteArrayOf(0, 0),
    ): ByteArray {
        val frame = ByteArray(20)
        frame[0] = 0x00
        frame[1] = txPower.toByte()
        namespaceAndInstance.copyInto(frame, destinationOffset = 2)
        rfu.copyInto(frame, destinationOffset = 18)
        return frame
    }

    private fun tlmFrame(
        version: Int = 0,
        voltage: Int = 3000,
        tempIntegral: Int = 20,
        tempFractional: Int = 0,
        advCount: Int = 1,
        uptime: Int = 1,
    ): ByteArray {
        val buffer = ByteBuffer.allocate(20)
        buffer.put(0x20)
        buffer.put(version.toByte())
        buffer.putShort(voltage.toShort())
        buffer.put(tempIntegral.toByte())
        buffer.put(tempFractional.toByte())
        buffer.putInt(advCount)
        buffer.putInt(uptime)
        return buffer.array()
    }
}
