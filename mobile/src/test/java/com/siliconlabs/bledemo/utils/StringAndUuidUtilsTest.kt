package com.siliconlabs.bledemo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class StringAndUuidUtilsTest {
    @Test
    fun whitespaceAndColonsAreRemoved() {
        assertEquals("AABB", StringUtils.getStringWithoutWhitespaces("AA BB"))
        assertEquals("AABBCC", StringUtils.getStringWithoutColons("AA:BB:CC"))
        assertEquals("", StringUtils.getStringWithoutColons(null))
        assertEquals("", StringUtils.getStringWithoutColons(""))
    }

    @Test
    fun trailingCommaAndSpaceAreTrimmedOnlyAsAPair() {
        val paired = StringBuilder("Heart Rate, ")
        StringUtils.removeWhitespaceAndCommaIfNeeded(paired)
        assertEquals("Heart Rate", paired.toString())

        val plain = StringBuilder("Heart Rate ")
        StringUtils.removeWhitespaceAndCommaIfNeeded(plain)
        assertEquals("Heart Rate ", plain.toString())
    }

    @Test
    fun sigUuidsCollapseTo16BitAndCustomUuidsStayFull() {
        val battery = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val custom = UUID.fromString("35100002-4b1d-b16b-00b1-35018badf00d")

        assertEquals("0x180F", UuidUtils.getUuidText(battery))
        assertEquals(custom.toString().uppercase(), UuidUtils.getUuidText(custom))
        assertEquals(0x180F, UuidUtils.parseIntFromUuidStart(battery.toString()))
        assertEquals(
            "0000180F-0000-1000-8000-00805F9B34FB",
            UuidUtils.convert16to128UUID("180F").uppercase(),
        )
    }

    @Test
    fun deepEqualsTreatsNullsAndByteArraysByContents() {
        assertTrue(Objects.deepEquals(null, null))
        assertFalse(Objects.deepEquals(null, "a"))
        assertTrue(Objects.deepEquals(byteArrayOf(1, 2), byteArrayOf(1, 2)))
        assertFalse(Objects.deepEquals(byteArrayOf(1), byteArrayOf(1, 2)))
        assertTrue(Objects.equals("kit", "kit"))
        assertEquals(Objects.hash("a", 1), Objects.hash("a", 1))
    }
}
