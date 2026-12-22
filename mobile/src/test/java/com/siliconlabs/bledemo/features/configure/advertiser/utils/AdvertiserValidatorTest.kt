package com.siliconlabs.bledemo.features.configure.advertiser.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvertiserValidatorTest {
    @Test
    fun companyIdentifier_isFourHexDigits() {
        assertTrue(Validator.isCompanyIdentifierValid("004C"))
        assertFalse(Validator.isCompanyIdentifierValid("04C"))
        assertFalse(Validator.isCompanyIdentifierValid("004G"))
    }

    @Test
    fun companyData_isEvenHexOfAtLeastOneByte() {
        assertTrue(Validator.isCompanyDataValid("0A"))
        assertTrue(Validator.isCompanyDataValid("0AFF"))
        assertFalse(Validator.isCompanyDataValid("A"))
        assertFalse(Validator.isCompanyDataValid("0A0"))
        assertFalse(Validator.isCompanyDataValid("0G"))
    }

    @Test
    fun txPower_isBetweenMinus127And1() {
        assertTrue(Validator.isTxPowerValid("-127"))
        assertTrue(Validator.isTxPowerValid("0"))
        assertTrue(Validator.isTxPowerValid("1"))
        assertFalse(Validator.isTxPowerValid("2"))
        assertFalse(Validator.isTxPowerValid("-128"))
        assertFalse(Validator.isTxPowerValid("abc"))
    }

    @Test
    fun advertisingInterval_isInsideSupportedRange() {
        assertTrue(Validator.isAdvertisingIntervalValid("100"))
        assertTrue(Validator.isAdvertisingIntervalValid("10485759"))
        assertFalse(Validator.isAdvertisingIntervalValid("99"))
        assertFalse(Validator.isAdvertisingIntervalValid("10485760"))
        assertFalse(Validator.isAdvertisingIntervalValid(""))
    }

    @Test
    fun advertisingTimeLimit_usesTheApiRangeThatWasRequested() {
        assertTrue(Validator.isAdvertisingTimeLimitValid("10", isExtendedRange = true))
        assertTrue(Validator.isAdvertisingTimeLimitValid("655350", isExtendedRange = true))
        assertFalse(Validator.isAdvertisingTimeLimitValid("9", isExtendedRange = true))
        assertTrue(Validator.isAdvertisingTimeLimitValid("1", isExtendedRange = false))
        assertTrue(Validator.isAdvertisingTimeLimitValid("180000", isExtendedRange = false))
        assertFalse(Validator.isAdvertisingTimeLimitValid("180001", isExtendedRange = false))
    }

    @Test
    fun advertisingEventLimit_is1Through255() {
        assertTrue(Validator.isAdvertisingEventLimitValid("1"))
        assertTrue(Validator.isAdvertisingEventLimitValid("255"))
        assertFalse(Validator.isAdvertisingEventLimitValid("0"))
        assertFalse(Validator.isAdvertisingEventLimitValid("256"))
    }

    @Test
    fun validateUuid_requiresTheCanonical128BitForm() {
        assertTrue(Validator.validateUUID("12345678-1234-1234-1234-1234567890ab"))
        assertFalse(Validator.validateUUID("12345678"))
    }
}
