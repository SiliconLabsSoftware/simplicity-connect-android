package com.siliconlabs.bledemo.features.demo.throughput.utils

import com.siliconlabs.bledemo.features.demo.throughput.models.PhyStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ThroughputConverterTest {
    @Test
    fun getPhyStatus_mapsTheBluetoothPhyBits() {
        assertEquals(PhyStatus.PHY_1M, Converter.getPhyStatus(0x01))
        assertEquals(PhyStatus.PHY_2M, Converter.getPhyStatus(0x02))
        assertEquals(PhyStatus.PHY_CODED_125K, Converter.getPhyStatus(0x04))
        assertEquals(PhyStatus.PHY_CODED_500K, Converter.getPhyStatus(0x08))
    }

    @Test
    fun connectionParameters_scaleLittleEndianValues() {
        val six = byteArrayOf(0x06, 0x00)
        assertEquals(7.5, Converter.getInterval(six), 0.001)
        assertEquals(7.5, Converter.getLatency(six), 0.001)
        assertEquals(1000, Converter.getSupervisionTimeout(byteArrayOf(0x64, 0x00)))
    }

    @Test
    fun pduAndMtu_areUnsigned() {
        assertEquals(255, Converter.getPduValue(-1))
        assertEquals(255, Converter.getMtuValue(-1))
        assertEquals(24, Converter.getMtuValue(24))
    }
}
