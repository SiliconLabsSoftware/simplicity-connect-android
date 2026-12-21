package com.siliconlabs.bledemo.features.iop_test.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IopTestPlanTest {
    @Test
    fun thePlanUsesTheMacAddressAndKeepsGattCachingHidden() {
        val cases = testCases(name = "BRD4181A", mac = "AA:BB:CC:DD:EE:FF")

        assertEquals(
            listOf(
                "Scan",
                "Connect",
                "GATT Discovery",
                "GATT Operations",
                "OTA-DFU with ACK",
                "OTA-DFU without ACK",
                "Throughput",
                "Security",
                "Privacy",
            ),
            cases.map { it.titlesTest },
        )
        assertTrue(cases.all { it.getValueStatusTest() == "Waiting" })
        assertEquals("Scanning for device \"AA:BB:CC:DD:EE:FF\".", cases[0].describe)
        assertEquals(18, cases.single { it.titlesTest == "GATT Operations" }.listChildrenItem?.size)
        assertEquals(3, cases.single { it.titlesTest == "Security" }.listChildrenItem?.size)
        assertNull(cases.single { it.titlesTest == "Privacy" }.listChildrenItem)
        assertTrue(cases.none { it.titlesTest == "GATT Caching" })
    }

    @Test
    fun aBlankMacFallsBackToTheFirmwareName() {
        val cases = testCases(name = "BRD4181A", mac = " ")

        assertEquals("Scanning for device \"BRD4181A\".", cases[0].describe)
    }

    @Test
    fun throughputPassesOnlyWhenItExceedsTheAcceptableRate() {
        val throughput = testCases("kit", "AA").single { it.titlesTest == "Throughput" }

        throughput.setThroughputBytePerSec(throughput = 100, acceptable = 80)
        assertEquals("Pass", throughput.getValueStatusTest())
        assertTrue(throughput.getThroughputPassedTestcase().contains("100 Bytes/s"))
        assertTrue(throughput.getThroughputPassedTestcase().contains("80 Bytes/s"))

        throughput.setThroughputBytePerSec(throughput = 80, acceptable = 80)
        assertEquals("Fail", throughput.getValueStatusTest())
    }

    @Test
    fun discoveryAllowsFiveSecondsAndShorterTestsAllowOneSecond() {
        val discovery = testCases("kit", "AA").single { it.idTest == 3 }
        discovery.timeStart = 1_000
        discovery.setTimeEnd(6_000)
        assertEquals(Common.IOP3_TC_STATUS_PASS, discovery.getStatusTest())

        discovery.setTimeEnd(6_001)
        assertEquals(Common.IOP3_TC_STATUS_FAILED, discovery.getStatusTest())
        assertTrue(discovery.getTimePassedTestCase().contains("Acceptable time: 5000ms"))

        val connect = testCases("kit", "AA").single { it.idTest == 2 }
        connect.timeStart = 0
        connect.setTimeEnd(1_001)
        assertEquals("Fail", connect.getValueStatusTest())
        assertTrue(connect.getTimePassedTestCase().contains("Acceptable time: 1000ms"))
    }

    @Test
    fun aFailingChildFailsTheParentAndAParentFailureClearsChildren() {
        val operations = testCases("kit", "AA").single { it.titlesTest == "GATT Operations" }
        operations.listChildrenItem!!.forEach {
            it.statusRunTest = Common.IOP3_TC_STATUS_PASS
            it.statusChildrenTest = true
        }
        operations.checkStatusItemService()
        assertEquals("Pass", operations.getValueStatusTest())

        operations.listChildrenItem!!.first().statusChildrenTest = false
        operations.checkStatusItemService()
        assertEquals("Fail", operations.getValueStatusTest())

        operations.setStatusTest(Common.IOP3_TC_STATUS_FAILED)
        assertTrue(operations.listChildrenItem!!.all { !it.statusChildrenTest })
    }

    @Suppress("UNCHECKED_CAST")
    private fun testCases(
        name: String,
        mac: String,
    ): ArrayList<ItemTestCaseInfo> {
        val method =
            DemoItemProvider.Companion::class.java.getDeclaredMethod(
                "getDataTest",
                String::class.java,
                String::class.java,
            )
        method.isAccessible = true
        return method.invoke(DemoItemProvider.Companion, name, mac) as ArrayList<ItemTestCaseInfo>
    }
}
