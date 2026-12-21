package com.siliconlabs.bledemo.features.configure.gatt_configurator.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GattValidatorTest {
    @Test
    fun is16BitUuidValid_requiresExactlyFourHexDigits() {
        assertTrue(Validator.is16BitUuidValid("180D"))
        assertTrue(Validator.is16BitUuidValid("abcd"))
        assertFalse(Validator.is16BitUuidValid("180"))
        assertFalse(Validator.is16BitUuidValid("180DD"))
        assertFalse(Validator.is16BitUuidValid("180G"))
    }

    @Test
    fun is128BitUuidValid_requiresCanonicalUuidText() {
        assertTrue(Validator.is128BitUuidValid("0000180d-0000-1000-8000-00805f9b34fb"))
        assertTrue(Validator.is128BitUuidValid("0000180D-0000-1000-8000-00805F9B34FB"))
        assertFalse(Validator.is128BitUuidValid("180D"))
        assertFalse(Validator.is128BitUuidValid("0000180d00001000800000805f9b34fb"))
    }

    @Test
    fun isHexValid_requiresNonEmptyEvenLengthHex() {
        assertTrue(Validator.isHexValid("0A"))
        assertTrue(Validator.isHexValid("ff0a"))
        assertFalse(Validator.isHexValid(""))
        assertFalse(Validator.isHexValid("A"))
        assertFalse(Validator.isHexValid("0G"))
    }
}
