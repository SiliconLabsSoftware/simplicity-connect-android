package com.siliconlabs.bledemo.features.scan.browser.utils

import com.siliconlabs.bledemo.bluetooth.data_types.Bit
import com.siliconlabs.bledemo.bluetooth.data_types.BitField
import com.siliconlabs.bledemo.bluetooth.data_types.Characteristic
import com.siliconlabs.bledemo.bluetooth.data_types.Enumeration
import com.siliconlabs.bledemo.bluetooth.data_types.Field
import com.siliconlabs.bledemo.bluetooth.parsing.Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FieldViewHelperTest {
    @Before
    fun loadFormatSizes() {
        val loadFormats = Engine::class.java.getDeclaredMethod("loadFormats")
        loadFormats.isAccessible = true
        loadFormats.invoke(Engine)
    }

    @Test
    fun aMandatoryFieldIsPresentAndANibbleNamedTypeIsTheFirstNibble() {
        val mandatory = field("Flags", "uint8", "Mandatory")
        val typeNibble = field("Type", "nibble")
        val helper = FieldViewHelper(characteristic(mandatory))

        assertTrue(helper.isFieldPresent(mandatory, byteArrayOf(0)))
        assertTrue(helper.isFirstNibbleInByte(typeNibble))
        assertFalse(helper.isFirstNibbleInByte(field("Sample", "nibble")))
        assertFalse(helper.isFirstNibbleInByte(field("Type", "uint8")))
        assertTrue(mandatory.isNumberFormat())
        assertTrue(field("Text", "utf8s").isStringFormat())
    }

    @Test
    fun theSecondByteFieldStartsOneByteAfterTheFirst() {
        val first = field("Flags", "uint8", "Mandatory")
        val second = field("Value", "uint16")
        val helper = FieldViewHelper(characteristic(first, second))

        assertEquals(0, helper.getFieldOffset(first, byteArrayOf(1, 2, 3)))
        assertEquals(1, helper.getFieldOffset(second, byteArrayOf(1, 2, 3)))
        assertEquals(2, second.getSizeInBytes())
    }

    @Test
    fun anOptionalFieldIsPresentOnlyWhenItsRequirementBitIsSet() {
        val flags =
            field("Flags", "uint8").apply {
                bitfield = BitField(arrayListOf(Bit(0, 1, "C1 present", arrayListOf(Enumeration(1, "Present", "C1")))))
            }
        val optional = field("Extra", "uint8").apply { requirements = arrayListOf("C1") }
        val helper = FieldViewHelper(characteristic(flags, optional))

        assertTrue(helper.isFieldPresent(optional, byteArrayOf(0x01)))
        assertFalse(helper.isFieldPresent(optional, byteArrayOf(0x00)))
    }

    private fun field(
        name: String,
        format: String,
        requirement: String? = null,
    ): Field =
        Field().apply {
            this.name = name
            this.format = format
            if (requirement != null) requirements = arrayListOf(requirement)
        }

    private fun characteristic(vararg fields: Field): Characteristic =
        Characteristic().apply {
            this.fields =
                arrayListOf(*fields)
        }
}
