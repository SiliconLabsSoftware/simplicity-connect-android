package com.siliconlabs.bledemo.features.iop_test.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorCodesTest {
    @Test
    fun knownGattCodesUseTheirProtocolNames() {
        assertEquals("GATT NOT FOUND", ErrorCodes.getErrorName(0x000A))
        assertEquals("GATT CCCD CFG ERROR", ErrorCodes.getErrorName(0x00FD))
        assertEquals("GATT VALUE OUT OF RANGE", ErrorCodes.getErrorName(0x00FF))
        assertEquals("TOO MANY OPEN CONNECTIONS", ErrorCodes.getErrorName(0x0101))
    }

    @Test
    fun anUnknownCodeKeepsTheNumericValue() {
        assertEquals("ERROR NOT HANDLED: 42", ErrorCodes.getErrorName(42))
    }
}
