package com.siliconlabs.bledemo.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertersTest {
    @Test
    fun byteToUnsignedInt_mapsNegativeBytesTo0Through255() {
        assertEquals(0, Converters.byteToUnsignedInt(0))
        assertEquals(127, Converters.byteToUnsignedInt(127))
        assertEquals(128, Converters.byteToUnsignedInt(-128))
        assertEquals(255, Converters.byteToUnsignedInt(-1))
    }

    @Test
    fun isHexCorrect_acceptsHexAndRejectsOtherCharacters() {
        assertTrue(Converters.isHexCorrect("0A"))
        assertTrue(Converters.isHexCorrect("ff"))
        assertTrue(Converters.isHexCorrect(""))
        assertFalse(Converters.isHexCorrect("0G"))
        assertFalse(Converters.isHexCorrect("zz"))
    }

    @Test
    fun hexStringAsByteArray_parsesEvenHexIncludingHighBytes() {
        assertArrayEquals(byteArrayOf(0x00, 0x0A, 0xFF.toByte()), Converters.hexStringAsByteArray("000aff"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun hexStringAsByteArray_rejectsNonHex() {
        Converters.hexStringAsByteArray("0G")
    }

    @Test
    fun hexToByteArray_padsOddLengthAndMasksToByte() {
        assertArrayEquals(byteArrayOf(0x0A), Converters.hexToByteArray("A"))
        assertArrayEquals(byteArrayOf(0xFF.toByte()), Converters.hexToByteArray("FF"))
    }

    @Test
    fun intToByteArray_isLittleEndian() {
        assertArrayEquals(byteArrayOf(0x34, 0x12), Converters.intToByteArray(0x1234, 2))
    }

    @Test
    fun isZeroed_isTrueOnlyWhenEveryByteIsZero() {
        assertTrue(Converters.isZeroed(byteArrayOf(0, 0, 0)))
        assertFalse(Converters.isZeroed(byteArrayOf(0, 1)))
        assertTrue(Converters.isZeroed(byteArrayOf()))
    }

    @Test
    fun getHexValue_formatsUnsignedBytes() {
        assertEquals("00", Converters.getHexValue(0))
        assertEquals("FF", Converters.getHexValue(-1))
        assertEquals("0A FF", Converters.getHexValue(byteArrayOf(0x0A, 0xFF.toByte())))
        assertEquals("", Converters.getHexValue(null as ByteArray?))
    }

    @Test
    fun getAsciiValue_keepsPrintableCharactersAndReplacesOthers() {
        assertEquals("Si", Converters.getAsciiValue("Si".toByteArray()))
        assertEquals("\uFFFD", Converters.getAsciiValue(byteArrayOf(0x01)))
        assertEquals("", Converters.getAsciiValue(null))
    }

    @Test
    fun calculateDecimalValue_treatsBytesAsUnsigned() {
        assertEquals(1, Converters.calculateDecimalValue(byteArrayOf(0x01, 0x00), false))
        assertEquals(256, Converters.calculateDecimalValue(byteArrayOf(0x01, 0x00), true))
        assertEquals(255, Converters.getIntFromTwosComplement(-1))
    }

    @Test
    fun getTwosComplementFromUnsignedInt_handlesSignBit() {
        assertEquals(5, Converters.getTwosComplementFromUnsignedInt(5, 8))
        assertEquals(-1, Converters.getTwosComplementFromUnsignedInt(0xFF, 8))
        assertEquals(-128, Converters.getTwosComplementFromUnsignedInt(0x80, 8))
    }

    @Test
    fun decToByteArray_parsesSpaceSeparatedDecimals() {
        assertArrayEquals(byteArrayOf(1, 2, -1), Converters.decToByteArray("1 2 255"))
        assertArrayEquals(byteArrayOf(), Converters.decToByteArray(""))
        assertArrayEquals(byteArrayOf(0), Converters.decToByteArray("nope"))
    }

    @Test
    fun bytesToHexWhitespaceDelimited_endsWithASpacePerByte() {
        assertEquals("0A FF ", Converters.bytesToHexWhitespaceDelimited(byteArrayOf(0x0A, 0xFF.toByte())))
        assertEquals("", Converters.bytesToHexWhitespaceDelimited(null))
    }
}
